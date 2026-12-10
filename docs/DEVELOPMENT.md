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

Everyone makes their own `.env`. It is git-ignored; never commit it or send it to anyone. See
[Setting up `.env`](../README.md#setting-up-env) in the README.

The schema updates itself. On every `docker compose up` the `migrate` service re-applies the
`-- >>> WECLEAN APP ADDITIONS` part of `database/init.sql`, and the server starts only after it succeeds.
You don't need to run `psql` by hand. Note that this also puts back any missing demo seed rows and resets
the demo users' roles (john.doe is Manager, jane.smith is Supervisor).

`docker compose down` stops it; `docker compose down -v` also deletes the database, so the next start
loads all of `database/init.sql` again. On a Mac without Docker Desktop, see the Colima notes in
[DEPLOYMENT.md](../backlog/DEPLOYMENT.md).

**Without Docker** (Homebrew Postgres):

```bash
brew services start postgresql@16
psql -d postgres -f database/init.sql          # first time only
cd server && go run .                           # http://localhost:8080
```

Without Docker there is no `migrate` service. After `init.sql` changes, apply the app additions by hand
(see `server/README.md`, "existing database").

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
| Android phone | `http://<computer name>.local:8080/api/`, baked in by every debug build (macOS `scutil --get LocalHostName`, else `hostname` on Windows/Linux). Works on any Wi-Fi without rebuilding |
| Android emulator | `http://10.0.2.2:8080/api/` (the computer's localhost) |
| iOS Simulator | `http://localhost:8080/api/` |
| iPhone (Debug, built on a Mac) | `http://<Mac name>.local:8080/api/`, baked in the same way; the simulator uses `localhost` |
| Any phone, manual override | Settings → Developer options → Server address: the computer's IP plus `:8080`, e.g. `192.168.1.20:8080` |

**No server?** Settings → Developer options → **Demo data** runs the app on built-in sample data.

Developer options only exist in debug builds. Release builds use HTTPS only.

### Testing on a real phone

Docker binds the server to `127.0.0.1` by default, so a phone can't reach it. To open it up, uncomment
`BIND_ADDR=0.0.0.0` in `.env` and run `docker compose up -d` again. Then enter the computer's Wi-Fi IP
plus `:8080` under Settings → Developer options → Server address. An Android debug build needs no address:
it already points at the building computer's `name.local`, so changing Wi-Fi needs no rebuild. The phone and
computer must be on the same Wi-Fi or hotspot, and `BIND_ADDR=0.0.0.0` must be set in `.env` (Windows: allow port
8080 in the firewall). (`go run .` without Docker already
listens on every network interface.)

Only do this on a trusted network. In dev mode anyone who can reach the server can act as any user by
sending an `X-Dev-User` header.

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
cd server && TEST_DATABASE_URL='postgres://localhost:5432/weclean_test?sslmode=disable' go test -count=1 -p 1 ./...

# App: shared tests (JVM host + iOS simulator), Android build, iOS compile
cd applications/facilitymanagement
ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew --console=plain --continue \
  :sharedLogic:allTests :sharedUI:allTests :androidApp:assembleDebug :sharedUI:compileKotlinIosSimulatorArm64
```

`-count=1` stops Go from reusing cached results, and `-p 1` keeps the test packages from sharing the test
database at the same time. `--continue` runs every task even after one fails.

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

### Keep the repository out of iCloud

If the repository is in an iCloud-synced folder such as `~/Documents`, iCloud creates duplicate files in
`build/` named like `name 2.kt`. They break the Kotlin build, and the iOS app crashes with
"Resource with ID=... has more than one file". The fix is to move the repository outside iCloud
(for example `~/dev`). As a stopgap, delete the duplicates from the repository root:

```bash
find . -path '*/build/*' -name '* [0-9].*' -delete
```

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
