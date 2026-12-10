package main

import (
	"context"
	"crypto"
	"crypto/rsa"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"math/big"
	"net/http"
	"regexp"
	"slices"
	"strings"
	"sync"
	"time"
)

// Microsoft Entra (MSAL) access-token validation (part 14), standard library only.
//
// A token is accepted when: it is a JWS signed with RS256 by a key from the tenant's JWKS (looked up by
// "kid"); "iss" is the tenant's v2.0 or v1 issuer; "aud" is one of ENTRA_AUDIENCE; "exp"/"nbf" hold (2 min
// clock skew); "tid" is the tenant; and, if ENTRA_REQUIRED_SCOPE is set, "scp" contains it.
// The token itself is never logged.

const (
	clockSkew        = 2 * time.Minute
	jwksMaxAge       = 24 * time.Hour
	jwksMinRefresh   = time.Minute // an unknown kid refetches the keys at most this often
	maxTokenBytes    = 16 * 1024
	jwksMaxBodyBytes = 1 << 20
)

var errInvalidToken = errors.New("invalid or expired token")

var uuidPattern = regexp.MustCompile(`^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$`)

type entraValidator struct {
	tenant        string
	audiences     []string
	requiredScope string
	issuers       []string
	jwksURL       string
	client        *http.Client
	now           func() time.Time

	mu          sync.Mutex
	keys        map[string]*rsa.PublicKey
	fetchedAt   time.Time
	lastAttempt time.Time
}

// newEntraValidator accepts tokens from a workforce tenant (login.microsoftonline.com) and from an
// Entra External ID / CIAM tenant (<tenant>.ciamlogin.com), which is what the app signs in with.
// ciamDomain ("sivus" for sivus.ciamlogin.com) picks the CIAM key endpoint; empty uses the workforce one.
func newEntraValidator(tenant string, audiences []string, requiredScope string, ciamDomain string) *entraValidator {
	jwks := "https://login.microsoftonline.com/" + tenant + "/discovery/v2.0/keys"
	if ciamDomain != "" {
		jwks = "https://" + ciamDomain + ".ciamlogin.com/" + tenant + "/discovery/v2.0/keys"
	}
	return &entraValidator{
		tenant:        tenant,
		audiences:     audiences,
		requiredScope: requiredScope,
		issuers: []string{
			"https://login.microsoftonline.com/" + tenant + "/v2.0",
			"https://sts.windows.net/" + tenant + "/",
			"https://" + tenant + ".ciamlogin.com/" + tenant + "/v2.0", // External ID (CIAM)
		},
		jwksURL: jwks,
		client:  &http.Client{Timeout: 10 * time.Second},
		now:     time.Now,
	}
}

// entra is set in main when AUTH_MODE=entra (and by tests).
var entra *entraValidator

type jwtHeader struct {
	Alg string `json:"alg"`
	Kid string `json:"kid"`
}

type entraClaims struct {
	Iss               string          `json:"iss"`
	Aud               json.RawMessage `json:"aud"` // a string, or (rarely) a list
	Exp               *float64        `json:"exp"`
	Nbf               *float64        `json:"nbf"`
	Tid               string          `json:"tid"`
	Oid               string          `json:"oid"`
	Scp               string          `json:"scp"`
	Name              string          `json:"name"`
	PreferredUsername string          `json:"preferred_username"`
	Email             string          `json:"email"`
	Upn               string          `json:"upn"`
}

// Validate checks a raw bearer token and returns who it belongs to. Errors are for logs only;
// clients always get the same 401 message.
func (v *entraValidator) Validate(ctx context.Context, raw string) (Identity, error) {
	if raw == "" || len(raw) > maxTokenBytes {
		return Identity{}, errors.New("token missing or too long")
	}
	parts := strings.Split(raw, ".")
	if len(parts) != 3 {
		return Identity{}, errors.New("not a JWS compact token")
	}
	var h jwtHeader
	if err := decodeSegment(parts[0], &h); err != nil {
		return Identity{}, fmt.Errorf("header: %w", err)
	}
	// Only RS256: refuses "none", HS256 (key confusion) and anything else.
	if h.Alg != "RS256" || h.Kid == "" {
		return Identity{}, fmt.Errorf("unsupported alg %q", h.Alg)
	}
	sig, err := base64.RawURLEncoding.DecodeString(parts[2])
	if err != nil {
		return Identity{}, errors.New("signature encoding")
	}
	key, err := v.key(ctx, h.Kid)
	if err != nil {
		return Identity{}, err
	}
	digest := sha256.Sum256([]byte(parts[0] + "." + parts[1]))
	if err := rsa.VerifyPKCS1v15(key, crypto.SHA256, digest[:], sig); err != nil {
		return Identity{}, errors.New("bad signature")
	}

	var cl entraClaims
	if err := decodeSegment(parts[1], &cl); err != nil {
		return Identity{}, fmt.Errorf("claims: %w", err)
	}
	now := v.now()
	if cl.Exp == nil || now.After(time.Unix(int64(*cl.Exp), 0).Add(clockSkew)) {
		return Identity{}, errors.New("expired")
	}
	if cl.Nbf != nil && now.Add(clockSkew).Before(time.Unix(int64(*cl.Nbf), 0)) {
		return Identity{}, errors.New("not valid yet")
	}
	if !slices.Contains(v.issuers, cl.Iss) {
		return Identity{}, fmt.Errorf("issuer %q", cl.Iss)
	}
	if !strings.EqualFold(cl.Tid, v.tenant) {
		return Identity{}, errors.New("wrong tenant")
	}
	if !v.audienceOK(cl.Aud) {
		return Identity{}, errors.New("wrong audience")
	}
	if v.requiredScope != "" && !slices.Contains(strings.Fields(cl.Scp), v.requiredScope) {
		return Identity{}, errors.New("missing scope")
	}
	if !uuidPattern.MatchString(cl.Oid) {
		return Identity{}, errors.New("no object id")
	}
	email := cl.PreferredUsername
	if email == "" {
		email = cl.Email
	}
	if email == "" {
		email = cl.Upn
	}
	return Identity{OID: strings.ToLower(cl.Oid), Email: strings.ToLower(strings.TrimSpace(email)), Name: strings.TrimSpace(cl.Name)}, nil
}

func (v *entraValidator) audienceOK(raw json.RawMessage) bool {
	var one string
	if json.Unmarshal(raw, &one) == nil {
		return slices.Contains(v.audiences, one)
	}
	var many []string
	if json.Unmarshal(raw, &many) == nil {
		for _, a := range many {
			if slices.Contains(v.audiences, a) {
				return true
			}
		}
	}
	return false
}

func decodeSegment(seg string, out any) error {
	b, err := base64.RawURLEncoding.DecodeString(seg)
	if err != nil {
		return errors.New("base64")
	}
	return json.Unmarshal(b, out)
}

// key returns the signing key for kid, fetching the JWKS when it is old or the kid is new
// (Entra rotates keys); refetches are throttled so junk kids can't hammer Microsoft.
func (v *entraValidator) key(ctx context.Context, kid string) (*rsa.PublicKey, error) {
	v.mu.Lock()
	defer v.mu.Unlock()
	now := v.now()
	k, ok := v.keys[kid]
	stale := now.Sub(v.fetchedAt) > jwksMaxAge
	if ok && !stale {
		return k, nil
	}
	if !v.lastAttempt.IsZero() && now.Sub(v.lastAttempt) < jwksMinRefresh {
		if ok {
			return k, nil
		}
		return nil, errors.New("unknown key id")
	}
	v.lastAttempt = now
	keys, err := v.fetch(ctx)
	if err != nil {
		slog.Warn("couldn't refresh Entra signing keys", "error", err)
		if ok {
			return k, nil // keep using the cached key while Microsoft is unreachable
		}
		return nil, errors.New("signing keys unavailable")
	}
	v.keys, v.fetchedAt = keys, now
	if k, ok := keys[kid]; ok {
		return k, nil
	}
	return nil, errors.New("unknown key id")
}

func (v *entraValidator) fetch(ctx context.Context) (map[string]*rsa.PublicKey, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, v.jwksURL, nil)
	if err != nil {
		return nil, err
	}
	resp, err := v.client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("jwks status %d", resp.StatusCode)
	}
	var set struct {
		Keys []struct {
			Kty string `json:"kty"`
			Kid string `json:"kid"`
			Use string `json:"use"`
			N   string `json:"n"`
			E   string `json:"e"`
		} `json:"keys"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, jwksMaxBodyBytes)).Decode(&set); err != nil {
		return nil, err
	}
	keys := map[string]*rsa.PublicKey{}
	for _, k := range set.Keys {
		if k.Kty != "RSA" || k.Kid == "" || (k.Use != "" && k.Use != "sig") {
			continue
		}
		n, err1 := base64.RawURLEncoding.DecodeString(k.N)
		e, err2 := base64.RawURLEncoding.DecodeString(k.E)
		if err1 != nil || err2 != nil || len(e) == 0 || len(e) > 4 {
			continue
		}
		pub := &rsa.PublicKey{N: new(big.Int).SetBytes(n), E: int(new(big.Int).SetBytes(e).Int64())}
		if pub.N.BitLen() < 2048 {
			continue
		}
		keys[k.Kid] = pub
	}
	if len(keys) == 0 {
		return nil, errors.New("jwks has no usable RSA keys")
	}
	return keys, nil
}

// bearerToken reads "Authorization: Bearer <token>".
func bearerToken(r *http.Request) string {
	h := strings.TrimSpace(r.Header.Get("Authorization"))
	scheme, token, ok := strings.Cut(h, " ")
	if !ok || !strings.EqualFold(scheme, "Bearer") {
		return ""
	}
	return strings.TrimSpace(token)
}
