package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/labstack/echo/v5"
)

// registerAPI adds the app's REST API (backlog/API_CONTRACT.md) under /api.
func registerAPI(e *echo.Echo) {
	e.GET("/api/health", healthHandler)

	api := e.Group("/api", authMiddleware(), requireKnownRole())
	manager := requireManager()

	api.GET("/me", meHandler)
	api.GET("/users", getUsersHandler, manager)
	api.GET("/users/role-changes", getRoleChangesHandler, manager)
	api.PUT("/users/:id/role", setUserRoleHandler, manager)

	// Catalog: areas, products, key sets
	api.GET("/areas", getAreasHandler)
	api.GET("/areas/stats", getAreaStatsHandler)
	api.GET("/products", getProductsHandler)
	api.POST("/products", createProductHandler, manager)
	api.GET("/products/barcode/:barcode", getProductByBarcodeHandler)
	api.GET("/products/low-stock", lowStockHandler)
	api.PUT("/products/:id/min-stock", setMinStockHandler, manager)
	api.POST("/restocks", restockHandler, manager)
	api.GET("/products/:id", getProductHandler)
	api.GET("/keys", getKeysHandler)
	api.GET("/keys/by-tag/:uid", getKeyByTagHandler)
	api.PUT("/keys/:id/tag", registerKeyTagHandler, manager)

	// Shifts
	api.GET("/shifts", getShiftsHandler)
	api.GET("/shifts/:id", getShiftHandler)
	api.POST("/shifts", createShiftHandler, manager)
	api.PUT("/shifts/:id", updateShiftHandler, manager)
	api.POST("/shifts/:id/clock-in", clockShiftHandler(false))
	api.POST("/shifts/:id/clock-out", clockShiftHandler(true))
	api.DELETE("/shifts/:id", deleteShiftHandler, manager)

	// Cart & orders
	api.GET("/cart", getCartHandler)
	api.DELETE("/cart", clearCartHandler)
	api.POST("/cart/items", addToCartHandler)
	api.PUT("/cart/items/:productId", setCartItemHandler)
	api.DELETE("/cart/items/:productId", removeCartItemHandler)
	api.POST("/cart/checkout", checkoutHandler)
	api.GET("/orders", getOrdersHandler)
	api.GET("/orders/pending", getPendingOrdersHandler, manager)
	api.POST("/orders/:id/approve", approveOrderHandler, manager)
	api.POST("/orders/:id/reject", rejectOrderHandler, manager)

	// Audits, key rings, key checkouts
	api.POST("/areas/:id/audits", logAuditHandler)
	api.POST("/keyrings/:id/verify", verifyKeyRingHandler)
	api.POST("/keys/:id/checkout", checkoutKeyHandler)
	api.POST("/keys/:id/return", returnKeyHandler)
	api.GET("/keys/:id/history", keyHistoryHandler)
	api.GET("/dashboard", dashboardHandler, manager)

	// Task checklists (part 6)
	api.GET("/areas/:id/tasks", getChecklistHandler)
	api.POST("/areas/:id/tasks", addAreaTaskHandler, manager)
	api.DELETE("/tasks/:taskId", removeAreaTaskHandler, manager)
	api.PATCH("/tasks/:taskId", editAreaTaskHandler, manager)
	api.PUT("/tasks/:taskId/assignee", assignTaskHandler, manager)
	api.POST("/tasks/:taskId/done", tickTaskHandler)
	api.DELETE("/tasks/:taskId/done", untickTaskHandler)
	api.GET("/areas/:id/reports", getReportsHandler)
	api.POST("/areas/:id/reports", createReportHandler)
	api.POST("/reports/:id/resolve", resolveReportHandler, manager)
	api.POST("/task-photos", uploadTaskPhotoHandler)
	api.GET("/task-photos/:id", getTaskPhotoHandler)

	// Notifications (part 7)
	api.POST("/devices", registerDeviceHandler)
	api.DELETE("/devices", unregisterDeviceHandler)
	api.GET("/notifications", getNotificationsHandler)
	api.POST("/notifications/read", readNotificationsHandler)

	// Chat (#21–#29)
	api.GET("/chat/me", chatMeHandler)
	api.GET("/chat/contacts", chatContactsHandler)
	api.GET("/chat/conversations", chatConversationsHandler)
	api.POST("/chat/conversations", chatStartHandler)
	api.GET("/chat/conversations/:id/messages", chatMessagesHandler)
	api.POST("/chat/conversations/:id/messages", chatSendHandler)
	api.POST("/chat/conversations/:id/read", chatReadHandler)
	api.DELETE("/chat/conversations/:id/messages/:messageId", chatDeleteHandler)
	api.POST("/chat/conversations/:id/images", chatUploadImageHandler)
	api.GET("/chat/conversations/:id/images/:imageId", chatImageHandler)
}

func healthHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	if err := Db.PingContext(ctx); err != nil {
		return httpErr(http.StatusServiceUnavailable, "database unavailable")
	}
	return c.JSON(http.StatusOK, map[string]string{"status": "ok"})
}

// ---- helpers ----

// httpErr is returned by handlers; Echo's error handler sends it as {"message": "..."}.
func httpErr(code int, message string) error {
	return echo.NewHTTPError(code, message)
}

// internalError logs the real error but never sends SQL details to the client.
func internalError(c *echo.Context, err error) error {
	if errors.Is(err, context.DeadlineExceeded) {
		return httpErr(http.StatusGatewayTimeout, "the database took too long")
	}
	slog.Error("request failed", "method", c.Request().Method, "path", c.Request().URL.Path, "error", err)
	return httpErr(http.StatusInternalServerError, "server error")
}

func dbCtx(c *echo.Context) (context.Context, context.CancelFunc) {
	return context.WithTimeout(c.Request().Context(), 10*time.Second)
}

// parseID reads ids such as "42" or "PRD-42".
func parseID(raw, prefix string) (int, bool) {
	raw = strings.TrimSpace(raw)
	if prefix != "" && len(raw) > len(prefix) && strings.EqualFold(raw[:len(prefix)], prefix) {
		raw = raw[len(prefix):]
	}
	n, err := strconv.Atoi(raw)
	return n, err == nil && n > 0 && n <= 2147483647
}

// pathID reads a numeric path parameter (400 if it isn't one).
func pathID(c *echo.Context, name, prefix string) (int, error) {
	id, ok := parseID(c.Param(name), prefix)
	if !ok {
		return 0, httpErr(http.StatusBadRequest, "invalid "+name)
	}
	return id, nil
}

// bindJSON decodes a JSON body (400 on failure).
func bindJSON(c *echo.Context, v any) error {
	if err := c.Bind(v); err != nil {
		return httpErr(http.StatusBadRequest, "invalid JSON body")
	}
	return nil
}

func isoTime(t time.Time) string { return t.UTC().Format(time.RFC3339) }
