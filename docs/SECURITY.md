# Security

How WeClean protects accounts and data, and what must be set before a real deployment.

## Sign-in

- People sign in with **Microsoft Entra External ID** (email and password, with a one-time code when the
  tenant asks for one) through MSAL in the Android and iOS apps. The app never sees or stores the password.
- MSAL keeps the tokens in the platform's protected storage and refreshes them. The app sends the access
  token as `Authorization: Bearer …`, and only over HTTPS in release builds.
- The server (`AUTH_MODE=entra`, `server/entra.go`) accepts a token only if:
  - it is an RS256 token signed by one of the tenant's published keys (fetched from the tenant's key
    endpoint, cached, refetched at most once per throttle window when an unknown key id appears),
  - the issuer is the configured tenant (workforce or External ID `ciamlogin.com`), and `tid` matches,
  - the audience is one of `ENTRA_AUDIENCE`,
  - it has not expired and is already valid (2 minutes of clock skew),
  - it carries the scope `ENTRA_REQUIRED_SCOPE` if one is set,
  - it has an `oid` (the person's id).
- The first sign-in links the `oid` to the user with the same email; after that the `oid` decides. New
  people start as **Worker**.
- **Dev mode** (`AUTH_MODE=dev`, the default) trusts an `X-Dev-User` header and checks no token. It is
  for a developer's own machine only. A server that others can reach must run with `AUTH_MODE=entra`.

## Permissions

Roles are **Manager**, **Supervisor** and **Worker**. Every request is checked on the server
(`server/roles.go`); the app only hides buttons.

| Only managers and supervisors | Rules for everyone |
|---|---|
| Plan and delete shifts, approve or reject orders, add products, change minimum stock, receive deliveries, register NFC tags, add/remove checklist tasks, dashboard, user list and roles | Workers' orders wait for approval; you can undo only your own checklist ticks; you see only your own cart, orders and chats; photos are served only to people allowed to see them |

Juan's original routes also need a known user now, and `/emails`, `/userId` and `/newUser` are
manager-only.

## Protecting the server

`server/security.go` and `server/config.go`:

- **Rate limit** – 20 requests per second per IP, bursts of 60 (`RATE_LIMIT_RPS`, `RATE_LIMIT_BURST`).
  Behind your own reverse proxy set `TRUST_PROXY=true` so the real client IP is used.
- **Request size** – 1 MB for JSON, about 5 MB for photo uploads (only JPEGs are accepted).
- **Headers** – `nosniff`, `X-Frame-Options: DENY`, a `default-src 'none'` content security policy,
  `no-referrer`, and HSTS for a year when served over HTTPS.
- **CORS** – off unless exact `https://` origins are listed in `CORS_ALLOWED_ORIGINS`; `*` is refused.
- **Start-up checks** – the server refuses to start with an unknown auth mode, a missing tenant or
  audience in Entra mode, or a bad CORS origin.
- **Errors** – the app's endpoints return a generic message on server errors and log the detail on the
  server. Tokens are never logged.
- **SQL** – every query uses parameters; no SQL is built from user input.
- **Idempotency** – queued offline writes carry an `Idempotency-Key`, so a repeated request never
  checks out a key or places an order twice.

## Protecting data on the phone

- Android `allowBackup="false"` and data-extraction rules keep app data out of cloud backups and device
  transfers. On iOS the offline cache is in Application Support, which iCloud backups include (to do:
  mark it excluded from backup).
- The offline cache is kept apart per signed-in user, but it is not deleted on sign-out (to do).
- Release builds allow only HTTPS (Android network security config; iOS App Transport Security). Plain
  HTTP to `localhost`/the emulator exists only in debug builds.
- The app contains no secrets: the MSAL client id is public by design, and Firebase configuration is
  not in the repository.

## Before a real deployment

- [ ] `AUTH_MODE=entra` with `ENTRA_TENANT_ID`, `ENTRA_AUDIENCE` and, for External ID,
      `ENTRA_CIAM_DOMAIN`; try one real sign-in end to end.
- [ ] HTTPS in front of the server (reverse proxy or the host's TLS); the server itself listens on HTTP.
- [ ] Change the `appuser` password created by `database/init.sql` (it is in git) and use a strong
      `POSTGRES_PASSWORD` in `.env`.
- [ ] Don't expose PostgreSQL to the internet.
- [ ] Juan's original routes still send raw database errors (`c.String(500, err.Error())`); switch them to
      `internalError`.
- [ ] Never commit `.env`, `google-services.json`, Firebase service-account files or signing keys.

## Reporting a problem

Tell the team privately (not in a public issue) and include how to reproduce it.
