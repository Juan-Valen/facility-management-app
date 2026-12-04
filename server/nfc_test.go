package main

import (
	"net/http"
	"testing"
)

func TestNormalizeTag(t *testing.T) {
	if got := normalizeTag(" 04:a2:3b-1c 5d6e80 "); got != "04A23B1C5D6E80" {
		t.Fatal(got)
	}
	if !nfcUIDPattern.MatchString("04A23B1C5D6E80") || nfcUIDPattern.MatchString("04A23") || nfcUIDPattern.MatchString("ZZZZZZZZ") {
		t.Fatal("uid pattern")
	}
}

func TestKeyByTag(t *testing.T) {
	tc := newTestClient(t)
	var k KeyItemJSON
	tc.json(worker, http.MethodGet, "/api/keys/by-tag/04a23b1c5d6e80", nil, http.StatusOK, &k)
	if k.ID != "1" || k.Tag != "04A23B1C5D6E80" || k.Area != "Helsinki Central Office - Normal" || k.CheckedOutBy != nil {
		t.Fatalf("%+v", k)
	}
	// Juan's older rfid values still work for sets without a real tag.
	tc.json(worker, http.MethodGet, "/api/keys/by-tag/AAAA", nil, http.StatusOK, &k)
	if k.Name != "Key set 5.1" {
		t.Fatalf("%+v", k)
	}
	tc.json(worker, http.MethodGet, "/api/keys/by-tag/04FFFFFFFFFFFF", nil, http.StatusNotFound, nil)
	tc.json(worker, http.MethodGet, "/api/keys/by-tag/bad!tag", nil, http.StatusBadRequest, nil)
}

func TestRegisterKeyTag(t *testing.T) {
	tc := newTestClient(t)
	var k KeyItemJSON
	tc.json(manager, http.MethodPut, "/api/keys/5/tag", map[string]string{"uid": "04:11:22:33:44:55:66"}, http.StatusOK, &k)
	if k.ID != "5" || k.Tag != "04112233445566" {
		t.Fatalf("%+v", k)
	}
	tc.json(worker, http.MethodGet, "/api/keys/by-tag/04112233445566", nil, http.StatusOK, &k)
	if k.ID != "5" {
		t.Fatalf("%+v", k)
	}
	// Same tag again on the same set is fine; on another set it's a conflict.
	tc.json(manager, http.MethodPut, "/api/keys/5/tag", map[string]string{"uid": "04112233445566"}, http.StatusOK, nil)
	tc.json(manager, http.MethodPut, "/api/keys/6/tag", map[string]string{"uid": "04112233445566"}, http.StatusConflict, nil)
	tc.json(manager, http.MethodPut, "/api/keys/9999/tag", map[string]string{"uid": "04112233445577"}, http.StatusNotFound, nil)
	tc.json(manager, http.MethodPut, "/api/keys/5/tag", map[string]string{"uid": "hello"}, http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPut, "/api/keys/x/tag", map[string]string{"uid": "04112233445566"}, http.StatusBadRequest, nil)
}
