package main

import (
	"database/sql"
	"errors"
	"fmt"
	"net/http"
	"strings"
	"unicode/utf8"

	"github.com/labstack/echo/v5"
)

// Problem reports: anyone flags a problem in an area (with an optional photo from POST /task-photos); managers
// are notified and mark it resolved.

type ReportJSON struct {
	ID          string  `json:"id"`
	AreaID      string  `json:"areaId"`
	Description string  `json:"description"`
	PhotoID     *string `json:"photoId"`
	ReportedBy  string  `json:"reportedBy"`
	CreatedAt   string  `json:"createdAt"`
	Resolved    bool    `json:"resolved"`
	ResolvedBy  *string `json:"resolvedBy"`
}

// GET /api/areas/:id/reports: open problems first, then the 20 latest resolved ones.
func getReportsHandler(c *echo.Context) error {
	areaID, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	rows, err := Db.QueryContext(ctx, `SELECT * FROM (
		SELECT r.report_id, r.area_id, r.description, r.photo_id, u.name, r.created_at, r.resolved_at IS NOT NULL, rb.name
		FROM issue_reports r JOIN users u ON u.user_id = r.reported_by LEFT JOIN users rb ON rb.user_id = r.resolved_by
		WHERE r.area_id = $1 AND r.resolved_at IS NULL
		UNION ALL (
		SELECT r.report_id, r.area_id, r.description, r.photo_id, u.name, r.created_at, TRUE, rb.name
		FROM issue_reports r JOIN users u ON u.user_id = r.reported_by LEFT JOIN users rb ON rb.user_id = r.resolved_by
		WHERE r.area_id = $1 AND r.resolved_at IS NOT NULL ORDER BY r.resolved_at DESC LIMIT 20)
	) x ORDER BY 7, 6 DESC`, areaID)
	if err != nil {
		return internalError(c, err)
	}
	defer rows.Close()
	list := []ReportJSON{}
	for rows.Next() {
		r, err := scanReport(rows)
		if err != nil {
			return internalError(c, err)
		}
		list = append(list, r)
	}
	if err := rows.Err(); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

func scanReport(row rowScanner) (ReportJSON, error) {
	var (
		r            ReportJSON
		id, area     int
		photo        sql.NullInt64
		resolvedBy   sql.NullString
		createdAtRaw sql.NullTime
	)
	if err := row.Scan(&id, &area, &r.Description, &photo, &r.ReportedBy, &createdAtRaw, &r.Resolved, &resolvedBy); err != nil {
		return r, err
	}
	r.ID, r.AreaID, r.CreatedAt = fmt.Sprint(id), fmt.Sprint(area), isoTime(createdAtRaw.Time)
	if photo.Valid {
		p := fmt.Sprint(photo.Int64)
		r.PhotoID = &p
	}
	if resolvedBy.Valid {
		r.ResolvedBy = &resolvedBy.String
	}
	return r, nil
}

// POST /api/areas/:id/reports {"description": "...", "photoId"?: "12"}: the photo must be one you uploaded.
func createReportHandler(c *echo.Context) error {
	areaID, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	var req struct {
		Description string  `json:"description"`
		PhotoID     *string `json:"photoId"`
	}
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	desc := strings.TrimSpace(req.Description)
	if desc == "" || utf8.RuneCountInString(desc) > 1000 {
		return httpErr(http.StatusBadRequest, "description must be 1–1000 characters")
	}
	var photo sql.NullInt64
	if req.PhotoID != nil && *req.PhotoID != "" {
		p, ok := parseID(*req.PhotoID, "")
		if !ok {
			return httpErr(http.StatusBadRequest, "invalid photoId")
		}
		photo = sql.NullInt64{Int64: int64(p), Valid: true}
	}
	me := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	var id int
	var areaName string
	err = Db.QueryRowContext(ctx, `INSERT INTO issue_reports (area_id, reported_by, description, photo_id)
		SELECT a.area_id, $2, $3, $4 FROM areas a
		WHERE a.area_id = $1 AND ($4::int IS NULL OR EXISTS (SELECT 1 FROM task_photos WHERE photo_id = $4::int AND uploaded_by = $2))
		RETURNING report_id, (SELECT name FROM areas WHERE area_id = $1)`, areaID, me.ID, desc, photo).Scan(&id, &areaName)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusBadRequest, "unknown area or photo")
	}
	if err != nil {
		return internalError(c, err)
	}
	notifyUsers(ctx, without(managerIDs(ctx), me.ID), Notification{Kind: "problem_reported", Title: "Problem in " + areaName,
		Body: me.Name + ": " + desc, Data: map[string]string{"areaId": fmt.Sprint(areaID), "reportId": fmt.Sprint(id)}})
	r, err := loadReport(c, id)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, r)
}

// POST /api/reports/:id/resolve (managers)
func resolveReportHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	res, err := Db.ExecContext(ctx, `UPDATE issue_reports SET resolved_at = now(), resolved_by = $2 WHERE report_id = $1 AND resolved_at IS NULL`, id, currentUser(c).ID)
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusNotFound, "unknown or already resolved report")
	}
	r, err := loadReport(c, id)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, r)
}

func loadReport(c *echo.Context, id int) (ReportJSON, error) {
	ctx, cancel := dbCtx(c)
	defer cancel()
	return scanReport(Db.QueryRowContext(ctx, `SELECT r.report_id, r.area_id, r.description, r.photo_id, u.name, r.created_at, r.resolved_at IS NOT NULL, rb.name
		FROM issue_reports r JOIN users u ON u.user_id = r.reported_by LEFT JOIN users rb ON rb.user_id = r.resolved_by
		WHERE r.report_id = $1`, id))
}
