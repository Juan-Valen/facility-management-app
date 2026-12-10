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

// Task checklists per area (part 6): the area's template (area_tasks) and what was done on a day (task_runs).

type TaskJSON struct {
	ID      string  `json:"id"`
	Title   string  `json:"title"`
	Done    bool    `json:"done"`
	DoneBy  *string `json:"doneBy"`
	DoneAt  *string `json:"doneAt"`
	Note    *string `json:"note"`
	PhotoID *string `json:"photoId"`
	// Mine: the signed-in user ticked it (they may untick it; managers may untick any).
	Mine bool `json:"mine"`
	// Who a manager assigned the task to (nil: anyone in the area).
	AssignedToID   *string `json:"assignedToId"`
	AssignedToName *string `json:"assignedToName"`
}

type ChecklistJSON struct {
	AreaID  string     `json:"areaId"`
	Date    string     `json:"date"`
	Tasks   []TaskJSON `json:"tasks"`
	Done    int        `json:"done"`
	Total   int        `json:"total"`
	Percent int        `json:"percent"`
}

// checklistDate: ?date= or today (server time). Future dates can be read but not ticked.
func checklistDate(raw string) (string, error) {
	if raw == "" {
		return time.Now().Format("2006-01-02"), nil
	}
	if _, ok := parseDate(raw); !ok {
		return "", httpErr(http.StatusBadRequest, "date must be YYYY-MM-DD")
	}
	return raw, nil
}

func loadChecklist(ctx context.Context, areaID int, date string, me *AuthUser) (ChecklistJSON, error) {
	rows, err := Db.QueryContext(ctx, `SELECT t.task_id, t.title, r.run_id IS NOT NULL, u.name, r.done_at, r.note, r.photo_id, COALESCE(r.done_by = $3, FALSE),
			t.assigned_to, a.name
		FROM area_tasks t
		LEFT JOIN task_runs r ON r.task_id = t.task_id AND r.run_date = $2::date
		LEFT JOIN users u ON u.user_id = r.done_by
		LEFT JOIN users a ON a.user_id = t.assigned_to
		WHERE t.area_id = $1 AND t.active
		ORDER BY t.position, t.task_id`, areaID, date, me.ID)
	if err != nil {
		return ChecklistJSON{}, err
	}
	defer rows.Close()
	list := ChecklistJSON{AreaID: fmt.Sprint(areaID), Date: date, Tasks: []TaskJSON{}}
	for rows.Next() {
		var (
			t      TaskJSON
			id     int
			doneBy sql.NullString
			doneAt sql.NullTime
			note   sql.NullString
			photo  sql.NullInt64
			asgID  sql.NullInt64
			asgNm  sql.NullString
		)
		if err := rows.Scan(&id, &t.Title, &t.Done, &doneBy, &doneAt, &note, &photo, &t.Mine, &asgID, &asgNm); err != nil {
			return list, err
		}
		t.ID = fmt.Sprint(id)
		if asgID.Valid {
			s := fmt.Sprint(asgID.Int64)
			t.AssignedToID, t.AssignedToName = &s, &asgNm.String
		}
		if doneBy.Valid {
			t.DoneBy = &doneBy.String
		}
		if doneAt.Valid {
			s := isoTime(doneAt.Time)
			t.DoneAt = &s
		}
		if note.Valid {
			t.Note = &note.String
		}
		if photo.Valid {
			s := fmt.Sprint(photo.Int64)
			t.PhotoID = &s
		}
		if t.Done {
			list.Done++
		}
		list.Tasks = append(list.Tasks, t)
	}
	list.Total = len(list.Tasks)
	if list.Total > 0 {
		list.Percent = list.Done * 100 / list.Total
	}
	return list, rows.Err()
}

func areaExists(ctx context.Context, id int) (bool, error) {
	var ok bool
	err := Db.QueryRowContext(ctx, `SELECT EXISTS (SELECT 1 FROM areas WHERE area_id = $1)`, id).Scan(&ok)
	return ok, err
}

// GET /api/areas/:id/tasks?date=
func getChecklistHandler(c *echo.Context) error {
	areaID, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	date, err := checklistDate(c.QueryParam("date"))
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	if ok, err := areaExists(ctx, areaID); err != nil {
		return internalError(c, err)
	} else if !ok {
		return httpErr(http.StatusNotFound, "unknown area")
	}
	list, err := loadChecklist(ctx, areaID, date, currentUser(c))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// POST /api/areas/:id/tasks {"title"} (managers) → the checklist
func addAreaTaskHandler(c *echo.Context) error {
	areaID, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	var req struct {
		Title string `json:"title"`
	}
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	title := strings.TrimSpace(req.Title)
	if title == "" || utf8.RuneCountInString(title) > 200 {
		return httpErr(http.StatusBadRequest, "title must be 1–200 characters")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	res, err := Db.ExecContext(ctx, `INSERT INTO area_tasks (area_id, title, position)
		SELECT $1, $2, COALESCE((SELECT max(position) FROM area_tasks WHERE area_id = $1), 0) + 1
		WHERE EXISTS (SELECT 1 FROM areas WHERE area_id = $1)`, areaID, title)
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusNotFound, "unknown area")
	}
	date, _ := checklistDate("")
	list, err := loadChecklist(ctx, areaID, date, currentUser(c))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, list)
}

// DELETE /api/tasks/:taskId (managers): takes the task off the checklist; history stays.
func removeAreaTaskHandler(c *echo.Context) error {
	id, err := pathID(c, "taskId", "")
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	res, err := Db.ExecContext(ctx, `UPDATE area_tasks SET active = FALSE WHERE task_id = $1 AND active`, id)
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusNotFound, "unknown task")
	}
	return c.NoContent(http.StatusNoContent)
}

// PATCH /api/tasks/:taskId {"title"?: "...", "move"?: "up"|"down"} (managers): rename or reorder a checklist task;
// its id (and so its history and assignee) stays. Returns the area's checklist.
func editAreaTaskHandler(c *echo.Context) error {
	id, err := pathID(c, "taskId", "")
	if err != nil {
		return err
	}
	var req struct {
		Title *string `json:"title"`
		Move  string  `json:"move"`
	}
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	if req.Move != "" && req.Move != "up" && req.Move != "down" {
		return httpErr(http.StatusBadRequest, "move must be up or down")
	}
	var title string
	if req.Title != nil {
		title = strings.TrimSpace(*req.Title)
		if title == "" || utf8.RuneCountInString(title) > 200 {
			return httpErr(http.StatusBadRequest, "title must be 1–200 characters")
		}
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	tx, err := Db.BeginTx(ctx, nil)
	if err != nil {
		return internalError(c, err)
	}
	defer tx.Rollback()
	var areaID int
	// Lock the area, not the task: two moves in one area otherwise deadlock on the renumbering below.
	err = tx.QueryRowContext(ctx, `SELECT a.area_id FROM area_tasks t JOIN areas a ON a.area_id = t.area_id
		WHERE t.task_id = $1 AND t.active FOR UPDATE OF a`, id).Scan(&areaID)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown task")
	}
	if err != nil {
		return internalError(c, err)
	}
	if req.Title != nil {
		if _, err := tx.ExecContext(ctx, `UPDATE area_tasks SET title = $2 WHERE task_id = $1`, id, title); err != nil {
			return internalError(c, err)
		}
	}
	if req.Move != "" {
		// Number the area's tasks 1..n (positions may tie), then swap with the neighbour; the ends don't move.
		step := map[string]int{"up": -1, "down": 1}[req.Move]
		if _, err := tx.ExecContext(ctx, `UPDATE area_tasks t SET position = o.n FROM
			(SELECT task_id, row_number() OVER (ORDER BY position, task_id) AS n FROM area_tasks WHERE area_id = $1 AND active) o
			WHERE t.task_id = o.task_id`, areaID); err != nil {
			return internalError(c, err)
		}
		if _, err := tx.ExecContext(ctx, `UPDATE area_tasks t SET position = CASE WHEN t.task_id = $1 THEN me.position + $3 ELSE me.position END
			FROM (SELECT position FROM area_tasks WHERE task_id = $1) me
			WHERE t.area_id = $2 AND t.active AND t.position IN (me.position, me.position + $3)
			  AND EXISTS (SELECT 1 FROM area_tasks x WHERE x.area_id = $2 AND x.active AND x.position = me.position + $3)`, id, areaID, step); err != nil {
			return internalError(c, err)
		}
	}
	if err := tx.Commit(); err != nil {
		return internalError(c, err)
	}
	date, _ := checklistDate("")
	list, err := loadChecklist(ctx, areaID, date, currentUser(c))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// PUT /api/tasks/:taskId/assignee {"userId": "3" | null} (managers): who should do the task; they get a notification.
func assignTaskHandler(c *echo.Context) error {
	id, err := pathID(c, "taskId", "")
	if err != nil {
		return err
	}
	var req struct {
		UserID *string `json:"userId"`
	}
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	var userID *int
	if req.UserID != nil && *req.UserID != "" {
		uid, ok := parseID(*req.UserID, "")
		if !ok {
			return httpErr(http.StatusBadRequest, "invalid userId")
		}
		userID = &uid
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	if userID != nil {
		var role string
		err := Db.QueryRowContext(ctx, `SELECT role FROM users WHERE user_id = $1`, *userID).Scan(&role)
		if errors.Is(err, sql.ErrNoRows) || role == RolePending || role == RoleInactive {
			return httpErr(http.StatusBadRequest, "unknown user")
		}
		if err != nil {
			return internalError(c, err)
		}
	}
	var areaID int
	var title, areaName string
	err = Db.QueryRowContext(ctx, `UPDATE area_tasks t SET assigned_to = $2 FROM areas a
		WHERE t.task_id = $1 AND t.active AND a.area_id = t.area_id
		RETURNING t.area_id, t.title, a.name`, id, userID).Scan(&areaID, &title, &areaName)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown task")
	}
	if err != nil {
		return internalError(c, err)
	}
	if userID != nil && *userID != currentUser(c).ID {
		notifyUsers(ctx, []int{*userID}, Notification{Kind: "task_assigned", Title: "New task for you",
			Body: fmt.Sprintf("%s – %s", title, areaName), Data: map[string]string{"areaId": fmt.Sprint(areaID), "taskId": fmt.Sprint(id)}})
	}
	date, _ := checklistDate("")
	list, err := loadChecklist(ctx, areaID, date, currentUser(c))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

type tickRequest struct {
	Date    string  `json:"date"`
	Note    *string `json:"note"`
	PhotoID *string `json:"photoId"`
}

// taskArea returns the area of an active task (0 if there is none).
func taskArea(ctx context.Context, taskID int) (int, error) {
	var area int
	err := Db.QueryRowContext(ctx, `SELECT area_id FROM area_tasks WHERE task_id = $1 AND active`, taskID).Scan(&area)
	if errors.Is(err, sql.ErrNoRows) {
		return 0, nil
	}
	return area, err
}

// POST /api/tasks/:taskId/done {date?, note?, photoId?} → the area's checklist.
// Idempotent: ticking a done task keeps who did it first and only adds a photo/note if given.
func tickTaskHandler(c *echo.Context) error {
	taskID, err := pathID(c, "taskId", "")
	if err != nil {
		return err
	}
	var req tickRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	date, err := checklistDate(req.Date)
	if err != nil {
		return err
	}
	if date > time.Now().Format("2006-01-02") {
		return httpErr(http.StatusBadRequest, "tasks can't be done in the future")
	}
	var note sql.NullString
	if req.Note != nil && strings.TrimSpace(*req.Note) != "" {
		n := strings.TrimSpace(*req.Note)
		if utf8.RuneCountInString(n) > 500 {
			return httpErr(http.StatusBadRequest, "note must be at most 500 characters")
		}
		note = sql.NullString{String: n, Valid: true}
	}
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	var photo sql.NullInt64
	if req.PhotoID != nil && *req.PhotoID != "" {
		pid, ok := parseID(*req.PhotoID, "")
		if !ok {
			return httpErr(http.StatusBadRequest, "invalid photoId")
		}
		var owner int
		err := Db.QueryRowContext(ctx, `SELECT uploaded_by FROM task_photos WHERE photo_id = $1`, pid).Scan(&owner)
		if errors.Is(err, sql.ErrNoRows) || (err == nil && owner != u.ID) {
			return httpErr(http.StatusBadRequest, "unknown photo")
		}
		if err != nil {
			return internalError(c, err)
		}
		photo = sql.NullInt64{Int64: int64(pid), Valid: true}
	}
	area, err := taskArea(ctx, taskID)
	if err != nil {
		return internalError(c, err)
	}
	if area == 0 {
		return httpErr(http.StatusNotFound, "unknown task")
	}
	// The shift: this user's shift in this area on that day, if planned.
	_, err = Db.ExecContext(ctx, `INSERT INTO task_runs (task_id, run_date, done_by, note, photo_id, shift_id)
		VALUES ($1, $2::date, $3, $4, $5,
		        (SELECT shift_id FROM shifts WHERE user_id = $3 AND shift_date = $2::date AND area_id = $6 ORDER BY start_time LIMIT 1))
		ON CONFLICT (task_id, run_date) DO UPDATE
		SET note = COALESCE(EXCLUDED.note, task_runs.note), photo_id = COALESCE(EXCLUDED.photo_id, task_runs.photo_id)`,
		taskID, date, u.ID, note, photo, area)
	if err != nil {
		return internalError(c, err)
	}
	list, err := loadChecklist(ctx, area, date, u)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// DELETE /api/tasks/:taskId/done?date= → the area's checklist. Only who ticked it, or a manager.
func untickTaskHandler(c *echo.Context) error {
	taskID, err := pathID(c, "taskId", "")
	if err != nil {
		return err
	}
	date, err := checklistDate(c.QueryParam("date"))
	if err != nil {
		return err
	}
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	area, err := taskArea(ctx, taskID)
	if err != nil {
		return internalError(c, err)
	}
	if area == 0 {
		return httpErr(http.StatusNotFound, "unknown task")
	}
	var doneBy int
	err = Db.QueryRowContext(ctx, `SELECT done_by FROM task_runs WHERE task_id = $1 AND run_date = $2::date`, taskID, date).Scan(&doneBy)
	switch {
	case errors.Is(err, sql.ErrNoRows):
		// Not done: nothing to undo (retries are fine).
	case err != nil:
		return internalError(c, err)
	case doneBy != u.ID && !u.CanManage():
		return httpErr(http.StatusForbidden, "only the person who did it or a manager can undo this")
	default:
		if _, err := Db.ExecContext(ctx, `DELETE FROM task_runs WHERE task_id = $1 AND run_date = $2::date`, taskID, date); err != nil {
			return internalError(c, err)
		}
	}
	list, err := loadChecklist(ctx, area, date, u)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// POST /api/task-photos (raw image/jpeg) → {"photoId"}
func uploadTaskPhotoHandler(c *echo.Context) error {
	jpeg, err := readJPEG(c)
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	var id int
	if err := Db.QueryRowContext(ctx, `INSERT INTO task_photos (uploaded_by, data) VALUES ($1, $2) RETURNING photo_id`, currentUser(c).ID, jpeg).Scan(&id); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, map[string]string{"photoId": fmt.Sprint(id)})
}

// GET /api/task-photos/:id → image/jpeg (any signed-in user: photo proof is shared with the team)
func getTaskPhotoHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	var data []byte
	err = Db.QueryRowContext(ctx, `SELECT data FROM task_photos WHERE photo_id = $1`, id).Scan(&data)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown photo")
	}
	if err != nil {
		return internalError(c, err)
	}
	c.Response().Header().Set("Cache-Control", "private, max-age=86400")
	return c.Blob(http.StatusOK, "image/jpeg", data)
}
