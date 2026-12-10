# Work summary (parts 1–20)

Branch `Tanvir-Extra-Features-All-fixed`, one commit per part for parts 0–14; parts 15–20 and the fixes around
them are in one commit. The branch is pushed. `local.properties`, keys, tokens, `google-services.json` and
service-account files are not in git.

## Checks

`scripts/check.sh` runs every check:

- Go server: `go vet`, `go build`, `go test` (handler tests against a real Postgres)
- `:sharedLogic:allTests`, `:sharedUI:allTests` (JVM host + iOS simulator)
- `:androidApp:assembleDebug`
- `:sharedUI:compileKotlinIosSimulatorArm64`

Last manual check: the debug app on the Android emulator against the local server (dev auth). Data loads
from Postgres, and an add-to-cart tap wrote its row to `cart_items` (the test row was removed afterwards).

## What each part did

| # | Part | Commit | Notes |
|---|---|---|---|
| 0 | Server `/api` for the app | `d81f8a7` | env config, seed data |
| 1 | NFC key rings | `cd0a71b` | scan / look up / check out / return / verify / register tags. Android reader mode; iOS CoreNFC (see Apple below) |
| 2 | Chat end-to-end | `1940c78` (+ fix `c4e1814`) | server chat, photos, read receipts, polling |
| 3 | Settings + dark mode | `1676abb` | theme, account, server status, debug-only developer options |
| 4 | Missing DB tables | `d9e6088` | shifts, cart/orders, audits, key checkouts |
| 5 | Roles | `9c2315d` | manager vs cleaner, checked on the server, permissions sent to the app |
| 6 | Task checklists | `1d10af0` | per area, photo proof, manager edits |
| 7 | Notifications | `f838610` | server inbox + jobs, local notifications on both platforms, FCM scaffold |
| 8 | Offline mode | `fa888fe` | cached reads, outbox with client ids / Idempotency-Key, offline banner |
| 9 | Stock alerts & reorder | `077aeee` | per-product minimum, low-stock list, suggested order, delivery received |
| 10 | Key history | `2757a0b` | per-key check-out log, overdue flag, Keys tab badge |
| 11 | Manager dashboard | `8c449b6` | tasks, supply usage, keys, low stock; charts + table view |
| 12 | Finnish + English, a11y | `39fce8c` | ~400 strings in `composeResources/values` + `values-fi` (follows the system/app language). ViewModels emit `UiText`. Localized dates and weekdays. 48 dp targets. Tests check key/placeholder parity and that no English is hard-coded in screens. Checked on the emulator in Finnish |
| 13 | Quality | `441ed6b` | GitHub Actions (Go + Postgres service, shared tests + Android build, iOS on macOS). Crashlytics scaffold behind the Firebase flag. `server/Dockerfile` + `docker-compose.yml`. `backlog/DEPLOYMENT.md` |
| 14 | Security | `7b18492` | Entra/MSAL JWT validation (JWKS, signature, issuer, tenant, audience, expiry, scope). Role checks incl. legacy routes. Rate limit, 1 MB / 5 MB body limits, CORS off unless listed, security headers. HTTPS-only release config, no backups of app data. Tests for all of it |
| 15 | New sign-ins wait for approval | `b1a5058` | new Entra users start as `Pending`; every `/api` route answers 403 until a manager gives them a role |
| 16 | Task assignment | `b1a5058` | managers assign a checklist task to a person (`area_tasks.assigned_to`); the person gets a notification. Checklist tasks can also be renamed and reordered (⋮ menu) |
| 17 | Team management | `b1a5058` | Team screen: approve Pending people, change roles, deactivate (`Inactive`, history kept). Every change goes to `role_changes`; the person gets a notification |
| 18 | Missed-tasks alert | `b1a5058` | when an area's last shift of the day ends with unticked tasks, the worker and the managers are notified once (`shifts.missed_checked_at`) |
| 19 | Problem reports | `b1a5058` | anyone reports a problem in an area with an optional photo; managers are notified and resolve it (`issue_reports`) |
| 20 | Clock in/out | `b1a5058` | workers clock in and out of their own shift (`shifts.clocked_in_at`, `clocked_out_at`) |

Also in `b1a5058`:

- Shifts: managers edit a shift and can repeat a new one weekly for up to 12 weeks. A shift that overlaps
  another shift of the same person is refused (409).
- Dashboard: each area's checklist progress today and tasks done per person this week.
- Offline: tap the offline banner to sync queued changes now.
- New app icon on Android and iOS.

`a3a7505` adds a `migrate` service to `docker-compose.yml`. It re-runs the app additions of
`database/init.sql` before the server starts, so `docker compose up` brings an existing database up to date.
The additions are safe to run again.

Every DB change is in `backlog/DATABASE_CHANGES.md`; every endpoint in `backlog/API_CONTRACT.md`;
server settings in `server/README.md`; deployment in `backlog/DEPLOYMENT.md`.

## Juan: please review

1. **`backlog/DATABASE_CHANGES.md`**, especially rows marked **⚠ review**. Only tables and columns were
   added; nothing of yours was renamed or dropped. Key points:
   - `products.stock` is central stock, separate from `areas_supplies.quantity`.
   - `sets.nfc_uid`: the tag goes on the key *set*.
   - One worker per `shifts` row.
   - `products.min_stock` and the restock tables.
2. **Your legacy routes** (`main.go`): their handlers are unchanged, but they now need a known role, and
   `/emails`, `/userId` and `/newUser` are manager-only. They still send raw SQL errors to the client
   (`c.String(500, err.Error())`). Worth changing to `internalError` when you next touch them.
3. **`database/init.sql`** creates `appuser` with a password that is in git. Change it before any real
   deployment.
4. **Entra sign-in** (`server/entra.go`): set `AUTH_MODE=entra`, `ENTRA_TENANT_ID` and `ENTRA_AUDIENCE`
   (the API app's client id and/or `api://…` URI). Optionally set `ENTRA_REQUIRED_SCOPE` (e.g.
   `access_as_user`).
   - The first sign-in links a user by email, then by `oid`. New people start as `Pending` until a manager
     approves them on the Team screen.
   - It is tested with locally signed tokens, **not yet against a real tenant**. Please try one real token
     from the app.
5. **Rate limit**: 20 req/s, bursts of 60 per IP. A whole site behind one office IP shares that, so raise
   `RATE_LIMIT_*` if you see 429s. Set `TRUST_PROXY=true` behind a reverse proxy.

## Blocked: scaffolded, needs an account or a person

| Needs | What's ready | What's left |
|---|---|---|
| **Paid Apple Developer account** | iOS NFC code (CoreNFC); `iosApp/iosApp/NFC.entitlements.example` | Add the NFC Tag Reading capability and sign with it. Until then iOS falls back to the Shortcuts automation (`weclean://nfc?tag=`) or typing the tag |
| Paid Apple account | Notification code on iOS (local notifications work now) | APNs push, TestFlight / App Store distribution |
| **Firebase project** | FCM push (Android + server sender) and Crashlytics, both off without `google-services.json`. The configured build was checked with a placeholder file (deleted) | Create the project, add `androidApp/google-services.json`. For server push, set `FCM_PROJECT_ID` + `FCM_CREDENTIALS_FILE`. iOS Firebase needs the SDK added in Xcode (not done yet) |
| **Hosting** | Dockerfile, compose, health probe, deploy checklist | Pick a host, put HTTPS in front, set `AUTH_MODE=entra`. The Docker stack is tested locally (Colima): containers healthy, schema + seed data loaded, `migrate` updates an existing database, health/role checks pass |

## Smaller notes

- Server notification texts (key overdue, low stock, …) are still English; the app UI is bilingual.
- iOS `Info.plist` keeps `NSAllowsLocalNetworking` for the Simulator dev server. Release builds never use
  HTTP anyway (`ApiConfig.allowLocalHttp` is debug-only and tokens are only sent over HTTPS).
