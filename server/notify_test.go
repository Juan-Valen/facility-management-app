package main

import (
	"context"
	"net/http"
	"sync"
	"testing"
	"time"
)

type fakePusher struct {
	mu   sync.Mutex
	sent []string // token|title
	gone map[string]bool
	done chan struct{}
}

func (f *fakePusher) Push(_ context.Context, token string, n Notification) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.sent = append(f.sent, token+"|"+n.Title)
	select {
	case f.done <- struct{}{}:
	default:
	}
	if f.gone[token] {
		return ErrTokenGone
	}
	return nil
}

func inbox(t *testing.T, tc *testClient, user string) []NotificationJSON {
	t.Helper()
	var list []NotificationJSON
	tc.json(user, http.MethodGet, "/api/notifications", nil, http.StatusOK, &list)
	return list
}

func kinds(list []NotificationJSON) map[string]int {
	m := map[string]int{}
	for _, n := range list {
		m[n.Kind]++
	}
	return m
}

func TestChatAndOrderNotifications(t *testing.T) {
	tc := newTestClient(t)
	var conv ConversationJSON
	tc.json(manager, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": userID(t, worker)}, http.StatusOK, &conv)
	tc.json(manager, http.MethodPost, "/api/chat/conversations/"+conv.ID+"/messages", map[string]any{"text": "Are you on site?", "clientId": "n-1"}, http.StatusCreated, nil)
	got := inbox(t, tc, worker)
	if len(got) != 1 || got[0].Kind != "chat" || got[0].Title != "John Doe" || got[0].Body != "Are you on site?" || got[0].Data["conversationId"] != conv.ID {
		t.Fatalf("%+v", got)
	}
	if len(inbox(t, tc, manager)) != 0 {
		t.Fatal("the sender is notified of their own message")
	}

	// A cleaner's order: managers are asked to approve; PRD-5 (40) going to 8 crosses the low-stock line.
	tc.json(worker, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-5", "quantity": 32}, http.StatusOK, nil)
	var order OrderJSON
	tc.json(worker, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, &order)
	m := kinds(inbox(t, tc, manager))
	if m["order_pending"] != 1 || m["low_stock"] != 1 {
		t.Fatalf("%+v", m)
	}
	tc.json(manager, http.MethodPost, "/api/orders/"+order.ID+"/approve", nil, http.StatusOK, nil)
	if k := kinds(inbox(t, tc, worker)); k["order_decided"] != 1 {
		t.Fatalf("%+v", k)
	}
	// Already low: another order of PRD-5 doesn't notify again.
	tc.json(manager, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-5", "quantity": 1}, http.StatusOK, nil)
	tc.json(manager, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, nil)
	if m := kinds(inbox(t, tc, manager)); m["low_stock"] != 1 {
		t.Fatalf("%+v", m)
	}
}

func TestShiftReminderAndOverdueKeyJobs(t *testing.T) {
	tc := newTestClient(t)
	ctx := context.Background()
	bob, alice := userID(t, worker), userID(t, worker2)
	tc.exec(`INSERT INTO shifts (shift_date, title, user_id, start_time, end_time) VALUES ('2027-03-01', 'Morning round', $1, '10:20', '14:00')`, bob)
	now := time.Date(2027, 3, 1, 10, 0, 0, 0, time.Local)
	for i := 0; i < 2; i++ { // the second run must not repeat it
		if err := remindShifts(ctx, now); err != nil {
			t.Fatal(err)
		}
	}
	got := inbox(t, tc, worker)
	if len(got) != 1 || got[0].Kind != "shift_soon" || got[0].Body != "Morning round starts at 10:20" {
		t.Fatalf("%+v", got)
	}

	// Bob: no shift on 2027-03-05, key out for 13 hours. Alice: her shift ended at 12:00.
	tc.exec(`INSERT INTO key_checkouts (set_id, user_id, checked_out_at) VALUES (1, $1, '2027-03-05 08:00')`, bob)
	tc.exec(`INSERT INTO shifts (shift_date, title, user_id, start_time, end_time) VALUES ('2027-03-05', 'Lab', $1, '08:00', '12:00')`, alice)
	tc.exec(`INSERT INTO key_checkouts (set_id, user_id, checked_out_at) VALUES (2, $1, '2027-03-05 09:00')`, alice)
	if err := notifyOverdueKeys(ctx, time.Date(2027, 3, 5, 11, 0, 0, 0, time.Local)); err != nil {
		t.Fatal(err)
	}
	if k := kinds(inbox(t, tc, worker2)); k["key_overdue"] != 0 {
		t.Fatal("alice's shift is still running")
	}
	for i := 0; i < 2; i++ {
		if err := notifyOverdueKeys(ctx, time.Date(2027, 3, 5, 21, 30, 0, 0, time.Local)); err != nil {
			t.Fatal(err)
		}
	}
	if k := kinds(inbox(t, tc, worker)); k["key_overdue"] != 1 {
		t.Fatalf("bob %+v", k)
	}
	if k := kinds(inbox(t, tc, worker2)); k["key_overdue"] != 1 {
		t.Fatalf("alice %+v", k)
	}
	if k := kinds(inbox(t, tc, manager)); k["key_overdue"] != 2 {
		t.Fatalf("manager %+v", k)
	}
}

func TestDevicesInboxAndPush(t *testing.T) {
	tc := newTestClient(t)
	fake := &fakePusher{gone: map[string]bool{"dead-token": true}, done: make(chan struct{}, 8)}
	pusher = fake
	t.Cleanup(func() { pusher = nil })

	tc.json(worker, http.MethodPost, "/api/devices", map[string]string{"token": "tok-bob", "platform": "android"}, http.StatusNoContent, nil)
	tc.json(worker, http.MethodPost, "/api/devices", map[string]string{"token": "dead-token", "platform": "android"}, http.StatusNoContent, nil)
	tc.json(worker, http.MethodPost, "/api/devices", map[string]string{"token": "x", "platform": "web"}, http.StatusBadRequest, nil)

	notifyUsers(context.Background(), []int{atoi(t, userID(t, worker))}, Notification{Kind: "test", Title: "Hello", Body: "World"})
	for i := 0; i < 2; i++ {
		select {
		case <-fake.done:
		case <-time.After(3 * time.Second):
			t.Fatal("no push sent")
		}
	}
	time.Sleep(100 * time.Millisecond) // the dead token is deleted after its push
	var n int
	_ = Db.QueryRow(`SELECT count(*) FROM device_tokens WHERE token = 'dead-token'`).Scan(&n)
	if n != 0 || len(fake.sent) != 2 {
		t.Fatalf("dead token kept=%d sent=%v", n, fake.sent)
	}

	list := inbox(t, tc, worker)
	if len(list) != 1 || list[0].Read {
		t.Fatalf("%+v", list)
	}
	var newer []NotificationJSON
	tc.json(worker, http.MethodGet, "/api/notifications?after="+list[0].ID, nil, http.StatusOK, &newer)
	if len(newer) != 0 {
		t.Fatalf("%+v", newer)
	}
	tc.json(worker, http.MethodPost, "/api/notifications/read", map[string]string{"upTo": list[0].ID}, http.StatusNoContent, nil)
	if !inbox(t, tc, worker)[0].Read {
		t.Fatal("not marked read")
	}
	tc.json(worker, http.MethodDelete, "/api/devices", map[string]string{"token": "tok-bob"}, http.StatusNoContent, nil)
}

func atoi(t *testing.T, s string) int {
	id, ok := parseID(s, "")
	if !ok {
		t.Fatal(s)
	}
	return id
}

func TestMissedTasksJob(t *testing.T) {
	tc := newTestClient(t)
	ctx := context.Background()
	bob := userID(t, worker)
	var area int
	if err := Db.QueryRow(`SELECT area_id FROM area_tasks WHERE active LIMIT 1`).Scan(&area); err != nil {
		t.Fatal(err)
	}
	tc.exec(`INSERT INTO shifts (shift_date, title, user_id, area_id, start_time, end_time) VALUES ('2027-03-02', 'Clean', $1, $2, '08:00', '12:00')`, bob, area)
	tc.exec(`INSERT INTO shifts (shift_date, title, user_id, area_id, start_time, end_time) VALUES ('2027-02-01', 'Old', $1, $2, '08:00', '12:00')`, bob, area)
	if err := notifyMissedTasks(ctx, time.Date(2027, 3, 2, 11, 0, 0, 0, time.Local)); err != nil {
		t.Fatal(err)
	}
	if k := kinds(inbox(t, tc, worker)); k["tasks_missed"] != 0 {
		t.Fatal("the shift is still running")
	}
	for i := 0; i < 2; i++ { // once per shift; the month-old shift is never reported
		if err := notifyMissedTasks(ctx, time.Date(2027, 3, 2, 12, 5, 0, 0, time.Local)); err != nil {
			t.Fatal(err)
		}
	}
	if k := kinds(inbox(t, tc, worker)); k["tasks_missed"] != 1 {
		t.Fatalf("worker %+v", k)
	}
	if k := kinds(inbox(t, tc, manager)); k["tasks_missed"] != 1 {
		t.Fatalf("manager %+v", k)
	}
}

func TestMissedTasksOncePerAreaAndDay(t *testing.T) {
	tc := newTestClient(t)
	ctx := context.Background()
	bob, alice := userID(t, worker), userID(t, worker2)
	// Bob mornings and Alice afternoons in area 1: only the end of the day counts, managers hear it once.
	tc.exec(`INSERT INTO shifts (shift_date, title, user_id, area_id, start_time, end_time) VALUES ('2027-03-02', 'AM', $1, 1, '08:00', '12:00')`, bob)
	tc.exec(`INSERT INTO shifts (shift_date, title, user_id, area_id, start_time, end_time) VALUES ('2027-03-02', 'PM', $1, 1, '12:00', '16:00')`, alice)
	for _, h := range []int{13, 17, 18} {
		if err := notifyMissedTasks(ctx, time.Date(2027, 3, 2, h, 0, 0, 0, time.Local)); err != nil {
			t.Fatal(err)
		}
	}
	if k := kinds(inbox(t, tc, worker)); k["tasks_missed"] != 0 {
		t.Fatalf("bob was alerted before the day's last shift ended: %+v", k)
	}
	if k := kinds(inbox(t, tc, worker2)); k["tasks_missed"] != 1 {
		t.Fatalf("alice %+v", k)
	}
	if k := kinds(inbox(t, tc, manager)); k["tasks_missed"] != 1 {
		t.Fatalf("manager %+v", k)
	}
}
