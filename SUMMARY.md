# Overnight work summary (CLAUDE_TASK.md parts 1–14)

Branch `Tanvir`, one commit per part, **nothing pushed**. Your own uncommitted files (root `README.md`,
launcher icons, Gradle wrapper, `project.pbxproj`, AppIcon, `docs/`, the `server/server` binary) were
left untouched and are not in any commit. `CLAUDE_TASK.md`, `local.properties`, keys, tokens,
`google-services.json` and service-account files were never committed.

## Checks

`scripts/check.sh` passes on the final commit:

- Go server: `go vet`, `go build`, `go test` (handler tests against a real Postgres)
- `:sharedLogic:allTests`, `:sharedUI:allTests` (JVM host + iOS simulator)
- `:androidApp:assembleDebug`
- `:sharedUI:compileKotlinIosSimulatorArm64`

Final run: the debug app on the Android emulator against the local server (dev auth). Data loads from
Postgres, and an add-to-cart tap wrote its row to `cart_items` (the test row was removed afterwards).

## What each part did

| # | Part | Commit | Notes |
|---|---|---|---|
| 0 | Server `/api` for the app | `37c3c6b` | env config, seed data |
| 1 | NFC key rings | `ede6dd8` | scan / look up / check out / return / verify / register tags. Android reader mode; iOS CoreNFC (see Apple below) |
| 2 | Chat end-to-end | `cd0e1b5` (+ fix `4d876b9`) | server chat, photos, read receipts, polling |
| 3 | Settings + dark mode | `efc96bd` | theme, account, server status, debug-only developer options |
| 4 | Missing DB tables | `d8d64cf` | shifts, cart/orders, audits, key checkouts |
| 5 | Roles | `0226618` | manager vs cleaner, checked on the server, permissions sent to the app |
| 6 | Task checklists | `10d4e69` | per area, photo proof, manager edits |
| 7 | Notifications | `9f6f760` | server inbox + jobs, local notifications on both platforms, FCM scaffold |
| 8 | Offline mode | `2f50d69` | cached reads, outbox with client ids / Idempotency-Key, offline banner |
| 9 | Stock alerts & reorder | `9118088` | per-product minimum, low-stock list, suggested order, delivery received |
| 10 | Key history | `8012d10` | per-key check-out log, overdue flag, Keys tab badge |
| 11 | Manager dashboard | `458a07e` | tasks, supply usage, keys, low stock; charts + table view |
| 12 | Finnish + English, a11y | `8bdb09d` | ~400 strings in `composeResources/values` + `values-fi` (follows the system/app language). ViewModels emit `UiText`. Localized dates and weekdays. 48 dp targets. Tests check key/placeholder parity and that no English is hard-coded in screens. Checked on the emulator in Finnish |
| 13 | Quality | `f4aceaa` | GitHub Actions (Go + Postgres service, shared tests + Android build, iOS on macOS). Crashlytics scaffold behind the Firebase flag. `server/Dockerfile` + `docker-compose.yml`. `backlog/DEPLOYMENT.md` |
| 14 | Security | `36bb652` | Entra/MSAL JWT validation (JWKS, signature, issuer, tenant, audience, expiry, scope). Role checks incl. legacy routes. Rate limit, 1 MB / 5 MB body limits, CORS off unless listed, security headers. HTTPS-only release config, no backups of app data. Tests for all of it |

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
   - The first sign-in links a user by email, then by `oid`. New people start as `Worker`.
   - It is tested with locally signed tokens, **not yet against a real tenant**. Please try one real token
     from the app.
5. **Rate limit**: 20 req/s, bursts of 60 per IP. A whole site behind one office IP shares that, so raise
   `RATE_LIMIT_*` if you see 429s. Set `TRUST_PROXY=true` behind a reverse proxy.

## Blocked: scaffolded, needs an account or a person

| Needs | What's ready | What's left |
|---|---|---|
| **Paid Apple Developer account** | iOS NFC code (CoreNFC); `iosApp/iosApp/NFC.entitlements.example` | Add the NFC Tag Reading capability and sign with it. Until then iOS falls back to the Shortcuts automation (`weclean://nfc?tag=`) or typing the tag |
| Paid Apple account | Notification code on iOS (local notifications work now) | APNs push, TestFlight / App Store distribution |
| **Firebase project** | FCM push (Android + server sender) and Crashlytics, both off without `google-services.json`. The configured build was checked with a placeholder file (deleted) | Create the project, add `androidApp/google-services.json`. For server push, set `FCM_PROJECT_ID` + `FCM_CREDENTIALS_FILE`. iOS Firebase needs the SDK added in Xcode (not done: your `project.pbxproj` has local changes) |
| **Hosting** | Dockerfile, compose, health probe, deploy checklist | Pick a host, put HTTPS in front, set `AUTH_MODE=entra`. **Docker isn't installed on this Mac**, so the image build is untested. The schema was checked on a fresh database the way the Postgres image runs it |
| CI | `.github/workflows/ci.yml` | Runs on push. It uses the **committed** Gradle wrapper (9.6.0); your local upgrade to 9.9.3 is uncommitted, so commit it if you want CI on it |

## Smaller notes

- Server notification texts (key overdue, low stock, …) are still English; the app UI is bilingual.
- iOS `Info.plist` keeps `NSAllowsLocalNetworking` for the Simulator dev server. Release builds never use
  HTTP anyway (`ApiConfig.allowLocalHttp` is debug-only and tokens are only sent over HTTPS).
- The emulator's app language was set to Finnish for the check and then reset to the system default.
