package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/labstack/echo/v5"
)

// Notifications (part 7). Every notification is stored in `notifications` (the app polls it and shows a local
// notification) and, when FCM is configured, also pushed to the user's devices.

type Notification struct {
	Kind  string // chat, order_pending, order_decided, low_stock, key_overdue, shift_soon
	Title string
	Body  string
	Data  map[string]string // e.g. conversationId, orderId, keyId
}

// Pusher sends a push message to one device token. ErrTokenGone means the token is dead and is removed.
type Pusher interface {
	Push(ctx context.Context, token string, n Notification) error
}

var ErrTokenGone = errors.New("device token no longer valid")

// pusher is nil unless FCM is configured (see fcm.go); then notifications are only in the inbox.
var pusher Pusher

func truncate(s string, max int) string {
	if utf8.RuneCountInString(s) <= max {
		return s
	}
	r := []rune(s)
	return string(r[:max-1]) + "…"
}

// notifyUsers stores n for every user and pushes it in the background.
func notifyUsers(ctx context.Context, userIDs []int, n Notification) {
	if len(userIDs) == 0 {
		return
	}
	data, _ := json.Marshal(n.Data)
	if n.Data == nil {
		data = []byte("{}")
	}
	title, body := truncate(n.Title, 200), truncate(n.Body, 1000)
	for _, id := range userIDs {
		if _, err := Db.ExecContext(ctx, `INSERT INTO notifications (user_id, kind, title, body, data) VALUES ($1, $2, $3, $4, $5)`,
			id, n.Kind, title, body, data); err != nil {
			log.Printf("notify: store for user %d: %v", id, err)
		}
	}
	if pusher != nil {
		go pushToUsers(userIDs, Notification{Kind: n.Kind, Title: title, Body: body, Data: n.Data})
	}
}

func pushToUsers(userIDs []int, n Notification) {
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	ids := make([]string, len(userIDs))
	for i, id := range userIDs {
		ids[i] = strconv.Itoa(id)
	}
	rows, err := Db.QueryContext(ctx, `SELECT token FROM device_tokens WHERE user_id = ANY(string_to_array($1, ',')::int[])`, strings.Join(ids, ","))
	if err != nil {
		log.Printf("push: tokens: %v", err)
		return
	}
	var tokens []string
	for rows.Next() {
		var t string
		if rows.Scan(&t) == nil {
			tokens = append(tokens, t)
		}
	}
	rows.Close()
	for _, t := range tokens {
		err := pusher.Push(ctx, t, n)
		if errors.Is(err, ErrTokenGone) {
			_, _ = Db.ExecContext(ctx, `DELETE FROM device_tokens WHERE token = $1`, t)
		} else if err != nil {
			log.Printf("push: %v", err) // never log the token itself
		}
	}
}

func managerIDs(ctx context.Context) []int {
	return userIDsWhere(ctx, `SELECT user_id FROM users WHERE role IN ('Manager', 'Supervisor')`)
}

func userIDsWhere(ctx context.Context, query string, args ...any) []int {
	rows, err := Db.QueryContext(ctx, query, args...)
	if err != nil {
		log.Printf("notify: recipients: %v", err)
		return nil
	}
	defer rows.Close()
	var ids []int
	for rows.Next() {
		var id int
		if rows.Scan(&id) == nil {
			ids = append(ids, id)
		}
	}
	return ids
}

func without(ids []int, skip int) []int {
	out := ids[:0:0]
	for _, id := range ids {
		if id != skip {
			out = append(out, id)
		}
	}
	return out
}

// ---- Hooks from the other parts ----

func init() {
	onChatMessage = func(conv int, sender *AuthUser, m ChatMessageJSON) {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		to := userIDsWhere(ctx, `SELECT user_id FROM conversation_members WHERE conversation_id = $1 AND user_id <> $2`, conv, sender.ID)
		body := m.Text
		if body == "" && m.ImageID != nil {
			body = "📷 Photo"
		}
		notifyUsers(ctx, to, Notification{Kind: "chat", Title: sender.Name, Body: body,
			Data: map[string]string{"conversationId": fmt.Sprint(conv), "messageId": m.ID}})
	}
	onOrderPlaced = func(ctx context.Context, u *AuthUser, o OrderJSON, lowStock []string) {
		if o.Status == OrderPending {
			notifyUsers(ctx, without(managerIDs(ctx), u.ID), Notification{Kind: "order_pending", Title: "Order to approve",
				Body: fmt.Sprintf("%s ordered %d item(s) (%s)", u.Name, o.TotalQuantity, o.ID), Data: map[string]string{"orderId": o.ID}})
		}
		if len(lowStock) > 0 {
			notifyUsers(ctx, managerIDs(ctx), Notification{Kind: "low_stock", Title: "Low stock",
				Body: strings.Join(lowStock, ", ") + " running low", Data: map[string]string{}})
		}
	}
	onOrderDecided = func(ownerID int, o OrderJSON) {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		verb := "approved"
		if o.Status == OrderRejected {
			verb = "rejected"
		}
		notifyUsers(ctx, []int{ownerID}, Notification{Kind: "order_decided", Title: "Order " + verb,
			Body: fmt.Sprintf("Your order %s (%d item(s)) was %s.", o.ID, o.TotalQuantity, verb), Data: map[string]string{"orderId": o.ID}})
	}
}

// ---- Jobs (every minute; see startJobs) ----

// remindShifts: "Shift in 30 min" once per shift. now is the server's local time (shift times are local).
func remindShifts(ctx context.Context, now time.Time) error {
	rows, err := Db.QueryContext(ctx, `UPDATE shifts s SET reminded_at = now()
		FROM users u
		WHERE u.user_id = s.user_id AND s.reminded_at IS NULL
		  AND (s.shift_date + s.start_time) > $1::timestamp
		  AND (s.shift_date + s.start_time) <= $1::timestamp + interval '30 minutes'
		RETURNING s.shift_id, s.user_id, s.title, to_char(s.start_time, 'HH24:MI'),
		          COALESCE((SELECT name FROM areas WHERE area_id = s.area_id), s.location, '')`, now.Format("2006-01-02 15:04:05"))
	if err != nil {
		return err
	}
	type reminder struct {
		shift, user      int
		title, at, where string
	}
	var list []reminder
	for rows.Next() {
		var r reminder
		if err := rows.Scan(&r.shift, &r.user, &r.title, &r.at, &r.where); err != nil {
			rows.Close()
			return err
		}
		list = append(list, r)
	}
	rows.Close()
	for _, r := range list {
		body := r.title + " starts at " + r.at
		if r.where != "" {
			body += " • " + r.where
		}
		notifyUsers(ctx, []int{r.user}, Notification{Kind: "shift_soon", Title: "Shift in 30 minutes", Body: body,
			Data: map[string]string{"shiftId": fmt.Sprint(r.shift)}})
	}
	return rows.Err()
}

// notifyOverdueKeys: once per checkout that became overdue (rule in overdueSQL), to the holder and the managers.
func notifyOverdueKeys(ctx context.Context, now time.Time) error {
	rows, err := Db.QueryContext(ctx, `UPDATE key_checkouts kc SET overdue_notified_at = now()
		FROM sets st, users u
		WHERE st.set_id = kc.set_id AND u.user_id = kc.user_id AND kc.overdue_notified_at IS NULL AND `+overdueSQL("kc", "$1")+`
		RETURNING kc.set_id, kc.user_id, u.name, COALESCE(NULLIF(TRIM(st.name), ''), 'Key set ' || COALESCE(st.spot, 0) || '.' || COALESCE(st.set, 0))`, now.Format("2006-01-02 15:04:05"))
	if err != nil {
		return err
	}
	type overdue struct {
		set, user int
		who, name string
	}
	var list []overdue
	for rows.Next() {
		var o overdue
		if err := rows.Scan(&o.set, &o.user, &o.who, &o.name); err != nil {
			rows.Close()
			return err
		}
		list = append(list, o)
	}
	rows.Close()
	for _, o := range list {
		data := map[string]string{"keyId": fmt.Sprint(o.set)}
		notifyUsers(ctx, []int{o.user}, Notification{Kind: "key_overdue", Title: "Return " + o.name, Body: "Your shift is over; please return the key set.", Data: data})
		notifyUsers(ctx, without(managerIDs(ctx), o.user), Notification{Kind: "key_overdue", Title: o.name + " is overdue", Body: o.who + " hasn't returned it.", Data: data})
	}
	return rows.Err()
}

// overdueSQL: an open checkout is overdue when the holder's shift that day has ended, or after 12 hours
// if they had no shift. alias is the key_checkouts alias, now a local "timestamp" parameter.
func overdueSQL(alias, now string) string {
	return alias + ".returned_at IS NULL AND " + lateAtSQL(alias, now)
}

// lateAtSQL: the checkout counts as late at local time `at` (same rule, without "not returned yet"), so key
// history can mark returns that came after the deadline.
func lateAtSQL(alias, at string) string {
	return fmt.Sprintf(`(
		EXISTS (SELECT 1 FROM shifts sh WHERE sh.user_id = %[1]s.user_id
		        AND sh.shift_date = (%[1]s.checked_out_at AT TIME ZONE current_setting('TimeZone'))::date
		        AND (sh.shift_date + sh.end_time) < %[2]s::timestamp
		        AND NOT EXISTS (SELECT 1 FROM shifts later WHERE later.user_id = %[1]s.user_id AND later.shift_date = sh.shift_date
		                        AND (later.shift_date + later.end_time) >= %[2]s::timestamp))
		OR (%[1]s.checked_out_at AT TIME ZONE current_setting('TimeZone')) < %[2]s::timestamp - interval '12 hours')`, alias, at)
}

// notifyMissedTasks: once per area and day, when the area's last shift that day ended in the last day with unticked checklist tasks, to the
// worker and the managers. The one-day window keeps a fresh deploy from alerting about old shifts.
func notifyMissedTasks(ctx context.Context, now time.Time) error {
	rows, err := Db.QueryContext(ctx, `UPDATE shifts s SET missed_checked_at = now()
		FROM users u, areas a
		WHERE u.user_id = s.user_id AND a.area_id = s.area_id AND s.missed_checked_at IS NULL
		  AND (s.shift_date + s.end_time) < $1::timestamp
		  AND (s.shift_date + s.end_time) >= $1::timestamp - interval '1 day'
		  -- Only the area's last shift that day: earlier shifts may leave tasks for later ones, and managers hear it once.
		  AND NOT EXISTS (SELECT 1 FROM shifts l WHERE l.area_id = s.area_id AND l.shift_date = s.shift_date
		                  AND (l.end_time, l.shift_id) > (s.end_time, s.shift_id))
		RETURNING s.user_id, u.name, a.area_id, a.name, to_char(s.shift_date, 'YYYY-MM-DD'),
		          (SELECT count(*) FROM area_tasks t WHERE t.area_id = s.area_id AND t.active
		             AND NOT EXISTS (SELECT 1 FROM task_runs r WHERE r.task_id = t.task_id AND r.run_date = s.shift_date))`,
		now.Format("2006-01-02 15:04:05"))
	if err != nil {
		return err
	}
	type missed struct {
		user, area, open    int
		who, areaName, date string
	}
	var list []missed
	for rows.Next() {
		var m missed
		if err := rows.Scan(&m.user, &m.who, &m.area, &m.areaName, &m.date, &m.open); err != nil {
			rows.Close()
			return err
		}
		if m.open > 0 {
			list = append(list, m)
		}
	}
	rows.Close()
	for _, m := range list {
		data := map[string]string{"areaId": fmt.Sprint(m.area), "date": m.date}
		body := fmt.Sprintf("%d task(s) not done in %s.", m.open, m.areaName)
		notifyUsers(ctx, []int{m.user}, Notification{Kind: "tasks_missed", Title: "Checklist not finished", Body: body, Data: data})
		notifyUsers(ctx, without(managerIDs(ctx), m.user), Notification{Kind: "tasks_missed", Title: m.areaName + ": tasks missed",
			Body: fmt.Sprintf("%s's shift ended with %d task(s) not done.", m.who, m.open), Data: data})
	}
	return rows.Err()
}

func runJobs(ctx context.Context, now time.Time) {
	if err := remindShifts(ctx, now); err != nil {
		log.Printf("job shift reminders: %v", err)
	}
	if err := notifyOverdueKeys(ctx, now); err != nil {
		log.Printf("job overdue keys: %v", err)
	}
	if err := notifyMissedTasks(ctx, now); err != nil {
		log.Printf("job missed tasks: %v", err)
	}
}

// startJobs runs the reminder jobs every minute until ctx ends.
func startJobs(ctx context.Context) {
	go func() {
		t := time.NewTicker(time.Minute)
		defer t.Stop()
		for {
			jobCtx, cancel := context.WithTimeout(ctx, 30*time.Second)
			runJobs(jobCtx, time.Now())
			cancel()
			select {
			case <-ctx.Done():
				return
			case <-t.C:
			}
		}
	}()
}

// ---- Endpoints ----

type deviceRequest struct {
	Token    string `json:"token"`
	Platform string `json:"platform"`
}

// POST /api/devices {token, platform} — registers this device for push.
func registerDeviceHandler(c *echo.Context) error {
	var req deviceRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	token := strings.TrimSpace(req.Token)
	if token == "" || len(token) > 4096 || (req.Platform != "android" && req.Platform != "ios") {
		return httpErr(http.StatusBadRequest, "token and platform (android or ios) are required")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	if _, err := Db.ExecContext(ctx, `INSERT INTO device_tokens (token, user_id, platform) VALUES ($1, $2, $3)
		ON CONFLICT (token) DO UPDATE SET user_id = EXCLUDED.user_id, platform = EXCLUDED.platform, updated_at = now()`,
		token, currentUser(c).ID, req.Platform); err != nil {
		return internalError(c, err)
	}
	return c.NoContent(http.StatusNoContent)
}

// DELETE /api/devices {token} — on sign-out.
func unregisterDeviceHandler(c *echo.Context) error {
	var req deviceRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	if _, err := Db.ExecContext(ctx, `DELETE FROM device_tokens WHERE token = $1 AND user_id = $2`, req.Token, currentUser(c).ID); err != nil {
		return internalError(c, err)
	}
	return c.NoContent(http.StatusNoContent)
}

type NotificationJSON struct {
	ID        string            `json:"id"`
	Kind      string            `json:"kind"`
	Title     string            `json:"title"`
	Body      string            `json:"body"`
	Data      map[string]string `json:"data"`
	CreatedAt string            `json:"createdAt"`
	Read      bool              `json:"read"`
}

// GET /api/notifications?after=<id>&limit= — newer than after, oldest first (default: the latest 50).
func getNotificationsHandler(c *echo.Context) error {
	after, _ := strconv.ParseInt(c.QueryParam("after"), 10, 64)
	limit, _ := strconv.Atoi(c.QueryParam("limit"))
	if limit <= 0 || limit > 100 {
		limit = 50
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	rows, err := Db.QueryContext(ctx, `SELECT * FROM (
		SELECT notification_id, kind, title, body, data, created_at, read_at IS NOT NULL FROM notifications
		WHERE user_id = $1 AND notification_id > $2 ORDER BY notification_id DESC LIMIT $3) x ORDER BY notification_id`,
		currentUser(c).ID, after, limit)
	if err != nil {
		return internalError(c, err)
	}
	defer rows.Close()
	list := []NotificationJSON{}
	for rows.Next() {
		var (
			n       NotificationJSON
			id      int64
			data    []byte
			created time.Time
		)
		if err := rows.Scan(&id, &n.Kind, &n.Title, &n.Body, &data, &created, &n.Read); err != nil {
			return internalError(c, err)
		}
		n.ID, n.CreatedAt = fmt.Sprint(id), isoTime(created)
		n.Data = map[string]string{}
		_ = json.Unmarshal(data, &n.Data)
		list = append(list, n)
	}
	if err := rows.Err(); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// POST /api/notifications/read {upTo} — marks the user's notifications up to that id read.
func readNotificationsHandler(c *echo.Context) error {
	var req struct {
		UpTo string `json:"upTo"`
	}
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	upTo, err := strconv.ParseInt(req.UpTo, 10, 64)
	if err != nil {
		return httpErr(http.StatusBadRequest, "upTo must be a notification id")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	if _, err := Db.ExecContext(ctx, `UPDATE notifications SET read_at = now() WHERE user_id = $1 AND notification_id <= $2 AND read_at IS NULL`,
		currentUser(c).ID, upTo); err != nil {
		return internalError(c, err)
	}
	return c.NoContent(http.StatusNoContent)
}
