# Database changes for Juan

Every change the app needed, in the order it was added. All of it is in `database/init.sql`, in the block
that starts at `-- >>> WECLEAN APP ADDITIONS` (after your seed data). Your existing tables and columns are
**not renamed or dropped**; only new tables/columns/indexes and seed rows were added.

The block is idempotent (`IF NOT EXISTS`, `WHERE NOT EXISTS`, `ON CONFLICT DO NOTHING`), so it can run
again on an existing database without losing data.

### Updating an existing database

With Docker there is nothing to run by hand any more. `docker-compose.yml` has a `migrate` service that
re-runs the `WECLEAN APP ADDITIONS` block of `init.sql` on every `docker compose up`. It waits for the
database to be healthy, and the server only starts after it has finished without errors
(`ON_ERROR_STOP=1`). So a new Part is applied on the next start.

**Caveat:** the block also holds the demo seed rows. If they are missing (for example you deleted them),
they are inserted again.

Without Docker, the same block can still be applied by hand:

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

## Part 4 — shifts, cart & orders, audits, key checkouts

New tables only; nothing existing changed.

| Table | Why |
|---|---|
| `shifts` (date, title, `user_id`, type Normal/Training/Hazardous, start/end `TIME`, optional `area_id` or free-text `location`, notes, `created_by`) + index on date | Shifts screen (API #2, #3); managers create/delete. **⚠ review**: one worker per shift row — a shift for two people is two rows |
| `cart_items` (`user_id`, `product_id`, quantity > 0; PK user+product) | Server-side cart (API #7–#11), so it survives reinstalls and works on two devices |
| `orders` (user, status, created_at) + `order_items` (order, product, quantity) | Checkout (API #12) and order history (#13). Checkout is one transaction: locks the products `FOR UPDATE` in id order, checks stock, inserts the order, lowers `products.stock`, empties the cart. Tested with concurrent checkouts: never oversells |
| `audits` (area, user, note, created_at) + index | "Log custodial audit" (API #16). The newest audit is the area's `lastCleaned` ("Cleaned 3h ago") |
| `key_checkouts` (set, user, checked_out_at, returned_at, returned_by) + **unique partial index: one open checkout per set** + index | Key check-out/return (API #19, #20) and the holder shown on key sets and NFC look-ups; `keysOut` in area stats. Rows are never deleted, so this is also the key history (part 10) |
| Seed: three shifts per weekday from 3 days ago to 10 days ahead, only when `shifts` is empty | Demo data; dates follow the day the DB is created |

## Part 5 — roles

Uses `users.role` from Part 0 (Manager / Supervisor / Worker). Only `orders` changes:

| Change | Why |
|---|---|
| `orders.decided_by INT NULL → users`, `orders.decided_at TIMESTAMPTZ NULL` | Who approved/rejected a cleaner's order, and when |
| `orders.status` CHECK `PENDING / APPROVED / REJECTED`, default `PENDING` (old `PLACED` rows become `APPROVED`) + partial index on pending orders | A Worker's order waits for a manager; a manager's order is approved at once. Rejecting gives the stock back |

**⚠ Review:** Supervisors get the same rights as Managers (plan shifts, approve orders, register NFC tags, add products,
dashboard, change roles). If supervisors should have fewer rights, change `CanManage()` in `server/roles.go`.

## Part 6 — task checklists per area

| Table | Why |
|---|---|
| `area_tasks` (area, title, position, `active`) + index | The checklist template of an area. Managers add tasks; removing one sets `active = FALSE` so history keeps its task |
| `task_photos` (uploaded_by, JPEG `BYTEA`, max 5 MB) | Optional photo proof (same limits as chat photos) |
| `task_runs` (task, `run_date`, optional `shift_id` → shifts `ON DELETE SET NULL`, done_by, done_at, optional photo, note) + **UNIQUE (task_id, run_date)** + index on date | A task done on a day. Ticking is idempotent (one row per task per day, first person kept). The shift is filled in automatically when the user has a shift in that area that day |
| Seed: five standard tasks for every area without a checklist | Demo |

**⚠ Review:** checklists are per day (`run_date`), not per shift; a shift link is stored when one matches.
If two shifts a day must each do the full checklist, the unique key should become `(task_id, shift_id)`.

## Part 7 — notifications

| Change | Why |
|---|---|
| `device_tokens` (token PK, user, platform android/ios, updated_at) + index | FCM push tokens. A token moves to whoever signs in on that phone; tokens FCM reports as dead are deleted |
| `notifications` (BIGSERIAL id, user, kind, title, body, `data JSONB`, created_at, read_at) + index (user, id) | Every notification is stored. The apps poll it (`?after=<id>`) and show local notifications — this is how iOS gets them without APNs, and Android without Firebase |
| `shifts.reminded_at`, `key_checkouts.overdue_notified_at` | "Sent once" markers for the every-minute jobs (shift in 30 min, overdue key) |

Sent on: new chat message (other members), a cleaner's order (managers), an order approved/rejected (the orderer),
a product crossing the low-stock line in a checkout (managers), shift starting within 30 min (the worker), a key
set becoming overdue (holder + managers; rule in `overdueSQL`: the holder's shift that day has ended, or 12 h without a shift).

## Part 8 — offline mode

| Change | Why |
|---|---|
| `orders.client_id` + unique index (user_id, client_id) where not null | An order queued offline is retried with the same `Idempotency-Key`; the server returns the first order instead of placing a second one |
| `key_checkouts.client_id` + unique index (user_id, client_id) where not null | Same for NFC/key check-outs queued offline. Returns are already idempotent (returning a key that is in is fine); task ticks are an upsert on (task_id, run_date) |

## Part 9 — stock alerts & reorder

| Change | Why |
|---|---|
| `products.min_stock INT NOT NULL DEFAULT 10` + CHECK ≥ 0 | Per-product low-stock line (was a hard-coded 10). `0 < stock < min_stock` is "low stock" in the filter, badge, `GET /products/low-stock` and the managers' low-stock notification |
| `restocks` (id, user, created_at), `restock_items` (restock, product, quantity > 0) | A manager marks a delivery as received → stock goes up, and the delivery is logged (dashboard: usage vs. deliveries) |

**For Juan:** the app's cart takes supplies *out* of the storeroom, so the "Suggested order" doesn't go into that cart (checking it out
would lower stock further). It is its own list, prefilled with "refill to 2 × minimum", that a manager adjusts and then marks as
received. If ordering from suppliers should go through the system (supplier_id on products), that is a follow-up.

## Part 10 — key history

No schema change: the history is read from `key_checkouts` (part 4) and the overdue rule reuses part 7's
`overdue_notified_at`. Note for Juan: `returned_by` records who closed a checkout, so a manager returning a key for a cleaner shows
in the history.

## Part 11 — dashboard

No schema change: `GET /api/dashboard` aggregates task_runs/area_tasks, orders/order_items, restocks, key_checkouts and products.

## Part 12 — Finnish + English

No schema change. Server notification texts (titles/bodies in `notifications`) are still English; the app
translates its own UI only.

## Part 13 — quality

No schema change. `docker-compose.yml` mounts `database/init.sql` into the Postgres image, so a fresh
volume gets your schema plus the app additions. **⚠ review**: `init.sql` creates `appuser` with a password
that is in git; fine for local use, change it on any real server.

## Part 14 — security

No schema change. `entra_oid` (part 0) now gets filled on a user's first Entra sign-in (matched by email),
and from then on the object id decides who the caller is.

## Part 15 — new sign-ins wait for a manager

| Change | Why |
|---|---|
| `users_role_check` now also allows `'Pending'` (constraint dropped and re-added) | A new Entra sign-in with an unknown email gets a `users` row with role `Pending`. Every `/api` route answers 403 for it until a manager sets a real role. Sign-up is open in the tenant, so new accounts get nothing by default. In dev auth mode the new user gets the dev default role instead |

## Part 16 — assigned checklist tasks

| Change | Why |
|---|---|
| `area_tasks.assigned_to INT NULL → users` | A manager can assign a checklist task to one person (`PUT /api/tasks/:taskId/assignee`). NULL = not assigned. Pending and Inactive users can't be assigned |

## Part 17 — team management

| Change | Why |
|---|---|
| `users_role_check` now also allows `'Inactive'` | Deactivates an account (offboarding): no access, but the history is kept |
| `role_changes` (id, user, `changed_by` → users, old_role, new_role, changed_at) + index on `changed_at DESC` | Audit log: every role change via `PUT /api/users/:id/role` writes a row. `GET /api/users/role-changes` shows the last 50 |

Rules in `setUserRoleHandler` (`server/roles.go`): nobody changes their own role, only a Manager gives or
removes the Manager role, and the last Manager can't be demoted or deactivated.

## Part 18 — tasks-missed alert

| Change | Why |
|---|---|
| `shifts.missed_checked_at TIMESTAMPTZ NULL` | "Checked once" marker for the every-minute missed-tasks job (`notifyMissedTasks`). When the last shift of the day in an area has ended with unticked tasks, the worker and the managers get a `tasks_missed` notification. Only shifts that ended in the last day are checked |

## Part 19 — problem reports

| Change | Why |
|---|---|
| `issue_reports` (id, area, `reported_by`, description ≤ 1000 chars, optional `photo_id` → `task_photos`, created_at, `resolved_by`, `resolved_at`) + partial index on open reports per area | Anyone can report a problem in an area, with an optional photo uploaded the same way as task photos. Managers are notified and mark it resolved |

## Part 20 — clock in / out

| Change | Why |
|---|---|
| `shifts.clocked_in_at`, `shifts.clocked_out_at` (`TIMESTAMPTZ NULL`) | Actual hours next to the planned ones. Only the person on the shift can clock in (once) and then out (once): `POST /api/shifts/:id/clock-in` and `/clock-out` |
