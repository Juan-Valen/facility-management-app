# Database changes for Juan

Every change the app needed, in the order it was added. All of it is in `database/init.sql`, in the block
that starts at `-- >>> WECLEAN APP ADDITIONS` (after your seed data). Your existing tables and columns are
**not renamed or dropped**; only new tables/columns/indexes and seed rows were added.

The block is idempotent (`IF NOT EXISTS`, `WHERE NOT EXISTS`, `ON CONFLICT DO NOTHING`), so an existing
database can be updated without losing data:

```bash
sed -n '/^-- >>> WECLEAN APP ADDITIONS/,$p' database/init.sql | psql -d facility_management
```

Please review especially the rows marked **⚠ review**.

## Part 0 — server for the app

| Change | Why |
|---|---|
| `users.role VARCHAR(20) NOT NULL DEFAULT 'Worker'` + check `('Manager','Supervisor','Worker')` | Roles for chat rules and permissions (Worker = cleaner) |
| `users.entra_oid UUID NULL UNIQUE` | Links a users row to the Microsoft Entra account (`oid` claim) |
| `products.stock INT NULL CHECK (stock >= 0)` **⚠ review** | Central/warehouse stock shown in Supplies; orders draw from it. `areas_supplies.quantity` stays the on-site stock per area. Existing rows are filled from the sum of `areas_supplies.quantity` |
| Seed: 2 suppliers, 12 products with valid EAN-13 barcodes, `areas_supplies` rows, roles for john.doe (Manager) and jane.smith (Supervisor) | So the app has data |

## Part 1 — NFC key rings

| Change | Why |
|---|---|
| `sets.nfc_uid VARCHAR(32) NULL UNIQUE` **⚠ review** | The NTAG215 sticker is on the key ring. In your schema a ring is a `sets` row (the `keys` rows hang on it) and the app's "key" is a set, so the UID goes on `sets`, not on `keys`. Uppercase hex, e.g. `04A23B1C5D6E80`. `sets.rfid` is untouched and still matches lookups for sets without a tag |
| Seed: sets 1.1 and 1.2 get demo UIDs `04A23B1C5D6E80`, `04B7C2D91A3F80` | Demo / deep-link testing |

## Part 2 — chat

Exactly the tables from [`CHAT_DATABASE.md`](CHAT_DATABASE.md): `conversations`, `conversation_members`
(+ index on `user_id`), `chat_images` (JPEG in `BYTEA`, max 5 MB), `messages` (reply_to, deleted, image,
`client_id` idempotency, `updated_at` cursor) with the two indexes. Two small differences:
- `messages.sent_at` / `updated_at` default to `date_trunc('milliseconds', now())`: the API uses epoch milliseconds
  as the polling cursor, so storing microseconds would make `?after=` return a message twice.
- The seed conversation (John ↔ Bob) is only inserted when `conversations` is empty, so it is safe to re-run.

`users.role` and `users.entra_oid` were already added in Part 0.

Server-side notes:
- The server reads `DATABASE_URL` (no password in the code any more).
- Your original routes (`POST /areas`, `/products`, `/spots`, …) are unchanged. The app uses the new `/api/...` routes.
- In `areas.go` and `products.go`, `rows.Scan(&product)` / `rows.Scan(&prod)` pass a whole struct; `database/sql` can't scan into a struct, so those two legacy routes return 500. The app doesn't use them, so I left them as they are.
