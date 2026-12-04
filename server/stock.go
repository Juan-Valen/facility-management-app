package main

import (
	"context"
	"database/sql"
	"errors"
	"net/http"
	"strconv"

	"github.com/labstack/echo/v5"
)

// Part 9: stock alerts & reorder. A product is low stock when 0 < stock < min_stock (per product, default 10).

// suggestedQuantity: refill to twice the minimum, so the next delivery isn't needed right away.
func suggestedQuantity(stock, min int) int {
	q := 2*min - stock
	if stock < 0 {
		q = 2 * min
	}
	if q < 1 {
		q = 1
	}
	return q
}

// GET /api/products/low-stock — products below their minimum (out of stock included), emptiest first,
// with a suggested reorder quantity.
func lowStockHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	list, err := lowStockProducts(ctx)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

func lowStockProducts(ctx context.Context) ([]ProductJSON, error) {
	list, err := queryProducts(ctx, `WHERE COALESCE(p.stock, 0) < p.min_stock
		ORDER BY COALESCE(p.stock, 0)::float8 / GREATEST(p.min_stock, 1), p.name`)
	if err != nil {
		return nil, err
	}
	for i := range list {
		q := suggestedQuantity(list[i].Stock, list[i].MinStock)
		list[i].SuggestedQuantity = &q
	}
	return list, nil
}

type minStockRequest struct {
	MinStock *int `json:"minStock"`
}

// PUT /api/products/:id/min-stock {minStock} — managers.
func setMinStockHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "PRD-")
	if err != nil {
		return err
	}
	var req minStockRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	if req.MinStock == nil || *req.MinStock < 0 || *req.MinStock > 100000 {
		return httpErr(http.StatusBadRequest, "minStock must be between 0 and 100000")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	res, err := Db.ExecContext(ctx, `UPDATE products SET min_stock = $1 WHERE product_id = $2`, *req.MinStock, id)
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusNotFound, "unknown product")
	}
	list, err := queryProducts(ctx, `WHERE p.product_id = $1`, id)
	if err != nil || len(list) == 0 {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list[0])
}

type restockRequest struct {
	Items []struct {
		ProductID string `json:"productId"`
		Quantity  int    `json:"quantity"`
	} `json:"items"`
}

type RestockJSON struct {
	ID            string `json:"id"`
	CreatedAt     string `json:"createdAt"`
	TotalQuantity int    `json:"totalQuantity"`
}

var errUnknownProduct = errors.New("unknown product")

// POST /api/restocks {items: [{productId, quantity}]} — managers: a delivery arrived, add it to stock.
func restockHandler(c *echo.Context) error {
	var req restockRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	if len(req.Items) == 0 || len(req.Items) > 100 {
		return httpErr(http.StatusBadRequest, "send 1–100 items")
	}
	qty := map[int]int{}
	order := []int{}
	for _, it := range req.Items {
		id, ok := parseID(it.ProductID, "PRD-")
		if !ok {
			return httpErr(http.StatusBadRequest, "bad productId "+it.ProductID)
		}
		if it.Quantity < 1 || it.Quantity > 100000 {
			return httpErr(http.StatusBadRequest, "quantity must be between 1 and 100000")
		}
		if _, seen := qty[id]; !seen {
			order = append(order, id)
		}
		qty[id] += it.Quantity
	}
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	r, err := saveRestock(ctx, u.ID, order, qty)
	if errors.Is(err, errUnknownProduct) {
		return httpErr(http.StatusNotFound, "unknown product")
	}
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, r)
}

func saveRestock(ctx context.Context, userID int, order []int, qty map[int]int) (RestockJSON, error) {
	tx, err := Db.BeginTx(ctx, nil)
	if err != nil {
		return RestockJSON{}, err
	}
	defer tx.Rollback()
	var r RestockJSON
	var id int
	var created sql.NullTime
	if err := tx.QueryRowContext(ctx, `INSERT INTO restocks (user_id) VALUES ($1) RETURNING restock_id, created_at`, userID).Scan(&id, &created); err != nil {
		return r, err
	}
	for _, p := range order {
		res, err := tx.ExecContext(ctx, `UPDATE products SET stock = COALESCE(stock, 0) + $1 WHERE product_id = $2`, qty[p], p)
		if err != nil {
			return r, err
		}
		if n, _ := res.RowsAffected(); n == 0 {
			return r, errUnknownProduct
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO restock_items (restock_id, product_id, quantity) VALUES ($1, $2, $3)`, id, p, qty[p]); err != nil {
			return r, err
		}
		r.TotalQuantity += qty[p]
	}
	if err := tx.Commit(); err != nil {
		return r, err
	}
	r.ID = "RST-" + strconv.Itoa(id)
	r.CreatedAt = isoTime(created.Time)
	return r, nil
}
