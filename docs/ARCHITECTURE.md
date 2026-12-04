# Architecture

WeClean has three parts: a Kotlin Multiplatform mobile app, a Go REST server and a PostgreSQL database.

```
 ┌──────────── Android / iOS app ─────────────┐        ┌──── Go server (Echo) ────┐      ┌─ PostgreSQL 16 ─┐
 │ Compose screens  ←  ViewModels (StateFlow) │ HTTPS  │ auth (Entra JWT / dev)   │ SQL  │ Juan's schema   │
 │          ↓                                 │ JSON   │ role checks, rate limit  │ ───→ │ + tables added  │
 │ WeCleanRepository                          │ ─────→ │ handlers  /api/...       │      │ by the app      │
 │   OfflineRepository (cache + outbox)       │        │ jobs (every minute):     │      └─────────────────┘
 │   BackendRepository (errors → messages)    │        │  shift reminders,        │
 │   Retrofit (Android) / Ktor (iOS)          │        │  overdue keys            │──→ FCM push (optional)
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

The offline cache is stored as JSON files per signed-in user (`weclean-offline` in app storage). Android
excludes it from backups.

### Server address

`ApiConfig.baseUrl` — debug builds default to `http://10.0.2.2:8080/api/` on the Android emulator and
`http://localhost:8080/api/` on the iOS Simulator; a real phone can be pointed at a computer on the same
Wi-Fi under Settings → Developer options. Release builds only talk HTTPS.

## Server

`server/` — Go 1.25, Echo v5, `database/sql` with the pgx driver. One package; one file per feature:

| File | Endpoints / job |
|---|---|
| `main.go` | Startup, middleware, routes, Juan's original routes |
| `auth.go`, `entra.go`, `roles.go` | Sign-in: Entra token validation or dev header; role checks |
| `security.go` | Security headers, CORS, rate limit, body size limits |
| `api.go`, `user.go` | `/api/me`, `/api/users`, shifts |
| `products.go`, `stock.go` | Products, barcode lookup, cart, orders, approval, low stock, restocks |
| `areas.go`, `tasks.go` | Areas, audits, checklists, task photos |
| `keys.go`, `nfc.go`, `history.go` | Key sets, check-out/return, NFC tags, history, overdue |
| `chat.go` | Conversations, messages, images, read receipts |
| `notify.go`, `fcm.go` | Notification inbox, reminder jobs, optional FCM push |
| `dashboard.go` | Manager dashboard figures |
| `ops.go` | Idempotent writes (`Idempotency-Key`) |
| `healthcheck.go` | `/api/health` and the `-healthcheck` flag used by Docker |

All app routes are under `/api` and need a signed-in user; see [API contract](../backlog/API_CONTRACT.md).
A background loop runs every minute: a reminder 30 minutes before a shift, and overdue key sets (the
holder's shift has ended, or 12 hours after check-out). Notifications are stored in `notifications` and
pushed with FCM when Firebase is configured; the app also polls `/api/notifications` every 30 seconds while
open.

Configuration is environment variables only — see [server/README.md](../server/README.md).

## Database

`database/init.sql` creates the `facility_management` database: Juan's original tables plus the tables and
columns the app needed (shifts, cart and orders, audits, key check-outs, checklists, notifications, chat,
idempotency records, …). Juan's tables are only added to, never renamed or dropped; every addition is listed
in [DATABASE_CHANGES.md](../backlog/DATABASE_CHANGES.md).

## Key decisions

- **One Kotlin code base for UI and logic.** Both platforms share screens and ViewModels; only hardware
  access (NFC, camera, notifications) and sign-in are platform code.
- **Server-side permissions.** The app hides buttons, but every rule (manager-only actions, own ticks only,
  approval for workers' orders) is checked by the server.
- **Offline writes are queued, not merged.** Only actions that make sense on site work offline; they are
  replayed in order with idempotency keys and a refused one is reported to the user.
- **Polling instead of websockets.** Chat and notifications poll; simple to host, enough for team sizes.
- **No secrets in code.** Server settings come from the environment; the app has no keys.
