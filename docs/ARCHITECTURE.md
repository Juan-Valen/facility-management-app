# Architecture

WeClean has three parts: a Kotlin Multiplatform mobile app, a Go REST server and a PostgreSQL database.

```
 ┌──────────── Android / iOS app ─────────────┐        ┌──── Go server (Echo) ────┐      ┌─ PostgreSQL 16 ─┐
 │ Compose screens  ←  ViewModels (StateFlow) │ HTTPS  │ auth (Entra JWT / dev)   │ SQL  │ Juan's schema   │
 │          ↓                                 │ JSON   │ role checks, rate limit  │ ───→ │ + tables added  │
 │ WeCleanRepository                          │ ─────→ │ handlers  /api/...       │      │ by the app      │
 │   OfflineRepository (cache + outbox)       │        │ jobs (every minute):     │      └─────────────────┘
 │   BackendRepository (errors → messages)    │        │  shift reminders,        │
 │   Retrofit (Android) / Ktor (iOS)          │        │  overdue keys,           │──→ FCM push (optional)
 │                                            │        │  missed tasks            │
 └────────────────────────────────────────────┘        └──────────────────────────┘
```

## Mobile app

`applications/facilitymanagement/` — Kotlin 2.4, Compose Multiplatform 1.12, one code base for both platforms.

| Module | Contents |
|---|---|
| `sharedLogic` | Models (`data/Models.kt`), the `WeCleanRepository` interface and its implementations, offline cache and outbox, API clients, settings. No UI |
| `sharedUI` | Compose screens, ViewModels, theme (`Theme.kt`), strings in `composeResources/values` (English) and `values-fi` (Finnish). Platform parts (NFC, camera, notifications, back handling) are `expect`/`actual` |
| `androidApp` | `MainActivity`, Microsoft sign-in (`LoginFlow.kt`, MSAL native auth), push (`Push.kt`), crash reporting |
| `iosApp` | SwiftUI host (`ContentView.swift`) with MSAL sign-in; shows the shared Compose UI through `MainViewController` |

### Layers

1. **Screens** (`*Screen.kt`) only draw state and forward taps to their ViewModel.
2. **ViewModels** (`*ViewModel.kt`) hold a `StateFlow` of screen state, call the repository and turn errors
   into `UiText` messages (localised strings), shown through a shared `MessageBus`.
3. **`AppGraph`** creates the ViewModels and holds the signed-in `UserSession` (user, role, `Permissions`).
   The UI hides actions with `Permissions` (`planShifts`, `approveOrders`, `seeDashboard`, `registerTags`,
   `addProducts`); the server enforces them.
4. **Repositories** (`ServiceLocator.repository`):
   - `MockRepository` – built-in demo data (Settings → Developer options → Demo data, debug only).
   - `OfflineRepository` – wraps the server repository. Successful reads are cached on the device; cart,
     orders, key check-out/return and checklist ticks are applied to the cache at once and queued in the
     `Outbox` when the server can't be reached. Each queued write has a client id, sent as
     `Idempotency-Key`, so a retry never happens twice on the server.
   - `BackendRepository` – maps HTTP errors to `ServerError` with a readable message.
   - `RetrofitRepository` (Android, OkHttp) / Ktor client (iOS) – the HTTP calls in `WeCleanApi` /
     `Endpoints`. Every request carries `Authorization: Bearer <token>` (or `X-Dev-User` in dev mode).
   - Chat has its own `ChatRepository` (remote or demo).
5. **Platform services**: NFC reader mode (Android) and CoreNFC (iOS), barcode scanning with Google's
   ML Kit code scanner (Android) and the camera on iOS, local notifications, photo picking.

Newer screens and ViewModels:
- `TeamScreen` / `TeamViewModel` – team management for managers and supervisors (opened from the app when
  `approveOrders` is allowed): approve or decline pending sign-ins, change roles, deactivate people.
- `ChecklistViewModel` – also assigns tasks to a person, sends problem reports (text and optional photo)
  and lets managers resolve them.
- `ShiftsViewModel` – clock in and out of your own shift today (`clock`).

Clock-in, role changes and the role history are online only; they are not queued in the `Outbox`.

The offline cache is stored as JSON files per signed-in user (`weclean-offline` in app storage). Android
excludes it from backups.

### Server address

`ApiConfig.baseUrl` — debug builds default to `http://<building computer's name>.local:8080/api/` on a real Android phone (baked in at build time; the emulator keeps `10.0.2.2`) and
`http://localhost:8080/api/` on the iOS Simulator; a real phone can be pointed at a computer on the same
Wi-Fi under Settings → Developer options. Release builds only talk HTTPS.

## Server

`server/` — Go 1.25, Echo v5, `database/sql` with the pgx driver. One package; one file per feature:

| File | Endpoints / job |
|---|---|
| `main.go` | Startup, middleware, routes, Juan's original routes |
| `auth.go`, `entra.go`, `roles.go` | Sign-in: Entra token validation or dev header; role checks; team (`/api/users`, role changes and their audit log) |
| `security.go` | Security headers, CORS, rate limit, body size limits |
| `api.go`, `user.go` | `/api/me`, `/api/users`, shifts |
| `products.go`, `stock.go` | Products, barcode lookup, cart, orders, approval, low stock, restocks |
| `areas.go`, `tasks.go` | Areas, audits, checklists, task photos |
| `keys.go`, `nfc.go`, `history.go` | Key sets, check-out/return, NFC tags, history, overdue |
| `reports.go` | Problem reports per area: list, create, resolve |
| `chat.go` | Conversations, messages, images, read receipts |
| `notify.go`, `fcm.go` | Notification inbox, reminder jobs, optional FCM push |
| `dashboard.go` | Manager dashboard figures |
| `ops.go` | Idempotent writes (`Idempotency-Key`); shift, cart, order and key handlers, shift clock-in/out |
| `healthcheck.go` | `/api/health` and the `-healthcheck` flag used by Docker |

All app routes are under `/api` and need a signed-in user; see [API contract](../backlog/API_CONTRACT.md).
New users who sign in with Entra get the role `Pending`; every `/api` route except `/api/health` answers
403 until a manager gives them a role. `Inactive` (a deactivated account) is refused the same way.

Newer endpoint groups:
- **Team** (managers): `GET /api/users`, `PUT /api/users/:id/role`, `GET /api/users/role-changes`.
- **Problem reports**: `GET`/`POST /api/areas/:id/reports`, `POST /api/reports/:id/resolve` (managers).
- **Clock-in**: `POST /api/shifts/:id/clock-in` and `/clock-out`, only for the person on the shift.
- **Task assignment** (managers): `PUT /api/tasks/:taskId/assignee`.

Background jobs: `startJobs` calls `runJobs` (`notify.go`) every minute. It sends a reminder 30 minutes
before a shift, flags overdue key sets (the holder's shift has ended, or 12 hours after check-out), and
checks for missed tasks: when an area's last shift of the day has ended with unticked checklist tasks, the
worker and the managers are told once (`shifts.missed_checked_at`). Notifications are stored in `notifications` and
pushed with FCM when Firebase is configured; the app also polls `/api/notifications` every 30 seconds while
open.

Configuration is environment variables only — see [server/README.md](../server/README.md).

## Database

`database/init.sql` creates the `facility_management` database: Juan's original tables plus the tables and
columns the app needed (shifts, cart and orders, audits, key check-outs, checklists, notifications, chat,
idempotency records, …). Juan's tables are only added to, never renamed or dropped; every addition is listed
in [DATABASE_CHANGES.md](../backlog/DATABASE_CHANGES.md).

`init.sql` only runs by itself on an empty volume. To bring an existing database up to date, the `migrate`
service in `docker-compose.yml` re-runs the app additions block of `init.sql` on every `docker compose up`.
It runs after the database is healthy, and the server waits until it has finished without errors. The block
is safe to repeat, but it also re-inserts the demo seed rows if they are missing.

## Key decisions

- **One Kotlin code base for UI and logic.** Both platforms share screens and ViewModels; only hardware
  access (NFC, camera, notifications) and sign-in are platform code.
- **Server-side permissions.** The app hides buttons, but every rule (manager-only actions, own ticks only,
  approval for workers' orders) is checked by the server.
- **Offline writes are queued, not merged.** Only actions that make sense on site work offline; they are
  replayed in order with idempotency keys and a refused one is reported to the user.
- **Polling instead of websockets.** Chat and notifications poll; simple to host, enough for team sizes.
- **No secrets in code.** Server settings come from the environment; the app has no keys.
