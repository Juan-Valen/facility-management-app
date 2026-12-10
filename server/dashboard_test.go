package main

import (
	"net/http"
	"testing"
	"time"
)

func TestDashboard(t *testing.T) {
	tc := newTestClient(t)
	tc.json(worker, http.MethodGet, "/api/dashboard", nil, http.StatusForbidden, nil)

	var d DashboardJSON
	tc.json(manager, http.MethodGet, "/api/dashboard", nil, http.StatusOK, &d)
	var tasks, sets int
	_ = Db.QueryRow(`SELECT count(*) FROM area_tasks WHERE active`).Scan(&tasks)
	_ = Db.QueryRow(`SELECT count(*) FROM sets`).Scan(&sets)
	today := time.Now().Format("2006-01-02")
	if d.Tasks.TotalToday != tasks || d.Tasks.DoneToday != 0 || len(d.Tasks.Days) != 7 || d.Tasks.Days[6].Date != today {
		t.Fatalf("empty tasks: %+v", d.Tasks)
	}
	if d.Supplies.UsedWeek != 0 || len(d.Supplies.Days) != 7 || len(d.Supplies.Top) != 0 || d.Keys.Total != sets || d.Keys.Out != 0 {
		t.Fatalf("empty: %+v %+v", d.Supplies, d.Keys)
	}

	// Work: a tick today and one three days ago.
	var list ChecklistJSON
	tc.json(worker, http.MethodGet, "/api/areas/1/tasks", nil, http.StatusOK, &list)
	tc.json(worker, http.MethodPost, "/api/tasks/"+list.Tasks[0].ID+"/done", map[string]any{}, http.StatusOK, nil)
	tc.exec(`INSERT INTO task_runs (task_id, run_date, done_by) SELECT task_id, CURRENT_DATE - 3, $1 FROM area_tasks ORDER BY task_id LIMIT 1`, userID(t, worker))

	// Supplies: Bob's order (pending) counts, Alice's rejected one doesn't; a delivery of 4.
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 3}, http.StatusOK, nil)
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, nil)
	tc.json(worker2, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-5", "quantity": 2}, http.StatusOK, nil)
	var rejected OrderJSON
	tc.json(worker2, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, &rejected)
	tc.json(manager, http.MethodPost, "/api/orders/"+rejected.ID+"/reject", nil, http.StatusOK, nil)
	tc.json(manager, http.MethodPost, "/api/restocks", map[string]any{"items": []map[string]any{{"productId": "PRD-2", "quantity": 4}}}, http.StatusCreated, nil)

	// Keys: one out and overdue, one out on time.
	tc.json(worker, http.MethodPost, "/api/keys/1/checkout", map[string]string{}, http.StatusOK, nil)
	tc.exec(`UPDATE key_checkouts SET checked_out_at = now() - interval '13 hours' WHERE set_id = 1`)
	tc.json(worker2, http.MethodPost, "/api/keys/2/checkout", map[string]string{}, http.StatusOK, nil)

	tc.json(manager, http.MethodGet, "/api/dashboard", nil, http.StatusOK, &d)
	if d.Tasks.DoneToday != 1 || d.Tasks.DoneWeek != 2 || d.Tasks.Days[6].Value != 1 || d.Tasks.Days[3].Value != 1 {
		t.Fatalf("tasks: %+v", d.Tasks)
	}
	var doneAreas, people int
	for _, a := range d.Tasks.Areas {
		doneAreas += a.Done
	}
	for _, p := range d.Tasks.People {
		people += p.Quantity
	}
	if doneAreas != d.Tasks.DoneToday || people != d.Tasks.DoneWeek || d.Tasks.Areas[len(d.Tasks.Areas)-1].Done == 0 {
		t.Fatalf("breakdown: %+v %+v", d.Tasks.Areas, d.Tasks.People)
	}
	if d.Supplies.UsedWeek != 3 || d.Supplies.Days[6].Value != 3 || d.Supplies.DeliveredWeek != 4 {
		t.Fatalf("supplies: %+v", d.Supplies)
	}
	if len(d.Supplies.Top) != 1 || d.Supplies.Top[0].Name != "SoftDry Paper Towels" || d.Supplies.Top[0].Quantity != 3 {
		t.Fatalf("top: %+v", d.Supplies.Top)
	}
	if d.Keys.Out != 2 || d.Keys.Overdue != 1 {
		t.Fatalf("keys: %+v", d.Keys)
	}
	var low, out int
	_ = Db.QueryRow(`SELECT count(*) FILTER (WHERE stock > 0 AND stock < min_stock), count(*) FILTER (WHERE stock <= 0) FROM products`).Scan(&low, &out)
	if d.Stock.Low != low || d.Stock.Out != out || len(d.Stock.Items) == 0 || len(d.Stock.Items) > 5 || d.Stock.Items[0].SuggestedQuantity == nil {
		t.Fatalf("stock: %+v (low %d out %d)", d.Stock, low, out)
	}
	if d.PendingOrders != 1 {
		t.Fatalf("pending: %d", d.PendingOrders)
	}
}
