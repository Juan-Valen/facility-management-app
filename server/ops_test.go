package main

import (
	"fmt"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"
)

func TestShifts(t *testing.T) {
	tc := newTestClient(t)
	today := time.Now()
	from, to := today.AddDate(0, 0, -3).Format("2006-01-02"), today.AddDate(0, 0, 10).Format("2006-01-02")
	var shifts []ShiftJSON
	tc.json(worker, http.MethodGet, "/api/shifts?from="+from+"&to="+to, nil, http.StatusOK, &shifts)
	if len(shifts) == 0 || !strings.Contains(shifts[0].Time, " – ") || shifts[0].Employee == "" || shifts[0].Location == "" {
		t.Fatalf("seeded shifts: %+v", shifts)
	}
	tc.json(worker, http.MethodGet, "/api/shifts?from=2026-01-01&to=2026-12-31", nil, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodGet, "/api/shifts?from=x&to=y", nil, http.StatusBadRequest, nil)

	var created ShiftJSON
	body := map[string]string{"date": "2027-01-04", "title": "Window cleaning", "employeeId": userID(t, worker), "type": "Normal",
		"startTime": "08:00", "endTime": "12:00", "areaId": "3", "notes": "Ladder in storage"}
	tc.json(manager, http.MethodPost, "/api/shifts", body, http.StatusCreated, &created)
	if created.Time != "08:00 – 12:00" || created.Employee != "Bob Johnson" || created.Location != "Helsinki Market Hall - Surfaces" {
		t.Fatalf("%+v", created)
	}
	tc.json(worker, http.MethodGet, "/api/shifts/"+created.ID, nil, http.StatusOK, &created)
	body["endTime"] = "07:00"
	tc.json(manager, http.MethodPost, "/api/shifts", body, http.StatusBadRequest, nil)
	body["endTime"], body["employeeId"] = "12:00", "9999"
	tc.json(manager, http.MethodPost, "/api/shifts", body, http.StatusBadRequest, nil)
	tc.json(manager, http.MethodDelete, "/api/shifts/"+created.ID, nil, http.StatusNoContent, nil)
	tc.json(manager, http.MethodGet, "/api/shifts/"+created.ID, nil, http.StatusNotFound, nil)
}

func TestCartAndCheckout(t *testing.T) {
	tc := newTestClient(t)
	var cart CartJSON
	tc.json(worker, http.MethodGet, "/api/cart", nil, http.StatusOK, &cart)
	if len(cart.Items) != 0 {
		t.Fatal("cart should start empty")
	}
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 2}, http.StatusOK, &cart)
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 1}, http.StatusOK, &cart)
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-5", "quantity": 5}, http.StatusOK, &cart)
	if len(cart.Items) != 2 || cart.Items[0].Quantity != 3 || cart.Items[0].Product.ID != "PRD-1" {
		t.Fatalf("%+v", cart)
	}
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 100}, http.StatusConflict, nil)
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-999", "quantity": 1}, http.StatusNotFound, nil)
	tc.json(worker, http.MethodPut, "/api/cart/items/PRD-5", map[string]any{"quantity": 0}, http.StatusOK, &cart)
	if len(cart.Items) != 1 {
		t.Fatalf("PUT 0 removes: %+v", cart)
	}
	// Carts are per user.
	var other CartJSON
	tc.json(worker2, http.MethodGet, "/api/cart", nil, http.StatusOK, &other)
	if len(other.Items) != 0 {
		t.Fatal("carts leak between users")
	}

	var order OrderJSON
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, &order)
	if order.TotalQuantity != 3 || !strings.HasPrefix(order.ID, "ORD-") || order.Status == "" {
		t.Fatalf("%+v", order)
	}
	var p ProductJSON
	tc.json(worker, http.MethodGet, "/api/products/PRD-1", nil, http.StatusOK, &p)
	if p.Stock != 57 { // seed 60, ordered 3
		t.Fatalf("stock after order: %d", p.Stock)
	}
	tc.json(worker, http.MethodGet, "/api/cart", nil, http.StatusOK, &cart)
	if len(cart.Items) != 0 {
		t.Fatal("checkout must empty the cart")
	}
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusBadRequest, nil)
	var orders []OrderJSON
	tc.json(worker, http.MethodGet, "/api/orders", nil, http.StatusOK, &orders)
	if len(orders) != 1 || orders[0].ID != order.ID {
		t.Fatalf("%+v", orders)
	}
	tc.json(worker, http.MethodDelete, "/api/cart", nil, http.StatusOK, nil)
}

func TestConcurrentCheckoutsNeverOversell(t *testing.T) {
	tc := newTestClient(t)
	// PRD-8 has 4 in stock; three people each want 2.
	users := []string{manager, worker, worker2}
	for _, u := range users {
		tc.json(u, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-8", "quantity": 2}, http.StatusOK, nil)
	}
	var wg sync.WaitGroup
	codes := make([]int, len(users))
	for i, u := range users {
		wg.Add(1)
		go func(i int, u string) {
			defer wg.Done()
			codes[i] = tc.do(u, http.MethodPost, "/api/cart/checkout", nil).Code
		}(i, u)
	}
	wg.Wait()
	ok := 0
	for _, c := range codes {
		if c == http.StatusCreated {
			ok++
		} else if c != http.StatusConflict {
			t.Fatalf("unexpected status %d", c)
		}
	}
	var stock int
	if err := Db.QueryRow(`SELECT stock FROM products WHERE product_id = 8`).Scan(&stock); err != nil {
		t.Fatal(err)
	}
	if ok != 2 || stock != 0 {
		t.Fatalf("ok=%d stock=%d codes=%v", ok, stock, codes)
	}
}

func TestAuditsAndKeyCheckouts(t *testing.T) {
	tc := newTestClient(t)
	var audit map[string]string
	tc.json(worker, http.MethodPost, "/api/areas/1/audits", map[string]any{"note": "All done"}, http.StatusCreated, &audit)
	if !strings.HasPrefix(audit["id"], "AUD-") || audit["areaId"] != "1" {
		t.Fatalf("%+v", audit)
	}
	tc.json(worker, http.MethodPost, "/api/areas/999/audits", map[string]any{}, http.StatusNotFound, nil)
	var areas []AreaJSON
	tc.json(worker, http.MethodGet, "/api/areas", nil, http.StatusOK, &areas)
	if areas[0].LastCleaned != "Cleaned just now" {
		t.Fatalf("lastCleaned %q", areas[0].LastCleaned)
	}

	var k KeyItemJSON
	tc.json(worker, http.MethodPost, "/api/keys/1/checkout", map[string]string{"employeeId": "x"}, http.StatusOK, &k)
	if k.CheckedOutBy == nil || *k.CheckedOutBy != "Bob Johnson" {
		t.Fatalf("%+v", k)
	}
	tc.json(worker2, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusConflict, nil)
	var verify map[string]any
	tc.json(worker, http.MethodPost, "/api/keyrings/1/verify", map[string]string{"nfcTag": "04A23B1C5D6E80"}, http.StatusOK, &verify)
	if verify["verified"] != false {
		t.Fatal("a ring that is out is not verified")
	}
	var stats struct{ KeysOut int }
	tc.json(worker, http.MethodGet, "/api/areas/stats", nil, http.StatusOK, &stats)
	if stats.KeysOut != 1 {
		t.Fatalf("keysOut %d", stats.KeysOut)
	}
	tc.json(worker2, http.MethodPost, "/api/keys/1/return", nil, http.StatusOK, &k)
	if k.CheckedOutBy != nil {
		t.Fatal("still out after return")
	}
	tc.json(worker2, http.MethodPost, "/api/keys/1/return", nil, http.StatusOK, nil) // retry is fine
	tc.json(worker, http.MethodPost, "/api/keyrings/1/verify", map[string]string{"nfcTag": "04a2:3b1c5d6e80"}, http.StatusOK, &verify)
	if verify["verified"] != true {
		t.Fatalf("%+v", verify)
	}
	tc.json(worker, http.MethodPost, "/api/keyrings/1/verify", map[string]string{"nfcTag": "04FFFFFFFFFFFF"}, http.StatusOK, &verify)
	if verify["verified"] != false {
		t.Fatal("wrong tag must not verify")
	}
	var history int
	_ = Db.QueryRow(`SELECT count(*) FROM key_checkouts WHERE set_id = 1 AND returned_at IS NOT NULL`).Scan(&history)
	if history != 1 {
		t.Fatal(fmt.Sprint("history rows: ", history))
	}
}
