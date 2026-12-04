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
| `ENTRA_TENANT_ID` | – | `AUTH_MODE=entra`: the directory (tenant) GUID. Tokens from other tenants are refused |
| `ENTRA_AUDIENCE` | – | `AUTH_MODE=entra`: accepted `aud` values, comma-separated: the API app's client id (v2 tokens) and/or its `api://…` App ID URI (v1 tokens) |
| `ENTRA_CIAM_DOMAIN` | – | Entra External ID (CIAM) tenant, which is what the app signs in with: the `ciamlogin.com` subdomain, e.g. `sivus`. Signing keys are then read from `<domain>.ciamlogin.com`; the issuer `https://<tenant>.ciamlogin.com/<tenant>/v2.0` is accepted |
| `ENTRA_REQUIRED_SCOPE` | – | Optional: delegated scope the token must carry in `scp`, e.g. `access_as_user` |
| `CORS_ALLOWED_ORIGINS` | – | Exact `https://` web origins allowed by CORS, comma-separated. Empty = no CORS (the mobile apps don't need it) |
| `RATE_LIMIT_RPS` / `RATE_LIMIT_BURST` | `20` / `60` | Requests per second (and burst) per client IP; `RATE_LIMIT_RPS=0` turns it off. Many phones behind one office IP share it: raise it if you see 429s |
| `TRUST_PROXY` | `false` | `true` behind your own reverse proxy: take the client IP from `X-Forwarded-For` (otherwise everyone shares the proxy's limit). Never `true` without a proxy, or clients can fake their IP |

The server refuses to start with `AUTH_MODE=entra` but no tenant/audience, an unknown `AUTH_MODE`, or a
`*`/plain-HTTP CORS origin. Request bodies are capped at 1 MB (JSON) and 5 MB (photos).

In dev mode, debug builds of the app send the signed-in email as `X-Dev-User` (never a token over HTTP).

### Entra sign-in (part 14)

Token checks live in `entra.go` (standard library only): RS256 signature against the tenant's published
keys (`/discovery/v2.0/keys`, cached 24 h, refetched on an unknown `kid` at most once a minute), issuer
(`login.microsoftonline.com/<tenant>/v2.0`, `sts.windows.net/<tenant>/`, or for External ID `<tenant>.ciamlogin.com/<tenant>/v2.0`), `tid`, `aud`, `exp`/`nbf`
(2 min skew), optional `scp`, and an `oid` GUID. A first sign-in links the token's `oid` to the users row
with the same email; after that the `oid` decides. New people start as `Worker`. Tokens are never logged.

## Tests

```bash
createdb weclean_test   # once
TEST_DATABASE_URL="postgres://localhost:5432/weclean_test?sslmode=disable" go test ./...
```

Handler tests rebuild `weclean_test` from `database/init.sql` for every test. Without `TEST_DATABASE_URL`
they are skipped and only the pure unit tests run. `scripts/check.sh` runs all checks (Go + app).
