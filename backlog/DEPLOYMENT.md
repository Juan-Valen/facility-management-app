# Deploying WeClean (part 13)

Nothing is deployed and no accounts were created; this page describes what is ready and the steps left
for whoever owns the hosting, Firebase and Apple accounts.

## What is in the repository

| File | What it does |
|---|---|
| `server/Dockerfile` | Builds the Go API into a small distroless image (no shell, runs as `nonroot`). `HEALTHCHECK` runs `/weclean-server -healthcheck`, which calls `/api/health` (that also pings the database). |
| `docker-compose.yml` | PostgreSQL 16 + the server. The database is created from `database/init.sql` the first time the volume is empty. Ports are bound to `127.0.0.1`. |
| `.env.example` | The variables compose reads. Copy to `.env` (git-ignored) and fill in. |
| `.github/workflows/ci.yml` | CI on every push/PR: Go vet/build/test against a Postgres service container, shared KMP tests + Android debug build (Ubuntu), iOS compile + iOS simulator tests (macOS runner). Needs no secrets. |

## Run the stack locally with Docker

```sh
cp .env.example .env          # set POSTGRES_PASSWORD
docker compose up --build
curl http://127.0.0.1:8080/api/health        # {"status":"ok"}
curl -H 'X-Dev-User: john.doe@example.com' http://127.0.0.1:8080/api/me   # dev mode only
```

`init.sql` runs only on an empty volume. For an existing database apply just the app additions, as in
`server/README.md` ("existing database"). To start from scratch: `docker compose down -v` (deletes the data).

Docker was not installed on the machine this was written on, so the image build itself is untested; the
schema was checked by applying `init.sql` to a brand-new database the same way the Postgres image does.

## Production checklist

1. **HTTPS only.** Put a TLS-terminating reverse proxy (Caddy, nginx, a cloud load balancer) in front of
   port 8080 and do not expose 8080 itself. Release builds of the app refuse plain `http://` server
   addresses (only debug builds may use the local dev server).
2. **Sign-in.** Set `AUTH_MODE=entra` and the `ENTRA_*` variables (see `server/README.md`). Never run
   `AUTH_MODE=dev` on a reachable server: it trusts a header anyone can send.
3. **Database password.** Use a strong `POSTGRES_PASSWORD`. Note for Juan: `database/init.sql` creates
   `appuser` with a password that is in git; change it (or drop that role) on any real server.
4. **CORS.** The mobile apps need no CORS. Only set `CORS_ALLOWED_ORIGINS` if a web front end is added.
   Behind the reverse proxy set `TRUST_PROXY=true` so rate limits are per phone, not per proxy; raise
   `RATE_LIMIT_RPS`/`RATE_LIMIT_BURST` if a whole site works from one public IP.
5. **Backups.** Back up the `db-data` volume (`pg_dump`) on a schedule.
6. **Push (optional).** Create a Firebase project, download the service-account JSON to the server
   (outside git), mount it read-only into the container and set `FCM_PROJECT_ID` + `FCM_CREDENTIALS_FILE`.

## Firebase: push + Crashlytics (Android)

Both are scaffolded and switch on only when `applications/facilitymanagement/androidApp/google-services.json`
exists at build time (`BuildConfig.FIREBASE_CONFIGURED`). That file is git-ignored.

- **Push:** the app registers its FCM token with `POST /api/devices` after sign-in.
- **Crashlytics:** the Crashlytics Gradle plugin and SDK are added; collection is off in the manifest and
  `CrashReporting.start` turns it on only in **release** builds with Firebase configured. Fatal crashes are
  reported automatically; failures in the background loops (notification poll, offline sync) are reported
  as non-fatal through the shared `Crash.reporter` hook. No user id, tokens or message text are sent.
  The configured build was checked with a placeholder `google-services.json` (deleted afterwards).

Steps: create the Firebase project → add the Android app `fi.metropolia.facilitymanagement` → download
`google-services.json` into `androidApp/` → build a release → enable Crashlytics in the Firebase console.

## iOS

- Crashlytics/FCM on iOS need the Firebase iOS SDK added to the Xcode project (Swift Package Manager) and
  `GoogleService-Info.plist`; not done, because the project file has local changes and Firebase isn't set up.
  The shared `Crash.reporter` hook is where an iOS reporter would plug in.
- NFC in a store/TestFlight build, push (APNs) and distribution need a **paid Apple Developer account**.

## CI notes

- CI uses the committed Gradle wrapper (currently 9.6.0). A local wrapper upgrade must be committed for
  CI to use it.
- The macOS job is the slowest (Kotlin/Native); its `~/.konan` cache is keyed on `libs.versions.toml`.
