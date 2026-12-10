package main

import (
	"bytes"
	"database/sql"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"regexp"
	"strings"
	"testing"

	"github.com/labstack/echo/v5"
)

// Handler tests run against a real PostgreSQL database built from database/init.sql.
// Set TEST_DATABASE_URL (e.g. postgres://localhost:5432/weclean_test?sslmode=disable);
// the database is wiped for every test. Without it, these tests are skipped.

var grantLine = regexp.MustCompile(`(?m)^\s*GRANT .*$`)

func schemaSQL(t *testing.T) string {
	t.Helper()
	raw, err := os.ReadFile("../database/init.sql")
	if err != nil {
		t.Fatal(err)
	}
	s := string(raw)
	// Skip CREATE USER / CREATE DATABASE / \c: the test database already exists.
	if i := strings.Index(s, `\c facility_management;`); i >= 0 {
		s = s[i+len(`\c facility_management;`):]
	}
	return grantLine.ReplaceAllString(s, "")
}

// setupDB resets the test database and points the handlers at it.
func setupDB(t *testing.T) {
	t.Helper()
	url := os.Getenv("TEST_DATABASE_URL")
	if url == "" {
		t.Skip("TEST_DATABASE_URL not set: skipping database test")
	}
	db, err := sql.Open("pgx", url)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { db.Close() })
	if _, err := db.Exec(`DROP SCHEMA public CASCADE; CREATE SCHEMA public;`); err != nil {
		t.Fatal(err)
	}
	if _, err := db.Exec(schemaSQL(t)); err != nil {
		t.Fatalf("applying init.sql: %v", err)
	}
	old, oldCfg := Db, Cfg
	Db = db
	oldEntra := entra
	Cfg = defaultConfig()
	Cfg.AuthMode = "dev"
	Cfg.RateLimitRPS = 0 // handler tests fire many requests from one address; security_test turns it on
	t.Cleanup(func() { Db, Cfg, entra = old, oldCfg, oldEntra })
}

type testClient struct {
	// headers are added to every request (e.g. Idempotency-Key).
	headers map[string]string
	t       *testing.T
	e       *echo.Echo
}

func newTestClient(t *testing.T) *testClient {
	setupDB(t)
	return &testClient{t: t, e: newServer()}
}

const (
	manager = "john.doe@example.com"    // seeded Manager
	worker  = "bob.johnson@example.com" // seeded Worker
	worker2 = "alice.williams@example.com"
)

// do sends a request as user (dev auth header) and returns the recorder.
func (tc *testClient) do(user, method, path string, body any) *httptest.ResponseRecorder {
	tc.t.Helper()
	var r io.Reader
	contentType := ""
	switch b := body.(type) {
	case nil:
	case []byte:
		r = bytes.NewReader(b)
		contentType = "image/jpeg"
	default:
		raw, err := json.Marshal(b)
		if err != nil {
			tc.t.Fatal(err)
		}
		r = bytes.NewReader(raw)
		contentType = "application/json"
	}
	req := httptest.NewRequest(method, path, r)
	if contentType != "" {
		req.Header.Set("Content-Type", contentType)
	}
	if user != "" {
		req.Header.Set("X-Dev-User", user)
	}
	for k, v := range tc.headers {
		req.Header.Set(k, v)
	}
	rec := httptest.NewRecorder()
	tc.e.ServeHTTP(rec, req)
	return rec
}

// json sends a request, checks the status and decodes the response into out (if not nil).
func (tc *testClient) json(user, method, path string, body any, want int, out any) {
	tc.t.Helper()
	rec := tc.do(user, method, path, body)
	if rec.Code != want {
		tc.t.Fatalf("%s %s: status %d, want %d; body %s", method, path, rec.Code, want, rec.Body.String())
	}
	if out != nil {
		if err := json.Unmarshal(rec.Body.Bytes(), out); err != nil {
			tc.t.Fatalf("%s %s: decoding %s: %v", method, path, rec.Body.String(), err)
		}
	}
}

func (tc *testClient) exec(query string, args ...any) {
	tc.t.Helper()
	if _, err := Db.Exec(query, args...); err != nil {
		tc.t.Fatal(err)
	}
}

var _ = http.StatusOK
