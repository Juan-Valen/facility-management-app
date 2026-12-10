package main

import (
	"database/sql"
	"fmt"
	"net/http"
	"strconv"

	"github.com/labstack/echo/v5"
)

// Part 10: key history — every check-out of a key set, newest first.

type KeyHistoryJSON struct {
	ID           string  `json:"id"`
	UserName     string  `json:"userName"`
	CheckedOutAt string  `json:"checkedOutAt"`
	ReturnedAt   *string `json:"returnedAt"`
	ReturnedBy   *string `json:"returnedBy"` // set when someone else (a manager) returned it
	// Overdue: still out past the deadline. Late: returned after it.
	Overdue bool `json:"overdue"`
	Late    bool `json:"late"`
	Minutes int  `json:"minutes"` // how long it was (or has been) out
}

// GET /api/keys/:id/history?limit=50
func keyHistoryHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	limit := 50
	if raw := c.QueryParam("limit"); raw != "" {
		n, err := strconv.Atoi(raw)
		if err != nil || n < 1 || n > 200 {
			return httpErr(http.StatusBadRequest, "limit must be between 1 and 200")
		}
		limit = n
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
	rows, err := Db.QueryContext(ctx, `
		SELECT kc.checkout_id, u.name, kc.checked_out_at, kc.returned_at,
		       CASE WHEN kc.returned_by IS NOT NULL AND kc.returned_by <> kc.user_id THEN rb.name END,
		       `+overdueSQL("kc", "localtimestamp")+`,
		       kc.returned_at IS NOT NULL AND `+lateAtSQL("kc", "(kc.returned_at AT TIME ZONE current_setting('TimeZone'))")+`,
		       (EXTRACT(EPOCH FROM COALESCE(kc.returned_at, now()) - kc.checked_out_at) / 60)::int
		FROM key_checkouts kc
		JOIN users u ON u.user_id = kc.user_id
		LEFT JOIN users rb ON rb.user_id = kc.returned_by
		WHERE kc.set_id = $1
		ORDER BY kc.checked_out_at DESC, kc.checkout_id DESC
		LIMIT $2`, id, limit)
	if err != nil {
		return internalError(c, err)
	}
	defer rows.Close()
	list := []KeyHistoryJSON{}
	for rows.Next() {
		var (
			h        KeyHistoryJSON
			cid      int
			out      sql.NullTime
			returned sql.NullTime
			by       sql.NullString
		)
		if err := rows.Scan(&cid, &h.UserName, &out, &returned, &by, &h.Overdue, &h.Late, &h.Minutes); err != nil {
			return internalError(c, err)
		}
		h.ID = fmt.Sprint(cid)
		h.CheckedOutAt = isoTime(out.Time)
		if returned.Valid {
			t := isoTime(returned.Time)
			h.ReturnedAt = &t
		}
		if by.Valid {
			b := by.String
			h.ReturnedBy = &b
		}
		list = append(list, h)
	}
	if err := rows.Err(); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}
