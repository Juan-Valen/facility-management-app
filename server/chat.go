package main

import (
	"bytes"
	"context"
	"database/sql"
	"errors"
	"io"
	"net/http"
	"strconv"
	"strings"
	"unicode/utf8"

	"github.com/labstack/echo/v5"
)

// Chat endpoints #21–#29 (backlog/API_CONTRACT.md, backlog/CHAT_DATABASE.md).

const (
	chatPageSize    = 30
	chatMaxPage     = 100
	maxMessageChars = 2000
	maxImageBytes   = 5 * 1024 * 1024
)

type ChatUserJSON struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	Role     string `json:"role"`
	Subtitle string `json:"subtitle"`
}

type ChatMessageJSON struct {
	ID             string  `json:"id"`
	ConversationID string  `json:"conversationId"`
	SenderID       string  `json:"senderId"`
	Text           string  `json:"text"`
	SentAt         int64   `json:"sentAt"`
	Status         string  `json:"status"`
	ClientID       string  `json:"clientId"`
	UpdatedAt      int64   `json:"updatedAt"`
	ReplyToID      *string `json:"replyToId"`
	Deleted        bool    `json:"deleted"`
	ImageID        *string `json:"imageId"`
}

type ConversationJSON struct {
	ID          string           `json:"id"`
	Participant ChatUserJSON     `json:"participant"`
	LastMessage *ChatMessageJSON `json:"lastMessage"`
	UnreadCount int              `json:"unreadCount"`
	UpdatedAt   int64            `json:"updatedAt"`
}

func roleSubtitle(role string) string {
	switch role {
	case RoleManager:
		return "Facility manager"
	case RoleSupervisor:
		return "Supervisor"
	default:
		return "Cleaner"
	}
}

func chatUser(id int, name, role string) ChatUserJSON {
	return ChatUserJSON{ID: strconv.Itoa(id), Name: name, Role: role, Subtitle: roleSubtitle(role)}
}

// canChat: Managers and Supervisors talk with everyone; Workers don't chat with other Workers.
func canChat(a, b string) bool {
	return b != RolePending && b != RoleInactive && !(a == RoleWorker && b == RoleWorker)
}

const messageColumns = `m.message_id, m.conversation_id, m.sender_id, m.text,
	floor(extract(epoch FROM m.sent_at) * 1000)::bigint, m.status, m.client_id,
	floor(extract(epoch FROM m.updated_at) * 1000)::bigint, m.reply_to_id, m.deleted, m.image_id`

type rowScanner interface{ Scan(...any) error }

func scanMessage(row rowScanner) (ChatMessageJSON, error) {
	var (
		m                ChatMessageJSON
		id, conv, sender int
		replyTo, imageID sql.NullInt64
	)
	err := row.Scan(&id, &conv, &sender, &m.Text, &m.SentAt, &m.Status, &m.ClientID, &m.UpdatedAt, &replyTo, &m.Deleted, &imageID)
	if err != nil {
		return m, err
	}
	m.ID, m.ConversationID, m.SenderID = strconv.Itoa(id), strconv.Itoa(conv), strconv.Itoa(sender)
	if replyTo.Valid {
		s := strconv.FormatInt(replyTo.Int64, 10)
		m.ReplyToID = &s
	}
	if imageID.Valid && !m.Deleted {
		s := strconv.FormatInt(imageID.Int64, 10)
		m.ImageID = &s
	}
	if m.Deleted {
		m.Text = ""
	}
	return m, nil
}

func queryMessages(ctx context.Context, q string, args ...any) ([]ChatMessageJSON, error) {
	rows, err := Db.QueryContext(ctx, q, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []ChatMessageJSON{}
	for rows.Next() {
		m, err := scanMessage(rows)
		if err != nil {
			return nil, err
		}
		list = append(list, m)
	}
	return list, rows.Err()
}

func reverse[T any](s []T) {
	for i, j := 0, len(s)-1; i < j; i, j = i+1, j-1 {
		s[i], s[j] = s[j], s[i]
	}
}

// requireMember returns the conversation id from the path if the user is in it (403 otherwise).
func requireMember(c *echo.Context, ctx context.Context, u *AuthUser) (int, error) {
	conv, err := pathID(c, "id", "")
	if err != nil {
		return 0, err
	}
	var ok bool
	err = Db.QueryRowContext(ctx, `SELECT EXISTS (SELECT 1 FROM conversation_members WHERE conversation_id = $1 AND user_id = $2)`, conv, u.ID).Scan(&ok)
	if err != nil {
		return 0, internalError(c, err)
	}
	if !ok {
		return 0, httpErr(http.StatusForbidden, "you are not in this conversation")
	}
	return conv, nil
}

// GET /api/chat/me
func chatMeHandler(c *echo.Context) error {
	u := currentUser(c)
	return c.JSON(http.StatusOK, chatUser(u.ID, u.Name, u.Role))
}

// GET /api/chat/contacts
func chatContactsHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	rows, err := Db.QueryContext(ctx, `SELECT user_id, name, role FROM users
		WHERE user_id <> $1 AND role NOT IN ('Pending', 'Inactive') AND ($2 <> 'Worker' OR role <> 'Worker')
		ORDER BY CASE role WHEN 'Manager' THEN 0 WHEN 'Supervisor' THEN 1 ELSE 2 END, name`, u.ID, u.Role)
	if err != nil {
		return internalError(c, err)
	}
	defer rows.Close()
	list := []ChatUserJSON{}
	for rows.Next() {
		var id int
		var name, role string
		if err := rows.Scan(&id, &name, &role); err != nil {
			return internalError(c, err)
		}
		list = append(list, chatUser(id, name, role))
	}
	if err := rows.Err(); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// markDelivered: messages from others in conv that reached me now count as Delivered.
func markDelivered(ctx context.Context, userID int, conv int) error {
	q := `UPDATE messages SET status = 'Delivered', updated_at = GREATEST(date_trunc('milliseconds', clock_timestamp()), updated_at + interval '1 millisecond')
		WHERE sender_id <> $1 AND status = 'Sent'
		  AND conversation_id IN (SELECT conversation_id FROM conversation_members WHERE user_id = $1)`
	args := []any{userID}
	if conv > 0 {
		q += ` AND conversation_id = $2`
		args = append(args, conv)
	}
	_, err := Db.ExecContext(ctx, q, args...)
	return err
}

// GET /api/chat/conversations
func chatConversationsHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	if err := markDelivered(ctx, u.ID, 0); err != nil {
		return internalError(c, err)
	}
	list, err := loadConversations(ctx, u.ID, 0)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// loadConversations lists the user's conversations (or only conv when > 0), newest activity first.
func loadConversations(ctx context.Context, userID, conv int) ([]ConversationJSON, error) {
	rows, err := Db.QueryContext(ctx, `
		SELECT c.conversation_id, o.user_id, o.name, o.role,
		       (SELECT count(*) FROM messages x WHERE x.conversation_id = c.conversation_id
		          AND x.sender_id <> $1 AND x.status <> 'Read' AND NOT x.deleted),
		       floor(extract(epoch FROM greatest(c.created_at, lm.sent_at)) * 1000)::bigint,
		       lm.message_id
		FROM conversation_members me
		JOIN conversations c ON c.conversation_id = me.conversation_id
		JOIN LATERAL (SELECT u.user_id, u.name, u.role FROM conversation_members om JOIN users u ON u.user_id = om.user_id
		              WHERE om.conversation_id = c.conversation_id AND om.user_id <> $1 LIMIT 1) o ON TRUE
		LEFT JOIN LATERAL (SELECT m.message_id, m.sent_at FROM messages m WHERE m.conversation_id = c.conversation_id
		                   ORDER BY m.sent_at DESC, m.message_id DESC LIMIT 1) lm ON TRUE
		WHERE me.user_id = $1 AND ($2 = 0 OR c.conversation_id = $2)
		  AND o.role NOT IN ('Pending', 'Inactive') -- same rule as contacts/canChat; history is kept
		ORDER BY 6 DESC`, userID, conv)
	if err != nil {
		return nil, err
	}
	type pending struct {
		conv   ConversationJSON
		lastID sql.NullInt64
	}
	var items []pending
	for rows.Next() {
		var (
			p             pending
			convID, other int
			name, role    string
		)
		if err := rows.Scan(&convID, &other, &name, &role, &p.conv.UnreadCount, &p.conv.UpdatedAt, &p.lastID); err != nil {
			rows.Close()
			return nil, err
		}
		p.conv.ID = strconv.Itoa(convID)
		p.conv.Participant = chatUser(other, name, role)
		items = append(items, p)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}
	out := make([]ConversationJSON, 0, len(items))
	for _, p := range items {
		if p.lastID.Valid {
			m, err := scanMessage(Db.QueryRowContext(ctx, "SELECT "+messageColumns+" FROM messages m WHERE m.message_id = $1", p.lastID.Int64))
			if err != nil {
				return nil, err
			}
			p.conv.LastMessage = &m
		}
		out = append(out, p.conv)
	}
	return out, nil
}

type startChatRequest struct {
	ParticipantID string `json:"participantId"`
}

// POST /api/chat/conversations — the existing 1:1 conversation with participantId, or a new one.
func chatStartHandler(c *echo.Context) error {
	u := currentUser(c)
	var req startChatRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	other, ok := parseID(req.ParticipantID, "")
	if !ok {
		return httpErr(http.StatusBadRequest, "invalid participantId")
	}
	if other == u.ID {
		return httpErr(http.StatusBadRequest, "you can't start a chat with yourself")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	var otherRole string
	err := Db.QueryRowContext(ctx, `SELECT role FROM users WHERE user_id = $1`, other).Scan(&otherRole)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown user")
	}
	if err != nil {
		return internalError(c, err)
	}
	if !canChat(u.Role, otherRole) {
		return httpErr(http.StatusForbidden, "you can't chat with this person")
	}

	tx, err := Db.BeginTx(ctx, nil)
	if err != nil {
		return internalError(c, err)
	}
	defer tx.Rollback()
	// Two people opening the same chat at once must get one conversation.
	lo, hi := min(u.ID, other), max(u.ID, other)
	if _, err := tx.ExecContext(ctx, `SELECT pg_advisory_xact_lock($1, $2)`, lo, hi); err != nil {
		return internalError(c, err)
	}
	var conv int
	err = tx.QueryRowContext(ctx, `
		SELECT a.conversation_id FROM conversation_members a
		JOIN conversation_members b ON b.conversation_id = a.conversation_id AND b.user_id = $2
		WHERE a.user_id = $1 AND (SELECT count(*) FROM conversation_members x WHERE x.conversation_id = a.conversation_id) = 2
		LIMIT 1`, u.ID, other).Scan(&conv)
	status := http.StatusOK
	if errors.Is(err, sql.ErrNoRows) {
		if err = tx.QueryRowContext(ctx, `INSERT INTO conversations DEFAULT VALUES RETURNING conversation_id`).Scan(&conv); err != nil {
			return internalError(c, err)
		}
		if _, err = tx.ExecContext(ctx, `INSERT INTO conversation_members (conversation_id, user_id) VALUES ($1, $2), ($1, $3)`, conv, u.ID, other); err != nil {
			return internalError(c, err)
		}
		status = http.StatusCreated
	} else if err != nil {
		return internalError(c, err)
	}
	if err := tx.Commit(); err != nil {
		return internalError(c, err)
	}
	list, err := loadConversations(ctx, u.ID, conv)
	if err != nil || len(list) == 0 {
		return internalError(c, errors.Join(err, errors.New("conversation not found after create")))
	}
	return c.JSON(status, list[0])
}

// GET /api/chat/conversations/:id/messages[?after=|?before=&limit=]
func chatMessagesHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	conv, err := requireMember(c, ctx, u)
	if err != nil {
		return err
	}
	if err := markDelivered(ctx, u.ID, conv); err != nil {
		return internalError(c, err)
	}
	after, before := c.QueryParam("after"), c.QueryParam("before")
	switch {
	case after != "":
		ms, err := strconv.ParseInt(after, 10, 64)
		if err != nil || ms < 0 {
			return httpErr(http.StatusBadRequest, "after must be epoch milliseconds")
		}
		list, err := queryMessages(ctx, "SELECT "+messageColumns+` FROM messages m
			WHERE m.conversation_id = $1 AND m.updated_at > to_timestamp($2 / 1000.0)
			ORDER BY m.sent_at, m.message_id`, conv, ms)
		if err != nil {
			return internalError(c, err)
		}
		return c.JSON(http.StatusOK, list)
	case before != "":
		ms, err := strconv.ParseInt(before, 10, 64)
		if err != nil || ms < 0 {
			return httpErr(http.StatusBadRequest, "before must be epoch milliseconds")
		}
		limit := chatPageSize
		if l := c.QueryParam("limit"); l != "" {
			if limit, err = strconv.Atoi(l); err != nil || limit < 1 {
				return httpErr(http.StatusBadRequest, "limit must be 1–100")
			}
			limit = min(limit, chatMaxPage)
		}
		list, err := queryMessages(ctx, "SELECT "+messageColumns+` FROM messages m
			WHERE m.conversation_id = $1 AND m.sent_at < to_timestamp($2 / 1000.0)
			ORDER BY m.sent_at DESC, m.message_id DESC LIMIT $3`, conv, ms, limit)
		if err != nil {
			return internalError(c, err)
		}
		reverse(list)
		return c.JSON(http.StatusOK, list)
	default:
		list, err := queryMessages(ctx, "SELECT "+messageColumns+` FROM messages m
			WHERE m.conversation_id = $1 ORDER BY m.sent_at DESC, m.message_id DESC LIMIT $2`, conv, chatPageSize)
		if err != nil {
			return internalError(c, err)
		}
		reverse(list)
		return c.JSON(http.StatusOK, list)
	}
}

type sendMessageRequest struct {
	Text      string  `json:"text"`
	ClientID  string  `json:"clientId"`
	ReplyToID *string `json:"replyToId"`
	ImageID   *string `json:"imageId"`
}

// POST /api/chat/conversations/:id/messages — a retry with the same clientId returns the stored message.
func chatSendHandler(c *echo.Context) error {
	u := currentUser(c)
	var req sendMessageRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	text := strings.TrimSpace(req.Text)
	clientID := strings.TrimSpace(req.ClientID)
	if clientID == "" || len(clientID) > 64 {
		return httpErr(http.StatusBadRequest, "clientId must be 1–64 characters")
	}
	if utf8.RuneCountInString(text) > maxMessageChars || (text == "" && req.ImageID == nil) {
		return httpErr(http.StatusBadRequest, "text must be 1–2000 characters")
	}
	var replyTo, imageID sql.NullInt64
	if req.ReplyToID != nil && *req.ReplyToID != "" {
		id, ok := parseID(*req.ReplyToID, "")
		if !ok {
			return httpErr(http.StatusBadRequest, "invalid replyToId")
		}
		replyTo = sql.NullInt64{Int64: int64(id), Valid: true}
	}
	if req.ImageID != nil && *req.ImageID != "" {
		id, ok := parseID(*req.ImageID, "")
		if !ok {
			return httpErr(http.StatusBadRequest, "invalid imageId")
		}
		imageID = sql.NullInt64{Int64: int64(id), Valid: true}
	} else if text == "" {
		return httpErr(http.StatusBadRequest, "text must be 1–2000 characters")
	}

	ctx, cancel := dbCtx(c)
	defer cancel()
	conv, err := requireMember(c, ctx, u)
	if err != nil {
		return err
	}
	// Retry of a message that was already stored: return it as it is.
	existing, err := scanMessage(Db.QueryRowContext(ctx, "SELECT "+messageColumns+` FROM messages m
		WHERE m.conversation_id = $1 AND m.sender_id = $2 AND m.client_id = $3`, conv, u.ID, clientID))
	if err == nil {
		return c.JSON(http.StatusCreated, existing)
	} else if !errors.Is(err, sql.ErrNoRows) {
		return internalError(c, err)
	}
	if replyTo.Valid {
		var ok bool
		if err := Db.QueryRowContext(ctx, `SELECT EXISTS (SELECT 1 FROM messages WHERE message_id = $1 AND conversation_id = $2)`, replyTo.Int64, conv).Scan(&ok); err != nil {
			return internalError(c, err)
		}
		if !ok {
			return httpErr(http.StatusBadRequest, "replyToId is not a message in this conversation")
		}
	}
	if imageID.Valid {
		var ok bool
		err := Db.QueryRowContext(ctx, `SELECT EXISTS (SELECT 1 FROM chat_images i WHERE i.image_id = $1 AND i.conversation_id = $2
			AND i.uploader_id = $3 AND NOT EXISTS (SELECT 1 FROM messages m WHERE m.image_id = i.image_id))`, imageID.Int64, conv, u.ID).Scan(&ok)
		if err != nil {
			return internalError(c, err)
		}
		if !ok {
			return httpErr(http.StatusBadRequest, "imageId must be an unused photo you uploaded to this conversation")
		}
	}
	var id int
	err = Db.QueryRowContext(ctx, `INSERT INTO messages (conversation_id, sender_id, text, client_id, reply_to_id, image_id, sent_at, updated_at)
		VALUES ($1, $2, $3, $4, $5, $6, date_trunc('milliseconds', clock_timestamp()), date_trunc('milliseconds', clock_timestamp()))
		ON CONFLICT (conversation_id, sender_id, client_id) DO NOTHING
		RETURNING message_id`, conv, u.ID, text, clientID, replyTo, imageID).Scan(&id)
	if isUniqueViolation(err) {
		return httpErr(http.StatusBadRequest, "this photo is already in a message")
	}
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return internalError(c, err)
	}
	// ErrNoRows = a parallel retry stored it first; the lookup below finds it either way.
	m, err := scanMessage(Db.QueryRowContext(ctx, "SELECT "+messageColumns+` FROM messages m
		WHERE m.conversation_id = $1 AND m.sender_id = $2 AND m.client_id = $3`, conv, u.ID, clientID))
	if err != nil {
		return internalError(c, err)
	}
	onChatMessage(conv, u, m)
	return c.JSON(http.StatusCreated, m)
}

// onChatMessage is a hook for notifications (part 7).
var onChatMessage = func(conv int, sender *AuthUser, m ChatMessageJSON) {}

// POST /api/chat/conversations/:id/read
func chatReadHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	conv, err := requireMember(c, ctx, u)
	if err != nil {
		return err
	}
	if _, err := Db.ExecContext(ctx, `UPDATE messages SET status = 'Read', updated_at = GREATEST(date_trunc('milliseconds', clock_timestamp()), updated_at + interval '1 millisecond')
		WHERE conversation_id = $1 AND sender_id <> $2 AND status <> 'Read'`, conv, u.ID); err != nil {
		return internalError(c, err)
	}
	if _, err := Db.ExecContext(ctx, `UPDATE conversation_members SET last_read_at = now() WHERE conversation_id = $1 AND user_id = $2`, conv, u.ID); err != nil {
		return internalError(c, err)
	}
	return c.NoContent(http.StatusNoContent)
}

// DELETE /api/chat/conversations/:id/messages/:messageId — delete for everyone, own messages only.
func chatDeleteHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	conv, err := requireMember(c, ctx, u)
	if err != nil {
		return err
	}
	msgID, err := pathID(c, "messageId", "")
	if err != nil {
		return err
	}
	var sender int
	var image sql.NullInt64
	err = Db.QueryRowContext(ctx, `SELECT sender_id, image_id FROM messages WHERE message_id = $1 AND conversation_id = $2`, msgID, conv).Scan(&sender, &image)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown message")
	}
	if err != nil {
		return internalError(c, err)
	}
	if sender != u.ID {
		return httpErr(http.StatusForbidden, "you can only delete your own messages")
	}
	tx, err := Db.BeginTx(ctx, nil)
	if err != nil {
		return internalError(c, err)
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, `UPDATE messages SET text = '', deleted = TRUE, image_id = NULL,
		updated_at = GREATEST(date_trunc('milliseconds', clock_timestamp()), updated_at + interval '1 millisecond') WHERE message_id = $1`, msgID); err != nil {
		return internalError(c, err)
	}
	if image.Valid {
		if _, err := tx.ExecContext(ctx, `DELETE FROM chat_images WHERE image_id = $1`, image.Int64); err != nil {
			return internalError(c, err)
		}
	}
	if err := tx.Commit(); err != nil {
		return internalError(c, err)
	}
	m, err := scanMessage(Db.QueryRowContext(ctx, "SELECT "+messageColumns+" FROM messages m WHERE m.message_id = $1", msgID))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, m)
}

// readJPEG reads a raw JPEG body: 413 over 5 MB, 415 if it doesn't start with FF D8 FF.
func readJPEG(c *echo.Context) ([]byte, error) {
	body, err := io.ReadAll(io.LimitReader(c.Request().Body, maxImageBytes+1))
	if err != nil {
		var maxErr *http.MaxBytesError
		if errors.As(err, &maxErr) || strings.Contains(err.Error(), "too large") {
			return nil, httpErr(http.StatusRequestEntityTooLarge, "photos can be at most 5 MB")
		}
		return nil, httpErr(http.StatusBadRequest, "couldn't read the photo")
	}
	if len(body) > maxImageBytes {
		return nil, httpErr(http.StatusRequestEntityTooLarge, "photos can be at most 5 MB")
	}
	if !bytes.HasPrefix(body, []byte{0xFF, 0xD8, 0xFF}) {
		return nil, httpErr(http.StatusUnsupportedMediaType, "only JPEG photos are accepted")
	}
	return body, nil
}

// POST /api/chat/conversations/:id/images (raw image/jpeg body)
func chatUploadImageHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	conv, err := requireMember(c, ctx, u)
	if err != nil {
		return err
	}
	jpeg, err := readJPEG(c)
	if err != nil {
		return err
	}
	var id int
	if err := Db.QueryRowContext(ctx, `INSERT INTO chat_images (conversation_id, uploader_id, jpeg) VALUES ($1, $2, $3) RETURNING image_id`,
		conv, u.ID, jpeg).Scan(&id); err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, map[string]string{"imageId": strconv.Itoa(id)})
}

// GET /api/chat/conversations/:id/images/:imageId
func chatImageHandler(c *echo.Context) error {
	u := currentUser(c)
	ctx, cancel := dbCtx(c)
	defer cancel()
	conv, err := requireMember(c, ctx, u)
	if err != nil {
		return err
	}
	imageID, err := pathID(c, "imageId", "")
	if err != nil {
		return err
	}
	var jpeg []byte
	err = Db.QueryRowContext(ctx, `SELECT jpeg FROM chat_images WHERE image_id = $1 AND conversation_id = $2`, imageID, conv).Scan(&jpeg)
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown photo")
	}
	if err != nil {
		return internalError(c, err)
	}
	c.Response().Header().Set("Cache-Control", "private, max-age=86400")
	return c.Blob(http.StatusOK, "image/jpeg", jpeg)
}
