package main

import (
	"bytes"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

// Auth middleware in Entra mode and the global middleware (part 14). Database tests.

func entraClient(t *testing.T) (*testClient, *fakeTenant) {
	t.Helper()
	ft := newFakeTenant(t)
	setupDB(t)
	Cfg.AuthMode = "entra"
	entra = ft.validator()
	return &testClient{t: t, e: newServer()}, ft
}

func (tc *testClient) withToken(token string) *testClient {
	tc.headers = map[string]string{"Authorization": "Bearer " + token}
	return tc
}

func TestEntraMiddlewareRequiresAValidToken(t *testing.T) {
	tc, _ := entraClient(t)
	// The dev header means nothing in Entra mode.
	rec := tc.do(manager, http.MethodGet, "/api/me", nil)
	if rec.Code != http.StatusUnauthorized || !strings.Contains(rec.Body.String(), "sign in required") {
		t.Fatalf("no token: %d %s", rec.Code, rec.Body.String())
	}
	tc.withToken("garbage.token.here").json("", http.MethodGet, "/api/me", nil, http.StatusUnauthorized, nil)
	c := goodClaims()
	c["aud"] = "api://other-app"
	tc.withToken(signRS256(t, "key-a", testKeys(t)[0], c)).json("", http.MethodGet, "/api/me", nil, http.StatusUnauthorized, nil)
	// Legacy routes are protected the same way.
	tc.headers = nil
	tc.json("", http.MethodPost, "/emails", nil, http.StatusUnauthorized, nil)
}

func TestEntraTokenSignsInTheSeededUserAndLinksTheObjectID(t *testing.T) {
	tc, _ := entraClient(t)
	var me MeJSON
	tc.withToken(signRS256(t, "key-a", testKeys(t)[0], goodClaims())).json("", http.MethodGet, "/api/me", nil, http.StatusOK, &me)
	if me.Email != manager || me.Role != RoleManager {
		t.Fatalf("me %+v", me)
	}
	var oid string
	if err := Db.QueryRow(`SELECT entra_oid::text FROM users WHERE email = $1`, manager).Scan(&oid); err != nil || oid != testOID {
		t.Fatalf("entra_oid %q (%v)", oid, err)
	}
	// Once linked, the object id wins even if the email in the token changes.
	c := goodClaims()
	c["preferred_username"] = "renamed@example.com"
	tc.withToken(signRS256(t, "key-a", testKeys(t)[0], c)).json("", http.MethodGet, "/api/me", nil, http.StatusOK, &me)
	if me.Email != manager {
		t.Fatalf("matched %s, want the linked account", me.Email)
	}
}

func TestEntraNewPersonWaitsForApproval(t *testing.T) {
	tc, _ := entraClient(t)
	c := goodClaims()
	c["oid"] = "12345678-1234-1234-1234-123456789abc"
	c["preferred_username"] = "new.person@example.com"
	c["name"] = "New Person"
	tc.withToken(signRS256(t, "key-a", testKeys(t)[0], c))
	// A self-signed-up account sees nothing until a manager approves it.
	for _, path := range []string{"/api/me", "/api/keys", "/api/shifts", "/api/chat/contacts", "/api/task-photos/1"} {
		rec := tc.do("", http.MethodGet, path, nil)
		if rec.Code != http.StatusForbidden || !strings.Contains(rec.Body.String(), "waiting for a manager") {
			t.Fatalf("%s: %d %s", path, rec.Code, rec.Body.String())
		}
	}
	var id int
	var role, name string
	if err := Db.QueryRow(`SELECT user_id, role, name FROM users WHERE email = 'new.person@example.com'`).Scan(&id, &role, &name); err != nil || role != RolePending || name != "New Person" {
		t.Fatalf("row %q %q (%v)", role, name, err)
	}
	// Pending people are not chat contacts and can't be messaged.
	Cfg.AuthMode = "dev"
	tc.headers = nil
	var contacts []ChatUserJSON
	tc.json(manager, http.MethodGet, "/api/chat/contacts", nil, http.StatusOK, &contacts)
	for _, p := range contacts {
		if p.ID == fmt.Sprint(id) {
			t.Fatal("pending user listed as a contact")
		}
	}
	tc.json(manager, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": fmt.Sprint(id)}, http.StatusForbidden, nil)
	// After a manager sets a role, the same token works.
	tc.json(manager, http.MethodPut, fmt.Sprintf("/api/users/%d/role", id), map[string]string{"role": RoleWorker}, http.StatusNoContent, nil)
	Cfg.AuthMode = "entra"
	var me MeJSON
	tc.withToken(signRS256(t, "key-a", testKeys(t)[0], c)).json("", http.MethodGet, "/api/me", nil, http.StatusOK, &me)
	if me.Role != RoleWorker {
		t.Fatalf("me %+v", me)
	}
}

func TestLegacyRoutesNeedTheRightRole(t *testing.T) {
	tc := newTestClient(t)
	tc.json(worker, http.MethodPost, "/emails", nil, http.StatusForbidden, nil)
	tc.json(worker, http.MethodPost, "/newUser", map[string]string{"email": "x@example.com", "name": "X"}, http.StatusForbidden, nil)
	tc.json(worker, http.MethodPost, "/userId", map[string]string{"email": manager}, http.StatusForbidden, nil)
	if rec := tc.do(manager, http.MethodPost, "/emails", nil); rec.Code != http.StatusOK {
		t.Fatalf("manager /emails: %d", rec.Code)
	}
	// Other legacy reads stay open to every signed-in role.
	if rec := tc.do(worker, http.MethodPost, "/areas", nil); rec.Code == http.StatusForbidden || rec.Code == http.StatusUnauthorized {
		t.Fatalf("worker /areas: %d", rec.Code)
	}
}

func TestSecurityHeaders(t *testing.T) {
	tc := newTestClient(t)
	rec := tc.do(manager, http.MethodGet, "/api/me", nil)
	for h, want := range map[string]string{
		"X-Content-Type-Options":  "nosniff",
		"X-Frame-Options":         "DENY",
		"Content-Security-Policy": "default-src 'none'; frame-ancestors 'none'",
		"Referrer-Policy":         "no-referrer",
	} {
		if got := rec.Header().Get(h); got != want {
			t.Errorf("%s = %q, want %q", h, got, want)
		}
	}
}

func TestCORSIsOffUnlessOriginsAreListed(t *testing.T) {
	tc := newTestClient(t)
	tc.headers = map[string]string{"Origin": "https://evil.example.com"}
	if got := tc.do(manager, http.MethodGet, "/api/me", nil).Header().Get("Access-Control-Allow-Origin"); got != "" {
		t.Fatalf("CORS header %q without configured origins", got)
	}

	Cfg.CORSOrigins = []string{"https://admin.example.com"}
	tc.e = newServer()
	if got := tc.do(manager, http.MethodGet, "/api/me", nil).Header().Get("Access-Control-Allow-Origin"); got != "" {
		t.Fatalf("unlisted origin allowed: %q", got)
	}
	tc.headers = map[string]string{"Origin": "https://admin.example.com"}
	if got := tc.do(manager, http.MethodGet, "/api/me", nil).Header().Get("Access-Control-Allow-Origin"); got != "https://admin.example.com" {
		t.Fatalf("listed origin: %q", got)
	}
}

func TestRateLimitPerClient(t *testing.T) {
	tc := newTestClient(t)
	Cfg.RateLimitRPS, Cfg.RateLimitBurst = 1, 3
	tc.e = newServer()
	codes := []int{}
	for range 5 {
		codes = append(codes, tc.do(manager, http.MethodGet, "/api/me", nil).Code)
	}
	if codes[0] != http.StatusOK || codes[2] != http.StatusOK || codes[4] != http.StatusTooManyRequests {
		t.Fatalf("codes %v", codes)
	}
	// Health checks are never limited.
	if rec := tc.do("", http.MethodGet, "/api/health", nil); rec.Code != http.StatusOK {
		t.Fatalf("health limited: %d", rec.Code)
	}
	// Another client has its own budget.
	req := httptest.NewRequest(http.MethodGet, "/api/me", nil)
	req.RemoteAddr = "203.0.113.9:4000"
	rec := httptest.NewRecorder()
	tc.e.ServeHTTP(rec, req)
	if rec.Code != http.StatusOK {
		t.Fatalf("other client: %d", rec.Code)
	}
}

func TestRequestBodyLimits(t *testing.T) {
	tc := newTestClient(t)
	big := `{"title":"` + strings.Repeat("a", maxJSONBodyBytes) + `"}`
	req := httptest.NewRequest(http.MethodPost, "/api/shifts", bytes.NewReader([]byte(big)))
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Dev-User", manager)
	rec := httptest.NewRecorder()
	tc.e.ServeHTTP(rec, req)
	if rec.Code != http.StatusRequestEntityTooLarge {
		t.Fatalf("2 MB JSON: %d", rec.Code)
	}
	// Photos may be up to 5 MB, more is refused before the handler reads it.
	tooBig := make([]byte, maxImageBodyBytes+1)
	if rec := tc.do(worker, http.MethodPost, "/api/task-photos", tooBig); rec.Code != http.StatusRequestEntityTooLarge {
		t.Fatalf("oversized photo: %d", rec.Code)
	}
	// A 2 MB body is fine for a photo route (it fails later only because it isn't a JPEG).
	if rec := tc.do(worker, http.MethodPost, "/api/task-photos", make([]byte, 2<<20)); rec.Code == http.StatusRequestEntityTooLarge {
		t.Fatal("2 MB photo refused by the JSON limit")
	}
}
