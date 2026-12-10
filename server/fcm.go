package main

import (
	"bytes"
	"context"
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"strings"
	"sync"
	"time"
)

// FCM HTTP v1 sender, scaffolded for when the Firebase project exists (see README "Push notifications").
// Configure with FCM_PROJECT_ID and FCM_CREDENTIALS_FILE (a service-account JSON; never commit it).
// Without them the server keeps notifications in the inbox only and the apps show them as local notifications.

type serviceAccount struct {
	ClientEmail string `json:"client_email"`
	PrivateKey  string `json:"private_key"`
	TokenURI    string `json:"token_uri"`
}

type fcmPusher struct {
	project string
	account serviceAccount
	key     *rsa.PrivateKey
	client  *http.Client

	mu      sync.Mutex
	token   string
	expires time.Time
}

func newFCMFromEnv() Pusher {
	project, file := os.Getenv("FCM_PROJECT_ID"), os.Getenv("FCM_CREDENTIALS_FILE")
	if project == "" || file == "" {
		log.Println("Push: FCM not configured (FCM_PROJECT_ID / FCM_CREDENTIALS_FILE); notifications go to the in-app inbox only")
		return nil
	}
	p, err := newFCM(project, file)
	if err != nil {
		log.Printf("Push: FCM disabled: %v", err)
		return nil
	}
	log.Println("Push: FCM enabled for project", project)
	return p
}

func newFCM(project, credentialsFile string) (*fcmPusher, error) {
	raw, err := os.ReadFile(credentialsFile)
	if err != nil {
		return nil, err
	}
	var sa serviceAccount
	if err := json.Unmarshal(raw, &sa); err != nil {
		return nil, fmt.Errorf("credentials: %w", err)
	}
	block, _ := pem.Decode([]byte(sa.PrivateKey))
	if block == nil {
		return nil, errors.New("credentials: no private key")
	}
	k, err := x509.ParsePKCS8PrivateKey(block.Bytes)
	if err != nil {
		return nil, fmt.Errorf("credentials: %w", err)
	}
	key, ok := k.(*rsa.PrivateKey)
	if !ok {
		return nil, errors.New("credentials: not an RSA key")
	}
	if sa.TokenURI == "" {
		sa.TokenURI = "https://oauth2.googleapis.com/token"
	}
	return &fcmPusher{project: project, account: sa, key: key, client: &http.Client{Timeout: 10 * time.Second}}, nil
}

// accessToken: OAuth2 JWT-bearer flow for the service account, cached until shortly before it expires.
func (p *fcmPusher) accessToken(ctx context.Context) (string, error) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.token != "" && time.Now().Before(p.expires.Add(-time.Minute)) {
		return p.token, nil
	}
	enc := base64.RawURLEncoding
	header := enc.EncodeToString([]byte(`{"alg":"RS256","typ":"JWT"}`))
	now := time.Now()
	claims, _ := json.Marshal(map[string]any{
		"iss": p.account.ClientEmail, "scope": "https://www.googleapis.com/auth/firebase.messaging",
		"aud": p.account.TokenURI, "iat": now.Unix(), "exp": now.Add(time.Hour).Unix(),
	})
	unsigned := header + "." + enc.EncodeToString(claims)
	sum := sha256.Sum256([]byte(unsigned))
	sig, err := rsa.SignPKCS1v15(rand.Reader, p.key, crypto.SHA256, sum[:])
	if err != nil {
		return "", err
	}
	form := url.Values{"grant_type": {"urn:ietf:params:oauth:grant-type:jwt-bearer"}, "assertion": {unsigned + "." + enc.EncodeToString(sig)}}
	req, _ := http.NewRequestWithContext(ctx, http.MethodPost, p.account.TokenURI, strings.NewReader(form.Encode()))
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	resp, err := p.client.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	var out struct {
		AccessToken string `json:"access_token"`
		ExpiresIn   int    `json:"expires_in"`
	}
	if resp.StatusCode != http.StatusOK || json.NewDecoder(resp.Body).Decode(&out) != nil || out.AccessToken == "" {
		return "", fmt.Errorf("fcm auth failed: HTTP %d", resp.StatusCode)
	}
	p.token, p.expires = out.AccessToken, now.Add(time.Duration(out.ExpiresIn)*time.Second)
	return p.token, nil
}

func (p *fcmPusher) Push(ctx context.Context, token string, n Notification) error {
	access, err := p.accessToken(ctx)
	if err != nil {
		return err
	}
	data := map[string]string{"kind": n.Kind}
	for k, v := range n.Data {
		data[k] = v
	}
	body, _ := json.Marshal(map[string]any{"message": map[string]any{
		"token":        token,
		"notification": map[string]string{"title": n.Title, "body": n.Body},
		"data":         data,
		"android":      map[string]any{"priority": "high"},
	}})
	req, _ := http.NewRequestWithContext(ctx, http.MethodPost,
		"https://fcm.googleapis.com/v1/projects/"+url.PathEscape(p.project)+"/messages:send", bytes.NewReader(body))
	req.Header.Set("Authorization", "Bearer "+access)
	req.Header.Set("Content-Type", "application/json")
	resp, err := p.client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusOK {
		return nil
	}
	msg, _ := io.ReadAll(io.LimitReader(resp.Body, 2048))
	if resp.StatusCode == http.StatusNotFound || bytes.Contains(msg, []byte("UNREGISTERED")) {
		return ErrTokenGone
	}
	return fmt.Errorf("fcm send: HTTP %d", resp.StatusCode)
}
