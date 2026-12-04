package main

import (
	"context"
	"crypto"
	"crypto/hmac"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"math/big"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

// A fake Entra tenant: an RSA key set served as JWKS, and a signer for test tokens.

const (
	testTenant   = "11111111-2222-3333-4444-555555555555"
	testAudience = "api://weclean-test"
	testScope    = "access_as_user"
	testOID      = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
)

var testNow = time.Date(2026, 12, 4, 12, 0, 0, 0, time.UTC)

type fakeTenant struct {
	t       *testing.T
	mu      sync.Mutex
	keys    map[string]*rsa.PrivateKey // kid -> key published in the JWKS
	fetches atomic.Int32
	server  *httptest.Server
}

var (
	keyCacheOnce sync.Once
	keyCache     []*rsa.PrivateKey
)

// testKeys makes RSA keys once per test run (generation is slow).
func testKeys(t *testing.T) []*rsa.PrivateKey {
	keyCacheOnce.Do(func() {
		for range 3 {
			k, err := rsa.GenerateKey(rand.Reader, 2048)
			if err != nil {
				t.Fatal(err)
			}
			keyCache = append(keyCache, k)
		}
	})
	return keyCache
}

func newFakeTenant(t *testing.T) *fakeTenant {
	ft := &fakeTenant{t: t, keys: map[string]*rsa.PrivateKey{"key-a": testKeys(t)[0]}}
	ft.server = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		ft.fetches.Add(1)
		ft.mu.Lock()
		defer ft.mu.Unlock()
		type jwk struct {
			Kty string `json:"kty"`
			Use string `json:"use"`
			Kid string `json:"kid"`
			N   string `json:"n"`
			E   string `json:"e"`
		}
		var set struct {
			Keys []jwk `json:"keys"`
		}
		for kid, k := range ft.keys {
			set.Keys = append(set.Keys, jwk{"RSA", "sig", kid,
				base64.RawURLEncoding.EncodeToString(k.N.Bytes()),
				base64.RawURLEncoding.EncodeToString(big.NewInt(int64(k.E)).Bytes())})
		}
		_ = json.NewEncoder(w).Encode(set)
	}))
	t.Cleanup(ft.server.Close)
	return ft
}

func (ft *fakeTenant) publish(kid string, k *rsa.PrivateKey) {
	ft.mu.Lock()
	defer ft.mu.Unlock()
	ft.keys = map[string]*rsa.PrivateKey{kid: k}
}

func (ft *fakeTenant) validator() *entraValidator {
	v := newEntraValidator(testTenant, []string{testAudience, "client-id-guid"}, testScope, "")
	v.jwksURL = ft.server.URL
	v.now = func() time.Time { return testNow }
	return v
}

// claims for a valid token of the seeded manager; tests change what they need.
func goodClaims() map[string]any {
	return map[string]any{
		"iss":                "https://login.microsoftonline.com/" + testTenant + "/v2.0",
		"aud":                testAudience,
		"tid":                testTenant,
		"oid":                testOID,
		"scp":                "openid " + testScope,
		"name":               "John Doe",
		"preferred_username": "John.Doe@example.com",
		"exp":                testNow.Add(time.Hour).Unix(),
		"nbf":                testNow.Add(-time.Minute).Unix(),
	}
}

func b64json(t *testing.T, v any) string {
	raw, err := json.Marshal(v)
	if err != nil {
		t.Fatal(err)
	}
	return base64.RawURLEncoding.EncodeToString(raw)
}

func signRS256(t *testing.T, kid string, key *rsa.PrivateKey, claims map[string]any) string {
	t.Helper()
	signing := b64json(t, map[string]string{"alg": "RS256", "typ": "JWT", "kid": kid}) + "." + b64json(t, claims)
	digest := sha256.Sum256([]byte(signing))
	sig, err := rsa.SignPKCS1v15(rand.Reader, key, crypto.SHA256, digest[:])
	if err != nil {
		t.Fatal(err)
	}
	return signing + "." + base64.RawURLEncoding.EncodeToString(sig)
}

func TestEntraAcceptsAValidToken(t *testing.T) {
	ft := newFakeTenant(t)
	id, err := ft.validator().Validate(context.Background(), signRS256(t, "key-a", testKeys(t)[0], goodClaims()))
	if err != nil {
		t.Fatal(err)
	}
	if id.OID != testOID || id.Email != "john.doe@example.com" || id.Name != "John Doe" {
		t.Fatalf("identity %+v", id)
	}
}

func TestEntraAcceptsV1IssuerAndAudienceList(t *testing.T) {
	ft := newFakeTenant(t)
	c := goodClaims()
	c["iss"] = "https://sts.windows.net/" + testTenant + "/"
	c["aud"] = []string{"something-else", "client-id-guid"}
	if _, err := ft.validator().Validate(context.Background(), signRS256(t, "key-a", testKeys(t)[0], c)); err != nil {
		t.Fatal(err)
	}
}

func TestEntraAcceptsExternalIDIssuer(t *testing.T) {
	ft := newFakeTenant(t)
	c := goodClaims()
	c["iss"] = "https://" + testTenant + ".ciamlogin.com/" + testTenant + "/v2.0"
	if _, err := ft.validator().Validate(context.Background(), signRS256(t, "key-a", testKeys(t)[0], c)); err != nil {
		t.Fatal(err)
	}
	// Another tenant's CIAM issuer is still refused.
	c["iss"] = "https://99999999-2222-3333-4444-555555555555.ciamlogin.com/99999999-2222-3333-4444-555555555555/v2.0"
	if _, err := ft.validator().Validate(context.Background(), signRS256(t, "key-a", testKeys(t)[0], c)); err == nil {
		t.Fatal("foreign CIAM issuer accepted")
	}
}

func TestEntraCIAMKeyEndpoint(t *testing.T) {
	if got := newEntraValidator(testTenant, []string{testAudience}, "", "sivus").jwksURL; got != "https://sivus.ciamlogin.com/"+testTenant+"/discovery/v2.0/keys" {
		t.Fatalf("jwks %s", got)
	}
	if got := newEntraValidator(testTenant, []string{testAudience}, "", "").jwksURL; !strings.HasPrefix(got, "https://login.microsoftonline.com/") {
		t.Fatalf("jwks %s", got)
	}
}

func TestEntraRejectsBadTokens(t *testing.T) {
	ft := newFakeTenant(t)
	key := testKeys(t)[0]
	other := testKeys(t)[1]
	with := func(change func(map[string]any)) string {
		c := goodClaims()
		change(c)
		return signRS256(t, "key-a", key, c)
	}
	good := signRS256(t, "key-a", key, goodClaims())
	parts := strings.Split(good, ".")
	hsMac := hmac.New(sha256.New, []byte("secret"))
	hsSigning := b64json(t, map[string]string{"alg": "HS256", "kid": "key-a"}) + "." + parts[1]
	hsMac.Write([]byte(hsSigning))

	cases := map[string]string{
		"empty":               "",
		"not a jwt":           "abc.def",
		"wrong audience":      with(func(c map[string]any) { c["aud"] = "api://someone-else" }),
		"wrong issuer":        with(func(c map[string]any) { c["iss"] = "https://login.microsoftonline.com/evil/v2.0" }),
		"other tenant":        with(func(c map[string]any) { c["tid"] = "99999999-2222-3333-4444-555555555555" }),
		"expired":             with(func(c map[string]any) { c["exp"] = testNow.Add(-10 * time.Minute).Unix() }),
		"no exp":              with(func(c map[string]any) { delete(c, "exp") }),
		"not valid yet":       with(func(c map[string]any) { c["nbf"] = testNow.Add(10 * time.Minute).Unix() }),
		"missing scope":       with(func(c map[string]any) { c["scp"] = "openid profile" }),
		"no object id":        with(func(c map[string]any) { delete(c, "oid") }),
		"object id not uuid":  with(func(c map[string]any) { c["oid"] = "1' OR '1'='1" }),
		"signed by other key": signRS256(t, "key-a", other, goodClaims()),
		"tampered claims":     parts[0] + "." + b64json(t, map[string]any{"aud": testAudience, "oid": testOID}) + "." + parts[2],
		"alg none":            b64json(t, map[string]string{"alg": "none", "kid": "key-a"}) + "." + parts[1] + ".",
		"alg HS256":           hsSigning + "." + base64.RawURLEncoding.EncodeToString(hsMac.Sum(nil)),
		"unknown kid":         signRS256(t, "key-zzz", key, goodClaims()),
		"too long":            strings.Repeat("a", maxTokenBytes+1),
	}
	v := ft.validator()
	for name, token := range cases {
		if _, err := v.Validate(context.Background(), token); err == nil {
			t.Errorf("%s: accepted", name)
		}
	}
}

func TestEntraFollowsKeyRotationButThrottlesRefetches(t *testing.T) {
	ft := newFakeTenant(t)
	v := ft.validator()
	keys := testKeys(t)
	if _, err := v.Validate(context.Background(), signRS256(t, "key-a", keys[0], goodClaims())); err != nil {
		t.Fatal(err)
	}
	if n := ft.fetches.Load(); n != 1 {
		t.Fatalf("fetches %d, want 1", n)
	}
	// Microsoft rotates to key-b.
	ft.publish("key-b", keys[1])
	rotated := signRS256(t, "key-b", keys[1], goodClaims())
	if _, err := v.Validate(context.Background(), rotated); err == nil {
		t.Fatal("new kid accepted inside the refetch throttle window")
	}
	if n := ft.fetches.Load(); n != 1 {
		t.Fatalf("refetched inside the throttle window (%d fetches)", n)
	}
	v.now = func() time.Time { return testNow.Add(2 * time.Minute) }
	if _, err := v.Validate(context.Background(), rotated); err != nil {
		t.Fatalf("after the window: %v", err)
	}
	// Junk kids don't cause a fetch per request.
	for range 5 {
		_, _ = v.Validate(context.Background(), signRS256(t, "junk", keys[2], goodClaims()))
	}
	if n := ft.fetches.Load(); n != 2 {
		t.Fatalf("fetches %d, want 2", n)
	}
}

func TestBearerToken(t *testing.T) {
	for header, want := range map[string]string{
		"Bearer abc":   "abc",
		"bearer  abc ": "abc",
		"Basic abc":    "",
		"Bearer":       "",
		"":             "",
	} {
		r := httptest.NewRequest(http.MethodGet, "/", nil)
		r.Header.Set("Authorization", header)
		if got := bearerToken(r); got != want {
			t.Errorf("%q: got %q, want %q", header, got, want)
		}
	}
}

func TestConfigValidation(t *testing.T) {
	ok := defaultConfig()
	if err := ok.validate(); err != nil {
		t.Fatalf("dev default: %v", err)
	}
	entraOK := defaultConfig()
	entraOK.AuthMode, entraOK.EntraTenantID, entraOK.EntraAudiences = "entra", testTenant, []string{testAudience}
	entraOK.CORSOrigins = []string{"https://admin.example.com"}
	if err := entraOK.validate(); err != nil {
		t.Fatalf("entra: %v", err)
	}
	bad := map[string]func(*Config){
		"unknown mode":    func(c *Config) { c.AuthMode = "none" },
		"entra no tenant": func(c *Config) { c.AuthMode, c.EntraAudiences = "entra", []string{testAudience} },
		"entra no aud":    func(c *Config) { c.AuthMode, c.EntraTenantID = "entra", testTenant },
		"cors star":       func(c *Config) { c.CORSOrigins = []string{"*"} },
		"ciam url": func(c *Config) {
			c.AuthMode, c.EntraTenantID, c.EntraAudiences, c.EntraCIAMDomain = "entra", testTenant, []string{testAudience}, "https://evil"
		},
		"cors http": func(c *Config) { c.CORSOrigins = []string{"http://evil.example.com"} },
	}
	for name, change := range bad {
		c := defaultConfig()
		change(&c)
		if c.validate() == nil {
			t.Errorf("%s: accepted", name)
		}
	}
}
