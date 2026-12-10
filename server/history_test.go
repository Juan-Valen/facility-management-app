package main

import (
	"net/http"
	"testing"
)

func TestKeyHistoryAndOverdueFlag(t *testing.T) {
	tc := newTestClient(t)
	var k KeyItemJSON
	tc.json(worker, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusOK, &k)
	if k.CheckedOutAt == nil || k.Overdue {
		t.Fatalf("fresh checkout: %+v", k)
	}
	var hist []KeyHistoryJSON
	tc.json(worker, http.MethodGet, "/api/keys/1/history", nil, http.StatusOK, &hist)
	if len(hist) != 1 || hist[0].UserName != "Bob Johnson" || hist[0].ReturnedAt != nil || hist[0].Overdue || hist[0].Late {
		t.Fatalf("%+v", hist)
	}

	// 13 hours out with no shift: overdue in the key list and the history.
	tc.exec(`UPDATE key_checkouts SET checked_out_at = now() - interval '13 hours' WHERE set_id = 1`)
	var keys []KeyItemJSON
	tc.json(worker, http.MethodGet, "/api/keys", nil, http.StatusOK, &keys)
	for _, x := range keys {
		if (x.ID == "1") != x.Overdue {
			t.Fatalf("key %s overdue=%v", x.ID, x.Overdue)
		}
	}
	tc.json(worker, http.MethodGet, "/api/keys/1/history", nil, http.StatusOK, &hist)
	if !hist[0].Overdue || hist[0].Minutes < 13*60 {
		t.Fatalf("%+v", hist[0])
	}

	// A manager returns it for Bob: no longer overdue, but recorded as late and who returned it.
	tc.json(manager, http.MethodPost, "/api/keys/1/return", nil, http.StatusOK, &k)
	if k.Overdue || k.CheckedOutAt != nil {
		t.Fatalf("%+v", k)
	}
	// Bob takes it again and brings it back on time.
	tc.json(worker, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusOK, nil)
	tc.json(worker, http.MethodPost, "/api/keys/1/return", nil, http.StatusOK, nil)
	tc.json(worker2, http.MethodGet, "/api/keys/1/history", nil, http.StatusOK, &hist)
	if len(hist) != 2 {
		t.Fatalf("%d entries", len(hist))
	}
	newest, oldest := hist[0], hist[1]
	if newest.Late || newest.Overdue || newest.ReturnedAt == nil || newest.ReturnedBy != nil {
		t.Fatalf("newest %+v", newest)
	}
	if !oldest.Late || oldest.Overdue || oldest.ReturnedBy == nil || *oldest.ReturnedBy != "John Doe" {
		t.Fatalf("oldest %+v", oldest)
	}

	tc.json(worker, http.MethodGet, "/api/keys/1/history?limit=1", nil, http.StatusOK, &hist)
	if len(hist) != 1 {
		t.Fatalf("limit: %d", len(hist))
	}
	tc.json(worker, http.MethodGet, "/api/keys/1/history?limit=0", nil, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodGet, "/api/keys/1/history?limit=x", nil, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodGet, "/api/keys/999/history", nil, http.StatusNotFound, nil)
	tc.json(worker, http.MethodGet, "/api/keys/2/history", nil, http.StatusOK, &hist)
	if len(hist) != 0 {
		t.Fatalf("key 2: %+v", hist)
	}
}
