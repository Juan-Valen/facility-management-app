package main

import (
	"context"
	"net/http"
	"time"

	"github.com/labstack/echo/v5"
)

// Part 11: manager dashboard — one call with everything the overview needs. "Today" and "this week" (the last
// 7 days, today included) use the database's local date, like the checklists.

type DayValue struct {
	Date  string `json:"date"`
	Value int    `json:"value"`
}

type NamedQuantity struct {
	Name     string `json:"name"`
	Quantity int    `json:"quantity"`
}

type AreaProgress struct {
	AreaID string `json:"areaId"`
	Name   string `json:"name"`
	Done   int    `json:"done"`
	Total  int    `json:"total"`
}

type DashboardJSON struct {
	GeneratedAt string `json:"generatedAt"`
	Tasks       struct {
		DoneToday  int        `json:"doneToday"`
		TotalToday int        `json:"totalToday"`
		DoneWeek   int        `json:"doneWeek"`
		Days       []DayValue `json:"days"`
		// Areas: today's done/total per area, least finished first. People: tasks each person ticked this week.
		Areas  []AreaProgress  `json:"areas"`
		People []NamedQuantity `json:"people"`
	} `json:"tasks"`
	Supplies struct {
		UsedWeek      int             `json:"usedWeek"`
		DeliveredWeek int             `json:"deliveredWeek"`
		Days          []DayValue      `json:"days"`
		Top           []NamedQuantity `json:"top"`
	} `json:"supplies"`
	Keys struct {
		Total   int `json:"total"`
		Out     int `json:"out"`
		Overdue int `json:"overdue"`
	} `json:"keys"`
	Stock struct {
		Low   int           `json:"low"`
		Out   int           `json:"out"`
		Items []ProductJSON `json:"items"` // the 5 emptiest, with suggested quantities
	} `json:"stock"`
	PendingOrders int `json:"pendingOrders"`
}

// GET /api/dashboard (managers)
func dashboardHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	d, err := buildDashboard(ctx)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, d)
}

// weekDays: the last 7 local dates as w.day.
const weekDays = `(SELECT g::date AS day FROM generate_series(CURRENT_DATE - 6, CURRENT_DATE, interval '1 day') g) w`

func buildDashboard(ctx context.Context) (DashboardJSON, error) {
	var d DashboardJSON
	d.GeneratedAt = isoTime(time.Now())

	// Tasks: active checklist tasks, ticked per day.
	if err := Db.QueryRowContext(ctx, `SELECT
		(SELECT count(*) FROM area_tasks WHERE active),
		(SELECT count(*) FROM task_runs r JOIN area_tasks t ON t.task_id = r.task_id AND t.active WHERE r.run_date = CURRENT_DATE)`).
		Scan(&d.Tasks.TotalToday, &d.Tasks.DoneToday); err != nil {
		return d, err
	}
	days, err := dayValues(ctx, `SELECT w.day, count(r.run_id) FROM `+weekDays+`
		LEFT JOIN task_runs r ON r.run_date = w.day AND EXISTS (SELECT 1 FROM area_tasks t WHERE t.task_id = r.task_id AND t.active)
		GROUP BY w.day ORDER BY w.day`)
	if err != nil {
		return d, err
	}
	d.Tasks.Days = days
	for _, x := range days {
		d.Tasks.DoneWeek += x.Value
	}
	if err := taskBreakdown(ctx, &d); err != nil {
		return d, err
	}

	// Supplies: items taken out (orders not rejected) per day, top products, deliveries.
	usedPerDay, err := dayValues(ctx, `SELECT w.day, COALESCE(sum(oi.quantity), 0) FROM `+weekDays+`
		LEFT JOIN orders o ON (o.created_at AT TIME ZONE current_setting('TimeZone'))::date = w.day AND o.status <> 'REJECTED'
		LEFT JOIN order_items oi ON oi.order_id = o.order_id
		GROUP BY w.day ORDER BY w.day`)
	if err != nil {
		return d, err
	}
	d.Supplies.Days = usedPerDay
	for _, x := range usedPerDay {
		d.Supplies.UsedWeek += x.Value
	}
	rows, err := Db.QueryContext(ctx, `SELECT p.name, sum(oi.quantity)::int AS q FROM order_items oi
		JOIN orders o ON o.order_id = oi.order_id AND o.status <> 'REJECTED'
		JOIN products p ON p.product_id = oi.product_id
		WHERE (o.created_at AT TIME ZONE current_setting('TimeZone'))::date >= CURRENT_DATE - 6
		GROUP BY p.product_id, p.name ORDER BY q DESC, p.name LIMIT 5`)
	if err != nil {
		return d, err
	}
	d.Supplies.Top = []NamedQuantity{}
	for rows.Next() {
		var n NamedQuantity
		if err := rows.Scan(&n.Name, &n.Quantity); err != nil {
			rows.Close()
			return d, err
		}
		d.Supplies.Top = append(d.Supplies.Top, n)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return d, err
	}
	if err := Db.QueryRowContext(ctx, `SELECT COALESCE(sum(ri.quantity), 0) FROM restock_items ri
		JOIN restocks r ON r.restock_id = ri.restock_id
		WHERE (r.created_at AT TIME ZONE current_setting('TimeZone'))::date >= CURRENT_DATE - 6`).Scan(&d.Supplies.DeliveredWeek); err != nil {
		return d, err
	}

	// Keys and stock.
	if err := Db.QueryRowContext(ctx, `SELECT
		(SELECT count(*) FROM sets),
		(SELECT count(*) FROM key_checkouts kc WHERE kc.returned_at IS NULL),
		(SELECT count(*) FROM key_checkouts kc WHERE `+overdueSQL("kc", "localtimestamp")+`),
		(SELECT count(*) FROM products WHERE COALESCE(stock, 0) > 0 AND COALESCE(stock, 0) < min_stock),
		(SELECT count(*) FROM products WHERE COALESCE(stock, 0) <= 0),
		(SELECT count(*) FROM orders WHERE status = 'PENDING')`).
		Scan(&d.Keys.Total, &d.Keys.Out, &d.Keys.Overdue, &d.Stock.Low, &d.Stock.Out, &d.PendingOrders); err != nil {
		return d, err
	}
	low, err := lowStockProducts(ctx)
	if err != nil {
		return d, err
	}
	if len(low) > 5 {
		low = low[:5]
	}
	d.Stock.Items = low
	return d, nil
}

func dayValues(ctx context.Context, query string) ([]DayValue, error) {
	rows, err := Db.QueryContext(ctx, query)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []DayValue{}
	for rows.Next() {
		var day time.Time
		var v DayValue
		if err := rows.Scan(&day, &v.Value); err != nil {
			return nil, err
		}
		v.Date = day.Format("2006-01-02")
		list = append(list, v)
	}
	return list, rows.Err()
}

// taskBreakdown fills d.Tasks.Areas and d.Tasks.People.
func taskBreakdown(ctx context.Context, d *DashboardJSON) error {
	rows, err := Db.QueryContext(ctx, `SELECT a.area_id::text, a.name, count(r.run_id)::int, count(t.task_id)::int
		FROM areas a JOIN area_tasks t ON t.area_id = a.area_id AND t.active
		LEFT JOIN task_runs r ON r.task_id = t.task_id AND r.run_date = CURRENT_DATE
		GROUP BY a.area_id, a.name ORDER BY count(r.run_id)::float / count(t.task_id), a.name`)
	if err != nil {
		return err
	}
	d.Tasks.Areas = []AreaProgress{}
	for rows.Next() {
		var a AreaProgress
		if err := rows.Scan(&a.AreaID, &a.Name, &a.Done, &a.Total); err != nil {
			rows.Close()
			return err
		}
		d.Tasks.Areas = append(d.Tasks.Areas, a)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return err
	}
	rows, err = Db.QueryContext(ctx, `SELECT u.name, count(*)::int AS n FROM task_runs r
		JOIN area_tasks t ON t.task_id = r.task_id AND t.active
		JOIN users u ON u.user_id = r.done_by
		WHERE r.run_date >= CURRENT_DATE - 6
		GROUP BY u.user_id, u.name ORDER BY n DESC, u.name`)
	if err != nil {
		return err
	}
	defer rows.Close()
	d.Tasks.People = []NamedQuantity{}
	for rows.Next() {
		var n NamedQuantity
		if err := rows.Scan(&n.Name, &n.Quantity); err != nil {
			return err
		}
		d.Tasks.People = append(d.Tasks.People, n)
	}
	return rows.Err()
}
