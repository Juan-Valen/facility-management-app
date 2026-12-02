# Chat: what the database needs

For Juan. The chat works in the app today on demo data. To make it real, `database/init.sql` needs the tables below. They follow the style of the current schema (`SERIAL` ids, `users.user_id`).

The endpoints and JSON are in [`API_CONTRACT.md`](API_CONTRACT.md) → *Chat (#21–#27)*.

## 1. Changes to `users`

Chat decides who may talk to whom by role, and the server has to find the signed-in user from the Microsoft token.

```sql
ALTER TABLE users
    ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'Worker'
        CHECK (role IN ('Manager', 'Supervisor', 'Worker')),
    ADD COLUMN entra_oid UUID NULL UNIQUE;  -- the "oid" claim of the sign-in token
```

(Or put both columns straight into `CREATE TABLE users`.)

## 2. New tables

Add these **before** the `GRANT` lines, so `appuser` gets access to them too.

```sql
CREATE TABLE conversations
(
    conversation_id SERIAL NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (conversation_id)
);

-- Two rows per 1:1 chat. A group chat later = more rows, no schema change.
CREATE TABLE conversation_members
(
    conversation_id INT NOT NULL,
    user_id INT NOT NULL,
    last_read_at TIMESTAMPTZ NULL,
    PRIMARY KEY (conversation_id, user_id),
    FOREIGN KEY (conversation_id) REFERENCES conversations(conversation_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);

-- Chat photos. Stored in the database to keep the setup simple (photos are 200–500 KB).
CREATE TABLE chat_images
(
    image_id SERIAL NOT NULL,
    conversation_id INT NOT NULL,
    uploader_id INT NOT NULL,
    jpeg BYTEA NOT NULL CHECK (octet_length(jpeg) <= 5242880),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (image_id),
    FOREIGN KEY (conversation_id) REFERENCES conversations(conversation_id),
    FOREIGN KEY (uploader_id) REFERENCES users(user_id)
);

CREATE TABLE messages
(
    message_id SERIAL NOT NULL,
    conversation_id INT NOT NULL,
    sender_id INT NOT NULL,
    text VARCHAR(2000) NOT NULL,             -- '' when deleted
    client_id VARCHAR(64) NOT NULL,          -- sent by the app; stops duplicate messages on retry
    reply_to_id INT NULL,                    -- the message this one answers
    image_id INT NULL UNIQUE,                -- photo; then text is an optional caption
    status VARCHAR(10) NOT NULL DEFAULT 'Sent'
        CHECK (status IN ('Sent', 'Delivered', 'Read')),
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),  -- change on create, status change and delete
    PRIMARY KEY (message_id),
    UNIQUE (conversation_id, sender_id, client_id),
    FOREIGN KEY (conversation_id) REFERENCES conversations(conversation_id),
    FOREIGN KEY (sender_id) REFERENCES users(user_id),
    FOREIGN KEY (reply_to_id) REFERENCES messages(message_id),
    FOREIGN KEY (image_id) REFERENCES chat_images(image_id)
);

CREATE INDEX messages_by_update ON messages (conversation_id, updated_at); -- polling: ?after=
CREATE INDEX messages_by_time   ON messages (conversation_id, sent_at);    -- paging:  ?before=
```

## 3. Test data

```sql
UPDATE users SET role = 'Manager'    WHERE email = 'john.doe@example.com';
UPDATE users SET role = 'Supervisor' WHERE email = 'jane.smith@example.com';
-- everyone else stays 'Worker'

INSERT INTO conversations DEFAULT VALUES;                       -- conversation 1
INSERT INTO conversation_members (conversation_id, user_id) VALUES (1, 1), (1, 3);
INSERT INTO messages (conversation_id, sender_id, text, client_id)
VALUES (1, 1, 'Hi Bob, is the Market Hall done?', 'seed-1'),
       (1, 3, 'Yes, finished at 14:30.', 'seed-2');
```

## 4. How the endpoints use the tables

| Endpoint | Query |
|---|---|
| `GET chat/me` | `users` row whose `entra_oid` = token `oid` |
| `GET chat/contacts` | `users` filtered by role rules (Manager: everyone, Worker: Managers + Supervisors) |
| `GET chat/conversations` | my `conversation_members` rows → other member, last message, unread = their messages with `status <> 'Read'` |
| `POST chat/conversations` | find a conversation with exactly me + them, else insert one + 2 members |
| `GET …/messages` | `ORDER BY sent_at DESC LIMIT 30`, then return oldest first |
| `GET …/messages?after=` | `WHERE updated_at > to_timestamp(after / 1000.0)` |
| `GET …/messages?before=&limit=` | `WHERE sent_at < … ORDER BY sent_at DESC LIMIT limit`, then oldest first |
| `POST …/messages` | `INSERT … ON CONFLICT (conversation_id, sender_id, client_id) DO NOTHING`, then return the row |
| `POST …/read` | set their messages to `'Read'`, `updated_at = now()`; set my `last_read_at` |
| `DELETE …/messages/{id}` | only if `sender_id` = me: `text = '', deleted = true, image_id = NULL, updated_at = now()`, then delete the `chat_images` row |
| `POST …/images` | check size ≤ 5 MB and JPEG start bytes `FF D8 FF`, `INSERT INTO chat_images … RETURNING image_id` |
| `GET …/images/{id}` | `SELECT jpeg FROM chat_images WHERE image_id = $1 AND conversation_id = $2`, send as `image/jpeg` |

Rules for every chat query:
- Check the user is in `conversation_members` for that conversation (`403` otherwise).
- Always use `$1, $2…` parameters, never build SQL from strings.
- JSON uses string ids (`"id": "42"`) and times as epoch milliseconds: `(extract(epoch FROM sent_at) * 1000)::bigint`.
