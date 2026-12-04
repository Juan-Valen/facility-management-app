package main

import (
	"net/http"
	"testing"
)

// Offline writes are retried with the same Idempotency-Key: the second try must return the first result.
func TestRetriedCheckoutOrdersOnce(t *testing.T) {
	tc := newTestClient(t)
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 2}, http.StatusOK, nil)
	tc.headers = map[string]string{"Idempotency-Key": "offline-order-1"}
	var first, again OrderJSON
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, &first)
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusOK, &again) // cart is empty now, still fine
	if again.ID != first.ID || again.TotalQuantity != 2 {
		t.Fatalf("%+v vs %+v", again, first)
	}
	var n int
	_ = Db.QueryRow(`SELECT count(*) FROM orders`).Scan(&n)
	if n != 1 {
		t.Fatalf("%d orders", n)
	}
	// Another user may use the same key: keys are per user.
	tc.json(worker2, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 1}, http.StatusOK, nil)
	tc.json(worker2, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, nil)
	tc.headers = map[string]string{"Idempotency-Key": string(make([]byte, 65))}
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusBadRequest, nil)
}

func TestRetriedKeyCheckoutIsNotAConflict(t *testing.T) {
	tc := newTestClient(t)
	tc.headers = map[string]string{"Idempotency-Key": "offline-key-1"}
	var k KeyItemJSON
	tc.json(worker, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusOK, &k)
	tc.json(worker, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusOK, &k) // the retry
	if k.CheckedOutBy == nil || *k.CheckedOutBy != "Bob Johnson" {
		t.Fatalf("%+v", k)
	}
	tc.headers = nil
	tc.json(worker2, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusConflict, nil)
	// Returned meanwhile, then the old checkout is retried: no new checkout.
	tc.json(worker, http.MethodPost, "/api/keys/1/return", nil, http.StatusOK, nil)
	tc.headers = map[string]string{"Idempotency-Key": "offline-key-1"}
	tc.json(worker, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusOK, &k)
	if k.CheckedOutBy != nil {
		t.Fatal("a retried checkout checked the key out again")
	}
	var n int
	_ = Db.QueryRow(`SELECT count(*) FROM key_checkouts WHERE set_id = 1`).Scan(&n)
	if n != 1 {
		t.Fatalf("%d checkouts", n)
	}
}
