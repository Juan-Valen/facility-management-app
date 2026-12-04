# SERVER

Go (Echo v5) REST API for the WeClean app. The app's endpoints live under `/api/` and follow
[`backlog/API_CONTRACT.md`](../backlog/API_CONTRACT.md). Juan's original routes (`POST /areas`, …) are kept.

## Run locally (Homebrew PostgreSQL, no Docker)

```bash
brew services start postgresql@16
# first time: create the database from the schema (creates appuser + facility_management)
psql -d postgres -f database/init.sql
# existing database: apply only the app additions (safe to run again)
sed -n '/^-- >>> WECLEAN APP ADDITIONS/,$p' database/init.sql | psql -d facility_management

cd server
export DATABASE_URL="postgres://localhost:5432/facility_management?sslmode=disable"
go run .
curl localhost:8080/api/health
```

## Run with Docker

`docker compose up --build` from the repository root starts PostgreSQL + this server
(`server/Dockerfile`, `docker-compose.yml`). See `backlog/DEPLOYMENT.md` for `.env`, HTTPS and the
production checklist. `weclean-server -healthcheck` is the container health probe.

## Configuration (environment variables)

| Variable | Default | Meaning |
|---|---|---|
| `DATABASE_URL` | `postgres://localhost:5432/facility_management?sslmode=disable` | PostgreSQL connection |
| `PORT` | `8080` | HTTP port |
| `AUTH_MODE` | `dev` | `dev`: trust the `X-Dev-User: <email>` header (local only!). `entra`: validate Microsoft Entra tokens |
| `DEV_USER_EMAIL` | `john.doe@example.com` | Dev mode user when the header is missing |
| `DEV_DEFAULT_ROLE` | `Manager` | Role for users that dev mode creates on first sight |
| `FCM_PROJECT_ID` | – | Firebase project id; with `FCM_CREDENTIALS_FILE` turns on push (FCM HTTP v1) |
| `FCM_CREDENTIALS_FILE` | – | Path to the Firebase service-account JSON (**never commit it**). Without these two, notifications are only in the in-app inbox |

In dev mode, debug builds of the app send the signed-in email as `X-Dev-User` (never a token over HTTP).

## Tests

```bash
createdb weclean_test   # once
TEST_DATABASE_URL="postgres://localhost:5432/weclean_test?sslmode=disable" go test ./...
```

Handler tests rebuild `weclean_test` from `database/init.sql` for every test. Without `TEST_DATABASE_URL`
they are skipped and only the pure unit tests run. `scripts/check.sh` runs all checks (Go + app).
