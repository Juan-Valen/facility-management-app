package main

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"net/http"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/labstack/echo/v5"
)

// Shifts, cart & orders, audits, key checkouts (API #2, #3, #7–#13, #16, #17, #19, #20).

// ---- Shifts ----

type ShiftJSON struct {
	ID         string `json:"id"`
	Date       string `json:"date"`
	Title      string `json:"title"`
	Employee   string `json:"employee"`
	EmployeeID string `json:"employeeId"`
	Type       string `json:"type"`
	Time       string `json:"time"`
	Location   string `json:"location"`
	AreaID     string `json:"areaId,omitempty"`
	Notes      string `json:"notes"`
	StartTime  string `json:"startTime"`
	EndTime    string `json:"endTime"`
	// Actual hours: when the worker clocked in / out (null until they do).
	ClockedInAt  *string `json:"clockedInAt"`
	ClockedOutAt *string `json:"clockedOutAt"`
}

const shiftSelect = `SELECT s.shift_id, to_char(s.shift_date, 'YYYY-MM-DD'), s.title, u.name, s.user_id, s.type,
	to_char(s.start_time, 'HH24:MI'), to_char(s.end_time, 'HH24:MI'), COALESCE(a.name, s.location, ''), COALESCE(s.area_id, 0), s.notes,
	s.clocked_in_at, s.clocked_out_at
	FROM shifts s JOIN users u ON u.user_id = s.user_id LEFT JOIN areas a ON a.area_id = s.area_id `

func scanShift(row rowScanner) (ShiftJSON, error) {
	var (
		sh            ShiftJSON
		id, uid, area int
		in, out       sql.NullTime
	)
	if err := row.Scan(&id, &sh.Date, &sh.Title, &sh.Employee, &uid, &sh.Type, &sh.StartTime, &sh.EndTime, &sh.Location, &area, &sh.Notes, &in, &out); err != nil {
		return sh, err
	}
	if in.Valid {
		t := isoTime(in.Time)
		sh.ClockedInAt = &t
	}
	if out.Valid {
		t := isoTime(out.Time)
		sh.ClockedOutAt = &t
	}
	sh.ID, sh.EmployeeID = fmt.Sprint(id), fmt.Sprint(uid)
	if area > 0 {
		sh.AreaID = fmt.Sprint(area)
	}
	sh.Time = sh.StartTime + " – " + sh.EndTime
	return sh, nil
}

func parseDate(s string) (time.Time, bool) {
	t, err := time.Parse("2006-01-02", s)
	return t, err == nil && t.Year() >= 1900 && t.Year() <= 9999 // Postgres has no year 0
}

// GET /api/shifts?from=&to= (at most 62 days)
func getShiftsHandler(c *echo.Context) error {
	from, ok1 := parseDate(c.QueryParam("from"))
	to, ok2 := parseDate(c.QueryParam("to"))
	if !ok1 || !ok2 || to.Before(from) || to.Sub(from) > 62*24*time.Hour {
		return httpErr(http.StatusBadRequest, "from and to must be dates (YYYY-MM-DD), at most 62 days apart")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	rows, err := Db.QueryContext(ctx, shiftSelect+`WHERE s.shift_date BETWEEN $1 AND $2 ORDER BY s.shift_date, s.start_time, s.shift_id`,
		from.Format("2006-01-02"), to.Format("2006-01-02"))
	if err != nil {
		return internalError(c, err)
	}
	defer rows.Close()
	list := []ShiftJSON{}
	for rows.Next() {
		sh, err := scanShift(rows)
		if err != nil {
			return internalError(c, err)
		}
		list = append(list, sh)
	}
	if err := rows.Err(); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// GET /api/shifts/:id
func getShiftHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	sh, err := scanShift(Db.QueryRowContext(ctx, shiftSelect+`WHERE s.shift_id = $1`, id))
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown shift")
	}
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, sh)
}

type shiftRequest struct {
	Date       string `json:"date"`
	Title      string `json:"title"`
	EmployeeID string `json:"employeeId"`
	Type       string `json:"type"`
	StartTime  string `json:"startTime"`
	EndTime    string `json:"endTime"`
	AreaID     string `json:"areaId"`
	Location   string `json:"location"`
	Notes      string `json:"notes"`
	// RepeatWeeks (create only): also plan the same shift on the next 0–12 weeks.
	RepeatWeeks int `json:"repeatWeeks"`
}

// validate checks the request and returns the cleaned title, employee and area.
func (req *shiftRequest) validate() (title string, emp int, area sql.NullInt64, err error) {
	if _, ok := parseDate(req.Date); !ok {
		return "", 0, area, httpErr(http.StatusBadRequest, "date must be YYYY-MM-DD")
	}
	title = strings.TrimSpace(req.Title)
	if title == "" || utf8.RuneCountInString(title) > 100 {
		return "", 0, area, httpErr(http.StatusBadRequest, "title must be 1–100 characters")
	}
	if req.Type == "" {
		req.Type = "Normal"
	}
	if req.Type != "Normal" && req.Type != "Training" && req.Type != "Hazardous" {
		return "", 0, area, httpErr(http.StatusBadRequest, "type must be Normal, Training or Hazardous")
	}
	start, err1 := time.Parse("15:04", req.StartTime)
	end, err2 := time.Parse("15:04", req.EndTime)
	if err1 != nil || err2 != nil || !end.After(start) {
		return "", 0, area, httpErr(http.StatusBadRequest, "startTime and endTime must be HH:MM, end after start")
	}
	emp, ok := parseID(req.EmployeeID, "")
	if !ok {
		return "", 0, area, httpErr(http.StatusBadRequest, "invalid employeeId")
	}
	if req.AreaID != "" {
		a, ok := parseID(req.AreaID, "")
		if !ok {
			return "", 0, area, httpErr(http.StatusBadRequest, "invalid areaId")
		}
		area = sql.NullInt64{Int64: int64(a), Valid: true}
	}
	if utf8.RuneCountInString(req.Notes) > 1000 || utf8.RuneCountInString(req.Location) > 250 {
		return "", 0, area, httpErr(http.StatusBadRequest, "notes or location too long")
	}
	if req.RepeatWeeks < 0 || req.RepeatWeeks > 12 {
		return "", 0, area, httpErr(http.StatusBadRequest, "repeatWeeks must be 0–12")
	}
	return title, emp, area, nil
}

// checkShiftFree: 409 if the employee already has a shift overlapping [start, end) on date (self = the shift being edited).
func checkShiftFree(ctx context.Context, q interface {
	QueryRowContext(context.Context, string, ...any) *sql.Row
}, emp int, date, start, end string, self int) error {
	var clash string
	err := q.QueryRowContext(ctx, `SELECT o.title || ' ' || to_char(o.start_time, 'HH24:MI') || '–' || to_char(o.end_time, 'HH24:MI')
		FROM shifts o WHERE o.user_id = $1 AND o.shift_date = $2::date AND o.start_time < $4::time AND o.end_time > $3::time
		  AND o.shift_id <> $5 LIMIT 1`, emp, date, start, end, self).Scan(&clash)
	if errors.Is(err, sql.ErrNoRows) {
		return nil
	}
	if err != nil {
		return err
	}
	return httpErr(http.StatusConflict, "already has a shift then on "+date+": "+clash)
}

// lockShiftsOf serializes shift writes for one employee until tx ends, so two requests can't both pass checkShiftFree.
func lockShiftsOf(ctx context.Context, tx *sql.Tx, emp int) error {
	_, err := tx.ExecContext(ctx, `SELECT pg_advisory_xact_lock(-1, $1)`, emp) // -1: chat locks use positive user-id pairs
	return err
}

const shiftPeopleOK = `EXISTS (SELECT 1 FROM users WHERE user_id = $3 AND role NOT IN ('Pending', 'Inactive')) AND ($7::int IS NULL OR EXISTS (SELECT 1 FROM areas WHERE area_id = $7::int))`

// POST /api/shifts (managers plan shifts; repeatWeeks plans the same shift weekly). Returns the first shift.
func createShiftHandler(c *echo.Context) error {
	var req shiftRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	title, emp, area, err := req.validate()
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	tx, err := Db.BeginTx(ctx, nil)
	if err != nil {
		return internalError(c, err)
	}
	defer tx.Rollback()
	if err := lockShiftsOf(ctx, tx, emp); err != nil {
		return internalError(c, err)
	}
	first, _ := parseDate(req.Date)
	var firstID int
	for w := 0; w <= req.RepeatWeeks; w++ {
		date := first.AddDate(0, 0, 7*w).Format("2006-01-02")
		if err := checkShiftFree(ctx, tx, emp, date, req.StartTime, req.EndTime, 0); err != nil {
			if errors.As(err, new(*echo.HTTPError)) {
				return err
			}
			return internalError(c, err)
		}
		var id int
		err := tx.QueryRowContext(ctx, `INSERT INTO shifts (shift_date, title, user_id, type, start_time, end_time, area_id, location, notes, created_by)
			SELECT $1::date, $2, $3, $4, $5::time, $6::time, $7, NULLIF($8, ''), $9, $10
			WHERE `+shiftPeopleOK+`
			RETURNING shift_id`, date, title, emp, req.Type, req.StartTime, req.EndTime, area, strings.TrimSpace(req.Location), strings.TrimSpace(req.Notes), currentUser(c).ID).Scan(&id)
		if errors.Is(err, sql.ErrNoRows) {
			return httpErr(http.StatusBadRequest, "unknown employee or area")
		}
		if err != nil {
			return internalError(c, err)
		}
		if w == 0 {
			firstID = id
		}
	}
	if err := tx.Commit(); err != nil {
		return internalError(c, err)
	}
	sh, err := scanShift(Db.QueryRowContext(ctx, shiftSelect+`WHERE s.shift_id = $1`, firstID))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, sh)
}

// PUT /api/shifts/:id (managers): change a planned shift. Reminders are sent again for the new time.
func updateShiftHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	var req shiftRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	req.RepeatWeeks = 0
	title, emp, area, err := req.validate()
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	tx, err := Db.BeginTx(ctx, nil)
	if err != nil {
		return internalError(c, err)
	}
	defer tx.Rollback()
	if err := lockShiftsOf(ctx, tx, emp); err != nil {
		return internalError(c, err)
	}
	if err := checkShiftFree(ctx, tx, emp, req.Date, req.StartTime, req.EndTime, id); err != nil {
		if errors.As(err, new(*echo.HTTPError)) {
			return err
		}
		return internalError(c, err)
	}
	// Re-send the reminder / missed-tasks check only when what they depend on changed (not for a notes edit).
	res, err := tx.ExecContext(ctx, `UPDATE shifts SET shift_date = $1::date, title = $2, user_id = $3, type = $4, start_time = $5::time,
		end_time = $6::time, area_id = $7, location = NULLIF($8, ''), notes = $9,
		reminded_at = CASE WHEN (shift_date, start_time, user_id) = ($1::date, $5::time, $3) THEN reminded_at END,
		missed_checked_at = CASE WHEN (shift_date, end_time, user_id) = ($1::date, $6::time, $3) AND area_id IS NOT DISTINCT FROM $7 THEN missed_checked_at END
		WHERE shift_id = $10 AND `+shiftPeopleOK, req.Date, title, emp, req.Type, req.StartTime, req.EndTime, area,
		strings.TrimSpace(req.Location), strings.TrimSpace(req.Notes), id)
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusBadRequest, "unknown shift, employee or area")
	}
	if err := tx.Commit(); err != nil {
		return internalError(c, err)
	}
	sh, err := scanShift(Db.QueryRowContext(ctx, shiftSelect+`WHERE s.shift_id = $1`, id))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, sh)
}

// POST /api/shifts/:id/clock-in and /clock-out: only the person on the shift; in once, out once, out after in.
func clockShiftHandler(out bool) echo.HandlerFunc {
	return func(c *echo.Context) error {
		id, err := pathID(c, "id", "")
		if err != nil {
			return err
		}
		ctx, cancel := dbCtx(c)
		defer cancel()
		q := `UPDATE shifts SET clocked_in_at = now() WHERE shift_id = $1 AND user_id = $2 AND clocked_in_at IS NULL`
		if out {
			q = `UPDATE shifts SET clocked_out_at = now() WHERE shift_id = $1 AND user_id = $2 AND clocked_in_at IS NOT NULL AND clocked_out_at IS NULL`
		}
		res, err := Db.ExecContext(ctx, q, id, currentUser(c).ID)
		if err != nil {
			return internalError(c, err)
		}
		if n, _ := res.RowsAffected(); n == 0 {
			return httpErr(http.StatusConflict, "not your shift, or already clocked in/out")
		}
		sh, err := scanShift(Db.QueryRowContext(ctx, shiftSelect+`WHERE s.shift_id = $1`, id))
		if err != nil {
			return internalError(c, err)
		}
		return c.JSON(http.StatusOK, sh)
	}
}

// DELETE /api/shifts/:id
func deleteShiftHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	res, err := Db.ExecContext(ctx, `DELETE FROM shifts WHERE shift_id = $1`, id)
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusNotFound, "unknown shift")
	}
	return c.NoContent(http.StatusNoContent)
}

// ---- Cart & orders ----

type CartItemJSON struct {
	Product  ProductJSON `json:"product"`
	Quantity int         `json:"quantity"`
}

type CartJSON struct {
	Items []CartItemJSON `json:"items"`
}

type OrderJSON struct {
	ID            string `json:"id"`
	Status        string `json:"status"`
	CreatedAt     string `json:"createdAt"`
	TotalQuantity int    `json:"totalQuantity"`
	UserName      string `json:"userName,omitempty"`
}

func loadCart(ctx context.Context, userID int) (CartJSON, error) {
	rows, err := Db.QueryContext(ctx, "SELECT "+productColumns+`, ci.quantity FROM cart_items ci
		JOIN products p ON p.product_id = ci.product_id WHERE ci.user_id = $1 ORDER BY ci.added_at, ci.product_id`, userID)
	if err != nil {
		return CartJSON{}, err
	}
	defer rows.Close()
	cart := CartJSON{Items: []CartItemJSON{}}
	for rows.Next() {
		var (
			item      CartItemJSON
			id        int
			unit, typ string
			price     float64
		)
		p := &item.Product
		if err := rows.Scan(&id, &p.Barcode, &p.Name, &p.Description, &p.Stock, &unit, &typ, &price, &p.MinStock, &item.Quantity); err != nil {
			return cart, err
		}
		p.ID = productID(id)
		p.Details = productDetails(unit, typ, price)
		cart.Items = append(cart.Items, item)
	}
	return cart, rows.Err()
}

func replyCart(c *echo.Context, ctx context.Context, userID int) error {
	cart, err := loadCart(ctx, userID)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, cart)
}

// GET /api/cart
func getCartHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	return replyCart(c, ctx, currentUser(c).ID)
}

type addToCartRequest struct {
	ProductID string `json:"productId"`
	Quantity  int    `json:"quantity"`
}

type setQuantityRequest struct {
	Quantity int `json:"quantity"`
}

// setCartQuantity sets the absolute quantity (0 removes); 404 unknown product, 409 above stock.
func setCartQuantity(c *echo.Context, productID, quantity int, add bool) error {
	if quantity < 0 || quantity > 100_000 {
		return httpErr(http.StatusBadRequest, "quantity must be 0 or more")
	}
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	var stock int
	err := Db.QueryRowContext(ctx, `SELECT COALESCE(stock, 0) FROM products WHERE product_id = $1`, productID).Scan(&stock)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown product")
	}
	if err != nil {
		return internalError(c, err)
	}
	if add {
		var current int
		err := Db.QueryRowContext(ctx, `SELECT COALESCE((SELECT quantity FROM cart_items WHERE user_id = $1 AND product_id = $2), 0)`, u.ID, productID).Scan(&current)
		if err != nil {
			return internalError(c, err)
		}
		quantity += current
	}
	if quantity > stock {
		return httpErr(http.StatusConflict, fmt.Sprintf("only %d in stock", stock))
	}
	if quantity == 0 {
		_, err = Db.ExecContext(ctx, `DELETE FROM cart_items WHERE user_id = $1 AND product_id = $2`, u.ID, productID)
	} else {
		_, err = Db.ExecContext(ctx, `INSERT INTO cart_items (user_id, product_id, quantity) VALUES ($1, $2, $3)
			ON CONFLICT (user_id, product_id) DO UPDATE SET quantity = EXCLUDED.quantity`, u.ID, productID, quantity)
	}
	if err != nil {
		return internalError(c, err)
	}
	return replyCart(c, ctx, u.ID)
}

// POST /api/cart/items
func addToCartHandler(c *echo.Context) error {
	var req addToCartRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	id, ok := parseID(req.ProductID, "PRD-")
	if !ok {
		return httpErr(http.StatusBadRequest, "invalid productId")
	}
	if req.Quantity == 0 {
		req.Quantity = 1
	}
	if req.Quantity < 0 {
		return httpErr(http.StatusBadRequest, "quantity must be positive")
	}
	return setCartQuantity(c, id, req.Quantity, true)
}

// PUT /api/cart/items/:productId
func setCartItemHandler(c *echo.Context) error {
	id, err := pathID(c, "productId", "PRD-")
	if err != nil {
		return err
	}
	var req setQuantityRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	return setCartQuantity(c, id, req.Quantity, false)
}

// DELETE /api/cart/items/:productId
func removeCartItemHandler(c *echo.Context) error {
	id, err := pathID(c, "productId", "PRD-")
	if err != nil {
		return err
	}
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	if _, err := Db.ExecContext(ctx, `DELETE FROM cart_items WHERE user_id = $1 AND product_id = $2`, u.ID, id); err != nil {
		return internalError(c, err)
	}
	return replyCart(c, ctx, u.ID)
}

// DELETE /api/cart
func clearCartHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	if _, err := Db.ExecContext(ctx, `DELETE FROM cart_items WHERE user_id = $1`, u.ID); err != nil {
		return internalError(c, err)
	}
	return replyCart(c, ctx, u.ID)
}

var errOutOfStock = errors.New("not enough stock")

// idempotencyKey: optional "Idempotency-Key" header (the app's client id for a queued offline write).
func idempotencyKey(c *echo.Context) (string, error) {
	k := strings.TrimSpace(c.Request().Header.Get("Idempotency-Key"))
	if len(k) > 64 {
		return "", httpErr(http.StatusBadRequest, "Idempotency-Key must be at most 64 characters")
	}
	return k, nil
}

// POST /api/cart/checkout — one transaction: lock the products, check stock, create the order, lower stock, empty the cart.
func checkoutHandler(c *echo.Context) error {
	u := currentUser(c)
	clientID, err := idempotencyKey(c)
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	if clientID != "" {
		// A retry of an order that went through: answer with that order.
		list, err := queryOrders(ctx, `WHERE o.user_id = $1 AND o.client_id = $2`, u.ID, clientID)
		if err != nil {
			return internalError(c, err)
		}
		if len(list) > 0 {
			return c.JSON(http.StatusOK, list[0])
		}
	}
	order, err := placeOrder(ctx, u, clientID)
	if isUniqueViolation(err) { // the same retry raced us
		if list, qerr := queryOrders(ctx, `WHERE o.user_id = $1 AND o.client_id = $2`, u.ID, clientID); qerr == nil && len(list) > 0 {
			return c.JSON(http.StatusOK, list[0])
		}
	}
	switch {
	case errors.Is(err, sql.ErrNoRows):
		return httpErr(http.StatusBadRequest, "the cart is empty")
	case errors.Is(err, errOutOfStock):
		return httpErr(http.StatusConflict, "not enough stock for every item; check the cart")
	case err != nil:
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, order)
}

// orderStatusFor: orders start as PLACED (part 5 makes Workers' orders wait for approval).
var orderStatusFor = func(u *AuthUser) string { return "PLACED" }

func placeOrder(ctx context.Context, u *AuthUser, clientID string) (OrderJSON, error) {
	tx, err := Db.BeginTx(ctx, nil)
	if err != nil {
		return OrderJSON{}, err
	}
	defer tx.Rollback()
	// Lock in product order so two checkouts can't deadlock or oversell.
	rows, err := tx.QueryContext(ctx, `SELECT ci.product_id, ci.quantity, COALESCE(p.stock, 0), p.min_stock FROM cart_items ci
		JOIN products p ON p.product_id = ci.product_id WHERE ci.user_id = $1 ORDER BY ci.product_id FOR UPDATE OF p, ci`, u.ID)
	if err != nil {
		return OrderJSON{}, err
	}
	type line struct{ product, qty, stock, min int }
	var lines []line
	total := 0
	for rows.Next() {
		var l line
		if err := rows.Scan(&l.product, &l.qty, &l.stock, &l.min); err != nil {
			rows.Close()
			return OrderJSON{}, err
		}
		if l.qty > l.stock {
			rows.Close()
			return OrderJSON{}, errOutOfStock
		}
		lines = append(lines, l)
		total += l.qty
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return OrderJSON{}, err
	}
	if len(lines) == 0 {
		return OrderJSON{}, sql.ErrNoRows
	}
	var id int
	var created time.Time
	status := orderStatusFor(u)
	if err := tx.QueryRowContext(ctx, `INSERT INTO orders (user_id, status, client_id) VALUES ($1, $2, NULLIF($3, '')) RETURNING order_id, created_at`, u.ID, status, clientID).Scan(&id, &created); err != nil {
		return OrderJSON{}, err
	}
	for _, l := range lines {
		if _, err := tx.ExecContext(ctx, `INSERT INTO order_items (order_id, product_id, quantity) VALUES ($1, $2, $3)`, id, l.product, l.qty); err != nil {
			return OrderJSON{}, err
		}
		if _, err := tx.ExecContext(ctx, `UPDATE products SET stock = stock - $1 WHERE product_id = $2`, l.qty, l.product); err != nil {
			return OrderJSON{}, err
		}
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM cart_items WHERE user_id = $1`, u.ID); err != nil {
		return OrderJSON{}, err
	}
	// Products this order took below the low-stock line (notify once, when crossing it).
	var low []string
	for _, l := range lines {
		if l.stock < l.min || l.stock-l.qty >= l.min {
			continue
		}
		var name string
		if err := tx.QueryRowContext(ctx, `SELECT name FROM products WHERE product_id = $1`, l.product).Scan(&name); err != nil {
			return OrderJSON{}, err
		}
		low = append(low, name)
	}
	if err := tx.Commit(); err != nil {
		return OrderJSON{}, err
	}
	order := OrderJSON{ID: fmt.Sprintf("ORD-%d", id), Status: status, CreatedAt: isoTime(created), TotalQuantity: total, UserName: u.Name}
	onOrderPlaced(ctx, u, order, low)
	return order, nil
}

// onOrderPlaced: notifications (part 7) — order to approve, products that just went low.
var onOrderPlaced = func(ctx context.Context, u *AuthUser, o OrderJSON, lowStock []string) {}

const orderSelect = `SELECT o.order_id, o.status, o.created_at, COALESCE((SELECT sum(quantity) FROM order_items oi WHERE oi.order_id = o.order_id), 0), u.name
	FROM orders o JOIN users u ON u.user_id = o.user_id `

func queryOrders(ctx context.Context, where string, args ...any) ([]OrderJSON, error) {
	rows, err := Db.QueryContext(ctx, orderSelect+where, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []OrderJSON{}
	for rows.Next() {
		var (
			o       OrderJSON
			id      int
			created time.Time
		)
		if err := rows.Scan(&id, &o.Status, &created, &o.TotalQuantity, &o.UserName); err != nil {
			return nil, err
		}
		o.ID, o.CreatedAt = fmt.Sprintf("ORD-%d", id), isoTime(created)
		list = append(list, o)
	}
	return list, rows.Err()
}

// GET /api/orders — the user's orders, newest first.
func getOrdersHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	list, err := queryOrders(ctx, `WHERE o.user_id = $1 ORDER BY o.created_at DESC, o.order_id DESC LIMIT 100`, currentUser(c).ID)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// ---- Audits ----

type auditRequest struct {
	Note *string `json:"note"`
}

// POST /api/areas/:id/audits
func logAuditHandler(c *echo.Context) error {
	areaID, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	var req auditRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	var note sql.NullString
	if req.Note != nil && strings.TrimSpace(*req.Note) != "" {
		n := strings.TrimSpace(*req.Note)
		if utf8.RuneCountInString(n) > 500 {
			return httpErr(http.StatusBadRequest, "note must be at most 500 characters")
		}
		note = sql.NullString{String: n, Valid: true}
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	var id int
	var created time.Time
	err = Db.QueryRowContext(ctx, `INSERT INTO audits (area_id, user_id, note) SELECT $1, $2, $3
		WHERE EXISTS (SELECT 1 FROM areas WHERE area_id = $1) RETURNING audit_id, created_at`, areaID, currentUser(c).ID, note).Scan(&id, &created)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown area")
	}
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, map[string]string{"id": fmt.Sprintf("AUD-%d", id), "areaId": fmt.Sprint(areaID), "createdAt": isoTime(created)})
}

// ---- Key rings & checkouts ----

type verifyRequest struct {
	NfcTag *string `json:"nfcTag"`
}

// POST /api/keyrings/:id/verify — verified when the scanned tag is this set's tag and the set isn't checked out.
func verifyKeyRingHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	var req verifyRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	k, err := findKeySet(ctx, id)
	if err != nil {
		return internalError(c, err)
	}
	if k == nil {
		return httpErr(http.StatusNotFound, "unknown key ring")
	}
	tag := ""
	if req.NfcTag != nil {
		tag = normalizeTag(*req.NfcTag)
	}
	verified := k.CheckedOutBy == nil && (k.Tag == "" || strings.EqualFold(k.Tag, tag))
	return c.JSON(http.StatusOK, map[string]any{"keyRingId": k.ID, "verified": verified})
}

// POST /api/keys/:id/checkout — the signed-in user takes the key set (409 if it is out).
func checkoutKeyHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	u := currentUser(c)
	clientID, err := idempotencyKey(c)
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	k, err := findKeySet(ctx, id)
	if err != nil {
		return internalError(c, err)
	}
	if k == nil {
		return httpErr(http.StatusNotFound, "unknown key set")
	}
	if clientID != "" {
		var done bool
		if err := Db.QueryRowContext(ctx, `SELECT EXISTS (SELECT 1 FROM key_checkouts WHERE user_id = $1 AND client_id = $2 AND set_id = $3)`,
			u.ID, clientID, id).Scan(&done); err != nil {
			return internalError(c, err)
		}
		if done { // a retry: the checkout already happened (the key may be back by now)
			return c.JSON(http.StatusOK, k.KeyItemJSON)
		}
	}
	if k.CheckedOutBy != nil {
		return httpErr(http.StatusConflict, "already checked out by "+*k.CheckedOutBy)
	}
	_, err = Db.ExecContext(ctx, `INSERT INTO key_checkouts (set_id, user_id, client_id) VALUES ($1, $2, NULLIF($3, ''))`, id, u.ID, clientID)
	if isUniqueViolation(err) {
		return httpErr(http.StatusConflict, "already checked out")
	}
	if err != nil {
		return internalError(c, err)
	}
	return replyKey(c, ctx, id)
}

// POST /api/keys/:id/return — closes the open checkout. Returning a key that is in already is fine (retries).
func returnKeyHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	if k, err := findKeySet(ctx, id); err != nil {
		return internalError(c, err)
	} else if k == nil {
		return httpErr(http.StatusNotFound, "unknown key set")
	}
	if _, err := Db.ExecContext(ctx, `UPDATE key_checkouts SET returned_at = now(), returned_by = $2
		WHERE set_id = $1 AND returned_at IS NULL`, id, u.ID); err != nil {
		return internalError(c, err)
	}
	return replyKey(c, ctx, id)
}

func replyKey(c *echo.Context, ctx context.Context, id int) error {
	k, err := findKeySet(ctx, id)
	if err != nil || k == nil {
		return internalError(c, errors.Join(err, errors.New("key set vanished")))
	}
	return c.JSON(http.StatusOK, k.KeyItemJSON)
}
