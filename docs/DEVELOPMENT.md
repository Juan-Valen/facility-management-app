# Developer guide

## Tools

| For | Install |
|---|---|
| App | JDK 21, Android Studio with the Kotlin Multiplatform plugin, an Android emulator or phone |
| iOS app | A Mac with Xcode (the Simulator is enough; NFC on a real iPhone needs a paid Apple account) |
| Server | Go 1.25 and PostgreSQL 16 (`brew install go postgresql@16`), or Docker |

## 1. Start the server

**With Docker** (server + database, from the repository root):

```bash
cp .env.example .env          # choose a POSTGRES_PASSWORD; AUTH_MODE=dev for local work
docker compose up --build -d
curl http://127.0.0.1:8080/api/health
```

`docker compose down` stops it; `docker compose down -v` also deletes the database, so the next start
loads `database/init.sql` again. On a Mac without Docker Desktop, see the Colima notes in
[DEPLOYMENT.md](../backlog/DEPLOYMENT.md).

**Without Docker** (Homebrew Postgres):

```bash
brew services start postgresql@16
psql -d postgres -f database/init.sql          # first time only
cd server && go run .                           # http://localhost:8080
```

Both listen on port 8080, so run only one of them at a time.

### Dev sign-in

With `AUTH_MODE=dev` (the default) the server doesn't check tokens. Requests may name the user with the
`X-Dev-User: <email>` header; without it the server uses `DEV_USER_EMAIL` (`john.doe@example.com`, a
Manager). To try the app as a worker:

```bash
curl -H "X-Dev-User: worker@example.com" localhost:8080/api/me
```

New users created this way get `DEV_DEFAULT_ROLE` (Manager); change a role with `PUT /users/:id/role` as a
manager, or in the `users` table. **Never run dev mode on a server others can reach.**

## 2. Run the app

```bash
cd applications/facilitymanagement
./gradlew :androidApp:installDebug          # Android emulator or a connected phone
```

Or run the `androidApp` configuration in Android Studio. For iOS, open `iosApp/iosApp.xcodeproj` in Xcode
and run on a Simulator.

| Where the app runs | Server address it uses (debug) |
|---|---|
| Android emulator | `http://10.0.2.2:8080/api/` (the computer's localhost) |
| iOS Simulator | `http://localhost:8080/api/` |
| Real phone | Settings → Developer options → server address, e.g. `http://192.168.1.20:8080/api/` (same Wi-Fi). Use `go run .` for this: the Docker setup only listens on `127.0.0.1` |

**No server?** Settings → Developer options → **Demo data** runs the app on built-in sample data.

Developer options only exist in debug builds. Release builds use HTTPS only.

## 3. Tests and checks

Run everything before you push:

```bash
scripts/check.sh               # Go vet/build/tests, shared tests (JVM + iOS), Android build, iOS compile
scripts/check.sh --go-only     # just the server
```

Separately:

```bash
# Server (handler tests need a Postgres test database; they rebuild it from init.sql)
createdb weclean_test
cd server && TEST_DATABASE_URL="postgres://localhost:5432/weclean_test?sslmode=disable" go test ./...

# App
cd applications/facilitymanagement
./gradlew :sharedLogic:allTests :sharedUI:allTests   # JVM host + iOS simulator tests
./gradlew :androidApp:assembleDebug
```

What is tested:

- **Server:** every endpoint against a real database, role checks, token validation (signature, issuer,
  audience, expiry, scope, key rotation), rate and size limits, idempotent retries, notification jobs.
- **App:** ViewModels (with a fake repository), the offline cache and outbox, API requests and error
  mapping, date helpers, and that English and Finnish strings match (same keys and placeholders, no
  hard-coded English in screens).

### CI

GitHub Actions (`.github/workflows/ci.yml`) runs on every push and on pull requests into `main`:

| Job | Runs on | Does |
|---|---|---|
| `server` | Ubuntu + Postgres service | `go vet`, build, tests |
| `shared-and-android` | Ubuntu, JDK 21 | Shared tests, Android debug build |
| `ios` | macOS | iOS simulator tests, iOS compile |

CI uses the Gradle wrapper that is committed in the repository.

## 4. Adding a feature

A typical change goes through every layer:

1. **Database** – add tables or columns at the end of `database/init.sql` (after
   `-- >>> WECLEAN APP ADDITIONS`) and list them in `backlog/DATABASE_CHANGES.md`. Never rename or drop
   existing tables.
2. **Server** – a handler in the file for that feature, the route under `/api` in `main.go`, a role check
   if it isn't for everyone, and a test (`*_test.go`). Return errors with `internalError`, never raw SQL
   errors.
3. **API contract** – document the endpoint in `backlog/API_CONTRACT.md`.
4. **App data** – model in `data/Models.kt`, the call in `WeCleanApi`/`Endpoints` and
   `RetrofitRepository`, a method on `WeCleanRepository` (and `MockRepository`, `OfflineRepository`).
5. **App UI** – state and actions in the ViewModel, drawing in the Screen. Text goes into both
   `composeResources/values/strings.xml` and `values-fi/strings.xml`; the tests fail if one is missing.
   Use `WeColors` for colours so light and dark both work.
6. **Tests** – a ViewModel test with the fake repository.

### Conventions

- Screens don't call the repository; ViewModels do.
- Messages to the user are `UiText`, never plain strings, so they are translated.
- Buttons and tappable rows are at least 48 dp and have a content description.
- Don't log tokens or personal data.
- Never commit `.env`, `local.properties`, `google-services.json`, service-account files or keys.
