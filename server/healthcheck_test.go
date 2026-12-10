package main

import (
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func portOf(t *testing.T, url string) string {
	t.Helper()
	_, port, err := net.SplitHostPort(strings.TrimPrefix(url, "http://"))
	if err != nil {
		t.Fatal(err)
	}
	return port
}

func TestHealthcheckHealthy(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/api/health" {
			http.NotFound(w, r)
			return
		}
		w.WriteHeader(http.StatusOK)
	}))
	defer srv.Close()
	if code := runHealthcheck(portOf(t, srv.URL)); code != 0 {
		t.Fatalf("exit code %d, want 0", code)
	}
}

func TestHealthcheckUnhealthy(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusServiceUnavailable)
	}))
	port := portOf(t, srv.URL)
	if code := runHealthcheck(port); code != 1 {
		t.Fatalf("503: exit code %d, want 1", code)
	}
	srv.Close()
	if code := runHealthcheck(port); code != 1 {
		t.Fatalf("server down: exit code %d, want 1", code)
	}
}
