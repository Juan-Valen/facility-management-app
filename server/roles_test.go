package main

import (
	"net/http"
	"strings"
	"testing"
)

func TestMeReportsRoleAndPermissions(t *testing.T) {
	tc := newTestClient(t)
	var me MeJSON
	tc.json(manager, http.MethodGet, "/api/me", nil, http.StatusOK, &me)
	if me.Role != RoleManager || !me.Permissions.ApproveOrders || me.Permissions.OrdersNeedApproval {
		t.Fatalf("%+v", me)
	}
	tc.json(worker, http.MethodGet, "/api/me", nil, http.StatusOK, &me)
	if me.Role != RoleWorker || me.Permissions.RegisterTags || !me.Permissions.OrdersNeedApproval || me.Email != worker {
		t.Fatalf("%+v", me)
	}
}

func TestWorkersCannotUseManagerEndpoints(t *testing.T) {
	tc := newTestClient(t)
	shift := map[string]string{"date": "2027-01-04", "title": "x", "employeeId": "3", "startTime": "08:00", "endTime": "09:00"}
	cases := []struct {
		method, path string
		body         any
	}{
		{http.MethodPost, "/api/shifts", shift},
		{http.MethodDelete, "/api/shifts/1", nil},
		{http.MethodPut, "/api/shifts/1", shift},
		{http.MethodPut, "/api/keys/1/tag", map[string]string{"uid": "04AABBCCDDEEFF"}},
		{http.MethodPost, "/api/products", map[string]any{"barcode": "1234567890128", "name": "X", "stock": 1}},
		{http.MethodGet, "/api/orders/pending", nil},
		{http.MethodPost, "/api/orders/ORD-1/approve", nil},
		{http.MethodPost, "/api/orders/ORD-1/reject", nil},
		{http.MethodGet, "/api/users", nil},
		{http.MethodPut, "/api/users/1/role", map[string]string{"role": "Worker"}},
	}
	for _, c := range cases {
		tc.json(worker, c.method, c.path, c.body, http.StatusForbidden, nil)
	}
	// Supervisors have manager rights.
	tc.exec(`UPDATE users SET role = 'Supervisor' WHERE email = $1`, worker2)
	tc.json(worker2, http.MethodGet, "/api/orders/pending", nil, http.StatusOK, nil)
	// A role outside the three gets nothing.
	tc.exec(`ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check`)
	tc.exec(`UPDATE users SET role = 'Guest' WHERE email = $1`, worker2)
	tc.json(worker2, http.MethodGet, "/api/areas", nil, http.StatusForbidden, nil)
}

func TestWorkerOrderNeedsApproval(t *testing.T) {
	tc := newTestClient(t)
	stock := func() (n int) {
		if err := Db.QueryRow(`SELECT stock FROM products WHERE product_id = 1`).Scan(&n); err != nil {
			t.Fatal(err)
		}
		return
	}
	before := stock()
	order := func(user string) OrderJSON {
		var o OrderJSON
		tc.json(user, http.MethodPost, "/api/cart/items", map[string]any{"productId": "PRD-1", "quantity": 2}, http.StatusOK, nil)
		tc.json(user, http.MethodPost, "/api/cart/checkout", nil, http.StatusCreated, &o)
		return o
	}
	first, second := order(worker), order(worker2)
	if first.Status != OrderPending || stock() != before-4 {
		t.Fatalf("%+v stock %d", first, stock())
	}
	if mine := order(manager); mine.Status != OrderApproved {
		t.Fatalf("manager orders are approved at once: %+v", mine)
	}

	var pending []OrderJSON
	tc.json(manager, http.MethodGet, "/api/orders/pending", nil, http.StatusOK, &pending)
	if len(pending) != 2 || pending[0].ID != first.ID || pending[0].UserName != "Bob Johnson" {
		t.Fatalf("%+v", pending)
	}
	var decided OrderJSON
	tc.json(manager, http.MethodPost, "/api/orders/"+first.ID+"/approve", nil, http.StatusOK, &decided)
	if decided.Status != OrderApproved {
		t.Fatalf("%+v", decided)
	}
	tc.json(manager, http.MethodPost, "/api/orders/"+first.ID+"/reject", nil, http.StatusConflict, nil)
	tc.json(manager, http.MethodPost, "/api/orders/"+second.ID+"/reject", nil, http.StatusOK, &decided)
	if decided.Status != OrderRejected || stock() != before-4 { // -2 -2 -2 +2
		t.Fatalf("%+v stock %d (before %d)", decided, stock(), before)
	}
	tc.json(manager, http.MethodPost, "/api/orders/ORD-9999/approve", nil, http.StatusNotFound, nil)
	tc.json(manager, http.MethodGet, "/api/orders/pending", nil, http.StatusOK, &pending)
	if len(pending) != 0 {
		t.Fatalf("%+v", pending)
	}
}

func TestManagersChangeRoles(t *testing.T) {
	tc := newTestClient(t)
	var users []UserJSON
	tc.json(manager, http.MethodGet, "/api/users", nil, http.StatusOK, &users)
	if len(users) < 3 {
		t.Fatalf("%+v", users)
	}
	bob := userID(t, worker)
	tc.json(manager, http.MethodPut, "/api/users/"+bob+"/role", map[string]string{"role": "Admin"}, http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPut, "/api/users/"+bob+"/role", map[string]string{"role": "Supervisor"}, http.StatusNoContent, nil)
	var me MeJSON
	tc.json(worker, http.MethodGet, "/api/me", nil, http.StatusOK, &me)
	if me.Role != RoleSupervisor || !me.Permissions.PlanShifts {
		t.Fatalf("%+v", me)
	}
	tc.json(manager, http.MethodPut, "/api/users/"+userID(t, manager)+"/role", map[string]string{"role": "Worker"}, http.StatusForbidden, nil)
}

func TestRoleGuardrailsAuditAndDeactivation(t *testing.T) {
	tc := newTestClient(t)
	const supervisor = "jane.smith@example.com" // seeded Supervisor
	const alice = "alice.williams@example.com" // seeded Worker
	bob := userID(t, worker)
	put := func(as, id, role string, want int) {
		t.Helper()
		tc.json(as, http.MethodPut, "/api/users/"+id+"/role", map[string]string{"role": role}, want, nil)
	}
	// Supervisors manage workers but can't hand out (or take away) Manager.
	put(supervisor, bob, RoleManager, http.StatusForbidden)
	put(supervisor, bob, RoleSupervisor, http.StatusNoContent)
	put(supervisor, userID(t, manager), RoleWorker, http.StatusForbidden)
	// A Manager can; then the two managers can't both be removed.
	put(manager, bob, RoleManager, http.StatusNoContent)
	put(worker, userID(t, manager), RoleWorker, http.StatusNoContent) // bob (now Manager) demotes john
	put(manager, bob, RoleWorker, http.StatusForbidden)                // john is a Worker now
	// Deactivation removes access but keeps the account; reactivation restores it.
	aliceID := userID(t, alice)
	put(worker, aliceID, RoleInactive, http.StatusNoContent)
	rec := tc.do(alice, http.MethodGet, "/api/me", nil)
	if rec.Code != http.StatusForbidden || !strings.Contains(rec.Body.String(), "deactivated") {
		t.Fatalf("%d %s", rec.Code, rec.Body.String())
	}
	var contacts []ChatUserJSON
	tc.json(worker, http.MethodGet, "/api/chat/contacts", nil, http.StatusOK, &contacts)
	for _, p := range contacts {
		if p.ID == aliceID {
			t.Fatal("inactive user listed as a contact")
		}
	}
	put(worker, aliceID, RoleWorker, http.StatusNoContent)
	tc.json(alice, http.MethodGet, "/api/me", nil, http.StatusOK, nil)
	// Audit log, newest first, and the person was told.
	var log []RoleChangeJSON
	tc.json(worker, http.MethodGet, "/api/users/role-changes", nil, http.StatusOK, &log)
	if len(log) != 5 || log[0].NewRole != RoleWorker || log[0].OldRole != RoleInactive || log[0].ChangedBy != "Bob Johnson" {
		t.Fatalf("%+v", log)
	}
	tc.json(alice, http.MethodGet, "/api/users/role-changes", nil, http.StatusForbidden, nil)
	var n int
	Db.QueryRow(`SELECT count(*) FROM notifications WHERE user_id = $1 AND kind = 'role_changed'`, bob).Scan(&n)
	if n != 2 {
		t.Fatalf("notifications %d", n)
	}
}
