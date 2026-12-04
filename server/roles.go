package main

import (
	"database/sql"
	"errors"
	"fmt"
	"net/http"
	"slices"

	"github.com/labstack/echo/v5"
)

// Roles: Manager and Supervisor manage (plan shifts, approve orders, dashboard, register NFC tags, add products,
// change roles); Worker (a cleaner) works their own tasks, scans keys and orders supplies that wait for approval.

// CanManage: the manager rights. Supervisors have them too (⚠ Juan: review).
func (u *AuthUser) CanManage() bool {
	return u != nil && (u.Role == RoleManager || u.Role == RoleSupervisor)
}

func validRole(r string) bool { return r == RoleManager || r == RoleSupervisor || r == RoleWorker }

// requireManager allows the route only for users who CanManage (403 otherwise).
func requireManager() echo.MiddlewareFunc {
	return requireRole(RoleManager, RoleSupervisor)
}

func requireRole(roles ...string) echo.MiddlewareFunc {
	return func(next echo.HandlerFunc) echo.HandlerFunc {
		return func(c *echo.Context) error {
			u := currentUser(c)
			if u == nil || !slices.Contains(roles, u.Role) {
				return httpErr(http.StatusForbidden, "your role can't do this")
			}
			return next(c)
		}
	}
}

// requireKnownRole: every /api route needs a user whose role is one of the three (rows with another
// role in the DB get 403 instead of silently acting as a worker).
func requireKnownRole() echo.MiddlewareFunc {
	return requireRole(RoleManager, RoleSupervisor, RoleWorker)
}

type MeJSON struct {
	ID          string      `json:"id"`
	Name        string      `json:"name"`
	Email       string      `json:"email"`
	Role        string      `json:"role"`
	Permissions Permissions `json:"permissions"`
}

// Permissions are sent to the app so it hides what the role can't do (the server still checks every call).
type Permissions struct {
	PlanShifts         bool `json:"planShifts"`
	ApproveOrders      bool `json:"approveOrders"`
	SeeDashboard       bool `json:"seeDashboard"`
	RegisterTags       bool `json:"registerTags"`
	AddProducts        bool `json:"addProducts"`
	OrdersNeedApproval bool `json:"ordersNeedApproval"`
}

func permissionsFor(u *AuthUser) Permissions {
	m := u.CanManage()
	return Permissions{PlanShifts: m, ApproveOrders: m, SeeDashboard: m, RegisterTags: m, AddProducts: m, OrdersNeedApproval: !m}
}

// GET /api/me
func meHandler(c *echo.Context) error {
	u := currentUser(c)
	return c.JSON(http.StatusOK, MeJSON{ID: fmt.Sprint(u.ID), Name: u.Name, Email: u.Email, Role: u.Role, Permissions: permissionsFor(u)})
}

type UserJSON struct {
	ID    string `json:"id"`
	Name  string `json:"name"`
	Email string `json:"email"`
	Role  string `json:"role"`
}

// GET /api/users (managers: shift planning, roles)
func getUsersHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	rows, err := Db.QueryContext(ctx, `SELECT user_id, name, email, role FROM users ORDER BY name, user_id`)
	if err != nil {
		return internalError(c, err)
	}
	defer rows.Close()
	list := []UserJSON{}
	for rows.Next() {
		var (
			u  UserJSON
			id int
		)
		if err := rows.Scan(&id, &u.Name, &u.Email, &u.Role); err != nil {
			return internalError(c, err)
		}
		u.ID = fmt.Sprint(id)
		list = append(list, u)
	}
	if err := rows.Err(); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// PUT /api/users/:id/role {"role":"Manager"} (managers). Nobody can change their own role.
func setUserRoleHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	var req struct {
		Role string `json:"role"`
	}
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	if !validRole(req.Role) {
		return httpErr(http.StatusBadRequest, "role must be Manager, Supervisor or Worker")
	}
	if id == currentUser(c).ID {
		return httpErr(http.StatusForbidden, "you can't change your own role")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	res, err := Db.ExecContext(ctx, `UPDATE users SET role = $2 WHERE user_id = $1`, id, req.Role)
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusNotFound, "unknown user")
	}
	return c.NoContent(http.StatusNoContent)
}

// ---- Order approval ----

const (
	OrderPending  = "PENDING"
	OrderApproved = "APPROVED"
	OrderRejected = "REJECTED"
)

func init() {
	// Cleaners' orders wait for a manager; managers' orders are approved at once.
	orderStatusFor = func(u *AuthUser) string {
		if u.CanManage() {
			return OrderApproved
		}
		return OrderPending
	}
}

// GET /api/orders/pending (managers): every user's orders waiting for approval, oldest first.
func getPendingOrdersHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	list, err := queryOrders(ctx, `WHERE o.status = $1 ORDER BY o.created_at, o.order_id`, OrderPending)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// POST /api/orders/:id/approve | /reject (managers). Rejecting gives the stock back.
func approveOrderHandler(c *echo.Context) error { return decideOrder(c, true) }
func rejectOrderHandler(c *echo.Context) error  { return decideOrder(c, false) }

func decideOrder(c *echo.Context, approve bool) error {
	id, err := pathID(c, "id", "ORD-")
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
	var status string
	var owner int
	err = tx.QueryRowContext(ctx, `SELECT status, user_id FROM orders WHERE order_id = $1 FOR UPDATE`, id).Scan(&status, &owner)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown order")
	}
	if err != nil {
		return internalError(c, err)
	}
	if status != OrderPending {
		return httpErr(http.StatusConflict, "this order is already "+status)
	}
	next := OrderApproved
	if !approve {
		next = OrderRejected
		if _, err := tx.ExecContext(ctx, `UPDATE products p SET stock = COALESCE(p.stock, 0) + oi.quantity
			FROM order_items oi WHERE oi.order_id = $1 AND oi.product_id = p.product_id`, id); err != nil {
			return internalError(c, err)
		}
	}
	if _, err := tx.ExecContext(ctx, `UPDATE orders SET status = $2, decided_by = $3, decided_at = now() WHERE order_id = $1`,
		id, next, currentUser(c).ID); err != nil {
		return internalError(c, err)
	}
	if err := tx.Commit(); err != nil {
		return internalError(c, err)
	}
	list, err := queryOrders(ctx, `WHERE o.order_id = $1`, id)
	if err != nil || len(list) == 0 {
		return internalError(c, errors.Join(err, errors.New("order vanished")))
	}
	onOrderDecided(owner, list[0])
	return c.JSON(http.StatusOK, list[0])
}

// onOrderDecided: notification hook (part 7).
var onOrderDecided = func(ownerID int, o OrderJSON) {}
