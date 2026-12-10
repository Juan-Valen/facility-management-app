package main

import (
	"bytes"
	"fmt"
	"net/http"
	"testing"
)

func TestCanChat(t *testing.T) {
	if canChat(RoleWorker, RoleWorker) || !canChat(RoleWorker, RoleManager) || !canChat(RoleSupervisor, RoleWorker) {
		t.Fatal("role rules")
	}
}

func userID(t *testing.T, email string) string {
	var id int
	if err := Db.QueryRow(`SELECT user_id FROM users WHERE email = $1`, email).Scan(&id); err != nil {
		t.Fatal(err)
	}
	return fmt.Sprint(id)
}

func TestChatContactsFollowRoles(t *testing.T) {
	tc := newTestClient(t)
	var me ChatUserJSON
	tc.json(worker, http.MethodGet, "/api/chat/me", nil, http.StatusOK, &me)
	if me.Role != RoleWorker || me.Name != "Bob Johnson" {
		t.Fatalf("%+v", me)
	}
	var contacts []ChatUserJSON
	tc.json(worker, http.MethodGet, "/api/chat/contacts", nil, http.StatusOK, &contacts)
	if len(contacts) != 2 { // the Manager and the Supervisor
		t.Fatalf("worker contacts: %+v", contacts)
	}
	tc.json(manager, http.MethodGet, "/api/chat/contacts", nil, http.StatusOK, &contacts)
	if len(contacts) != 9 {
		t.Fatalf("manager contacts: %d", len(contacts))
	}
	tc.json(worker, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": userID(t, worker2)}, http.StatusForbidden, nil)
	tc.json(worker, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": userID(t, worker)}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": "9999"}, http.StatusNotFound, nil)
}

func TestChatTwoUsersEndToEnd(t *testing.T) {
	tc := newTestClient(t)
	// The seed has a John ↔ Bob conversation; starting it again returns the same one.
	var conv, again ConversationJSON
	tc.json(manager, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": userID(t, worker)}, http.StatusOK, &conv)
	tc.json(worker, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": userID(t, manager)}, http.StatusOK, &again)
	if conv.ID != again.ID || conv.Participant.Name != "Bob Johnson" || conv.LastMessage == nil {
		t.Fatalf("%+v / %+v", conv, again)
	}
	base := "/api/chat/conversations/" + conv.ID

	var sent, retry ChatMessageJSON
	tc.json(manager, http.MethodPost, base+"/messages", map[string]any{"text": "  Are you on site?  ", "clientId": "local-1"}, http.StatusCreated, &sent)
	if sent.Text != "Are you on site?" || sent.Status != "Sent" || sent.ClientID != "local-1" {
		t.Fatalf("%+v", sent)
	}
	tc.json(manager, http.MethodPost, base+"/messages", map[string]any{"text": "Are you on site?", "clientId": "local-1"}, http.StatusCreated, &retry)
	if retry.ID != sent.ID {
		t.Fatal("retry created a duplicate")
	}

	// Bob's list shows 1 unread (seed messages from John are unread too: 2 in total).
	var convs []ConversationJSON
	tc.json(worker, http.MethodGet, "/api/chat/conversations", nil, http.StatusOK, &convs)
	if len(convs) != 1 || convs[0].UnreadCount != 2 || convs[0].LastMessage.ID != sent.ID {
		t.Fatalf("%+v", convs)
	}
	// Fetching delivered it; John sees the status change with ?after=.
	var page []ChatMessageJSON
	tc.json(worker, http.MethodGet, base+"/messages", nil, http.StatusOK, &page)
	if len(page) != 3 || page[2].ID != sent.ID {
		t.Fatalf("page %+v", page)
	}
	find := func(list []ChatMessageJSON, id string) *ChatMessageJSON {
		for i := range list {
			if list[i].ID == id {
				return &list[i]
			}
		}
		return nil
	}
	var changed []ChatMessageJSON
	tc.json(manager, http.MethodGet, fmt.Sprintf("%s/messages?after=%d", base, sent.UpdatedAt), nil, http.StatusOK, &changed)
	if m := find(changed, sent.ID); m == nil || m.Status != "Delivered" {
		t.Fatalf("after delivered: %+v", changed)
	}
	cursor := find(changed, sent.ID).UpdatedAt
	tc.json(worker, http.MethodPost, base+"/read", nil, http.StatusNoContent, nil)
	tc.json(manager, http.MethodGet, fmt.Sprintf("%s/messages?after=%d", base, cursor), nil, http.StatusOK, &changed)
	if m := find(changed, sent.ID); m == nil || m.Status != "Read" {
		t.Fatalf("after read: %+v", changed)
	}

	// Reply, validation, delete.
	var reply ChatMessageJSON
	tc.json(worker, http.MethodPost, base+"/messages", map[string]any{"text": "Yes", "clientId": "b-1", "replyToId": sent.ID}, http.StatusCreated, &reply)
	if reply.ReplyToID == nil || *reply.ReplyToID != sent.ID {
		t.Fatalf("%+v", reply)
	}
	tc.json(worker, http.MethodPost, base+"/messages", map[string]any{"text": "  ", "clientId": "b-2"}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, base+"/messages", map[string]any{"text": string(bytes.Repeat([]byte("a"), 2001)), "clientId": "b-3"}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, base+"/messages", map[string]any{"text": "x", "clientId": "b-4", "replyToId": "99999"}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodDelete, base+"/messages/"+sent.ID, nil, http.StatusForbidden, nil)
	var tomb ChatMessageJSON
	tc.json(manager, http.MethodDelete, base+"/messages/"+sent.ID, nil, http.StatusOK, &tomb)
	if !tomb.Deleted || tomb.Text != "" {
		t.Fatalf("%+v", tomb)
	}

	// Outsiders can't read or write.
	tc.json(worker2, http.MethodGet, base+"/messages", nil, http.StatusForbidden, nil)
	tc.json(worker2, http.MethodPost, base+"/messages", map[string]any{"text": "hi", "clientId": "x"}, http.StatusForbidden, nil)
}

func TestChatPaging(t *testing.T) {
	tc := newTestClient(t)
	var conv ConversationJSON
	tc.json(manager, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": userID(t, worker2)}, http.StatusCreated, &conv)
	base := "/api/chat/conversations/" + conv.ID
	for i := 0; i < 35; i++ {
		tc.exec(`INSERT INTO messages (conversation_id, sender_id, text, client_id, sent_at, updated_at)
			VALUES ($1, $2, $3, $4, now() - make_interval(mins => $5), now() - make_interval(mins => $5))`,
			conv.ID, userID(t, manager), fmt.Sprintf("m%d", i), fmt.Sprintf("c%d", i), 100-i)
	}
	var newest, older []ChatMessageJSON
	tc.json(manager, http.MethodGet, base+"/messages", nil, http.StatusOK, &newest)
	if len(newest) != 30 || newest[0].Text != "m5" || newest[29].Text != "m34" {
		t.Fatalf("newest: %d %s..%s", len(newest), newest[0].Text, newest[29].Text)
	}
	tc.json(manager, http.MethodGet, fmt.Sprintf("%s/messages?before=%d&limit=30", base, newest[0].SentAt), nil, http.StatusOK, &older)
	if len(older) != 5 || older[0].Text != "m0" {
		t.Fatalf("older: %+v", older)
	}
	tc.json(manager, http.MethodGet, base+"/messages?after=abc", nil, http.StatusBadRequest, nil)
}

func TestChatImages(t *testing.T) {
	tc := newTestClient(t)
	var conv ConversationJSON
	tc.json(manager, http.MethodPost, "/api/chat/conversations", map[string]string{"participantId": userID(t, worker)}, http.StatusOK, &conv)
	base := "/api/chat/conversations/" + conv.ID
	jpeg := append([]byte{0xFF, 0xD8, 0xFF, 0xE0}, bytes.Repeat([]byte{1}, 100)...)

	tc.json(manager, http.MethodPost, base+"/images", []byte("GIF89a"), http.StatusUnsupportedMediaType, nil)
	tc.json(manager, http.MethodPost, base+"/images", append(jpeg, make([]byte, maxImageBytes)...), http.StatusRequestEntityTooLarge, nil)
	tc.json(worker2, http.MethodPost, base+"/images", jpeg, http.StatusForbidden, nil)

	var up struct{ ImageID string }
	tc.json(manager, http.MethodPost, base+"/images", jpeg, http.StatusCreated, &up)
	var msg ChatMessageJSON
	tc.json(manager, http.MethodPost, base+"/messages", map[string]any{"text": "", "clientId": "p1", "imageId": up.ImageID}, http.StatusCreated, &msg)
	if msg.ImageID == nil || *msg.ImageID != up.ImageID {
		t.Fatalf("%+v", msg)
	}
	// One message per photo.
	tc.json(manager, http.MethodPost, base+"/messages", map[string]any{"text": "again", "clientId": "p2", "imageId": up.ImageID}, http.StatusBadRequest, nil)
	rec := tc.do(worker, http.MethodGet, base+"/images/"+up.ImageID, nil)
	if rec.Code != http.StatusOK || rec.Header().Get("Content-Type") != "image/jpeg" || !bytes.Equal(rec.Body.Bytes(), jpeg) {
		t.Fatalf("download: %d %s", rec.Code, rec.Header().Get("Content-Type"))
	}
	tc.json(worker2, http.MethodGet, base+"/images/"+up.ImageID, nil, http.StatusForbidden, nil)
	// Deleting the message removes the photo.
	tc.json(manager, http.MethodDelete, base+"/messages/"+msg.ID, nil, http.StatusOK, nil)
	tc.json(worker, http.MethodGet, base+"/images/"+up.ImageID, nil, http.StatusNotFound, nil)
}

// A deactivated participant's chat leaves the list: clients only know Manager/Supervisor/Worker.
func TestChatConversationsHideInactive(t *testing.T) {
	tc := newTestClient(t)
	var before, after []ConversationJSON
	tc.json(manager, http.MethodGet, "/api/chat/conversations", nil, http.StatusOK, &before)
	if _, err := Db.Exec(`UPDATE users SET role = 'Inactive' WHERE email = $1`, worker); err != nil {
		t.Fatal(err)
	}
	tc.json(manager, http.MethodGet, "/api/chat/conversations", nil, http.StatusOK, &after)
	if len(after) != len(before)-1 {
		t.Fatalf("before %d, after %d", len(before), len(after))
	}
	for _, c := range after {
		if c.Participant.Role == RoleInactive || c.Participant.Role == RolePending {
			t.Fatalf("leaked %+v", c.Participant)
		}
	}
}
