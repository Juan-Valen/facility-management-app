package main

import (
	"net/http"
	"testing"
)

func TestSuggestedQuantity(t *testing.T) {
	for _, c := range []struct{ stock, min, want int }{
		{2, 10, 18}, {0, 10, 20}, {9, 10, 11}, {-3, 10, 20}, {5, 0, 1}, {10, 10, 10},
	} {
		if got := suggestedQuantity(c.stock, c.min); got != c.want {
			t.Errorf("suggestedQuantity(%d, %d) = %d, want %d", c.stock, c.min, got, c.want)
		}
	}
}

func TestLowStockListUsesPerProductMinimum(t *testing.T) {
	tc := newTestClient(t)
	var list []ProductJSON
	tc.json(worker, http.MethodGet, "/api/products/low-stock", nil, http.StatusOK, &list)
	ids := []string{}
	for _, p := range list {
		ids = append(ids, p.ID)
	}
	// Seed: PRD-4 0, PRD-2 2, PRD-8 4, PRD-12 6, PRD-3 9 (min 10) — emptiest first.
	want := []string{"PRD-4", "PRD-2", "PRD-8", "PRD-12", "PRD-3"}
	if len(ids) < len(want) {
		t.Fatalf("got %v", ids)
	}
	for i, id := range want {
		if ids[i] != id {
			t.Fatalf("order %v, want prefix %v", ids, want)
		}
	}
	if list[1].SuggestedQuantity == nil || *list[1].SuggestedQuantity != 18 || list[1].MinStock != 10 {
		t.Fatalf("%+v", list[1])
	}

	// Raising PRD-1's minimum above its stock (60) makes it low stock everywhere.
	tc.json(worker, http.MethodPut, "/api/products/PRD-1/min-stock", map[string]int{"minStock": 100}, http.StatusForbidden, nil)
	var p ProductJSON
	tc.json(manager, http.MethodPut, "/api/products/PRD-1/min-stock", map[string]int{"minStock": 100}, http.StatusOK, &p)
	if p.MinStock != 100 || p.SuggestedQuantity != nil {
		t.Fatalf("%+v", p)
	}
	var low []ProductJSON
	tc.json(worker, http.MethodGet, "/api/products?status=LowStock", nil, http.StatusOK, &low)
	found := false
	for _, x := range low {
		found = found || x.ID == "PRD-1"
	}
	if !found {
		t.Fatal("PRD-1 not in the LowStock filter")
	}
	tc.json(manager, http.MethodPut, "/api/products/PRD-1/min-stock", map[string]int{"minStock": -1}, http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPut, "/api/products/PRD-1/min-stock", map[string]any{}, http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPut, "/api/products/PRD-999/min-stock", map[string]int{"minStock": 1}, http.StatusNotFound, nil)
}

func TestRestockAddsStockAndIsAllOrNothing(t *testing.T) {
	tc := newTestClient(t)
	item := func(id string, q int) map[string]any { return map[string]any{"productId": id, "quantity": q} }
	body := func(items ...map[string]any) map[string]any { return map[string]any{"items": items} }

	tc.json(worker, http.MethodPost, "/api/restocks", body(item("PRD-2", 18)), http.StatusForbidden, nil)
	tc.json(manager, http.MethodPost, "/api/restocks", body(), http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPost, "/api/restocks", body(item("PRD-2", 0)), http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPost, "/api/restocks", body(item("nope", 1)), http.StatusBadRequest, nil)
	// One unknown product: nothing is added.
	tc.json(manager, http.MethodPost, "/api/restocks", body(item("PRD-2", 5), item("PRD-999", 1)), http.StatusNotFound, nil)
	stock := func(id int) (n int) {
		_ = Db.QueryRow(`SELECT stock FROM products WHERE product_id = $1`, id).Scan(&n)
		return
	}
	if stock(2) != 2 {
		t.Fatalf("PRD-2 stock %d after a failed restock", stock(2))
	}

	var r RestockJSON
	tc.json(manager, http.MethodPost, "/api/restocks", body(item("PRD-2", 10), item("PRD-8", 16), item("PRD-2", 8)), http.StatusCreated, &r)
	if r.TotalQuantity != 34 || r.ID == "" {
		t.Fatalf("%+v", r)
	}
	if stock(2) != 20 || stock(8) != 20 {
		t.Fatalf("stock %d / %d", stock(2), stock(8))
	}
	var list []ProductJSON
	tc.json(worker, http.MethodGet, "/api/products/low-stock", nil, http.StatusOK, &list)
	for _, p := range list {
		if p.ID == "PRD-2" || p.ID == "PRD-8" {
			t.Fatalf("%s still low after the delivery", p.ID)
		}
	}
}

func TestLowStockNotificationUsesTheProductMinimum(t *testing.T) {
	tc := newTestClient(t)
	tc.json(manager, http.MethodPut, "/api/products/PRD-1/min-stock", map[string]int{"minStock": 59}, http.StatusOK, nil)
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 2}, http.StatusOK, nil)
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, nil)
	var n int
	_ = Db.QueryRow(`SELECT count(*) FROM notifications WHERE kind = 'low_stock' AND user_id = $1`, userID(t, manager)).Scan(&n)
	if n != 1 {
		t.Fatalf("%d low-stock notifications", n)
	}
}
