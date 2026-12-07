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
- The server finds the user by `oid` or by email (`resolveUser` in `server/auth.go`). The email comes from
  the token's `preferred_username`, or `email` or `upn` if that is empty. If no row has the `oid`, a row
  with the same email is used, and its `oid` is filled in if it was empty. A row that already has a
  different `oid` is still matched by email. New people start as **Pending** and get no access until a
  manager gives them a role.
- **Dev mode** (`AUTH_MODE=dev`, the default) trusts an `X-Dev-User` header and checks no token. It is
  for a developer's own machine only. A server that others can reach must run with `AUTH_MODE=entra`.
- Docker binds the server to `127.0.0.1` unless `BIND_ADDR` is set. `BIND_ADDR=0.0.0.0` is for testing
  on a phone on a trusted network only: in dev mode anyone on that network can act as any user.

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
- **Request size** – 1 MB for JSON, about 5 MB per photo upload (only JPEGs are accepted). There is no
  limit on how many photos are stored in total.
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
      Never set `BIND_ADDR=0.0.0.0` without TLS in front.
- [ ] Change the `appuser` password created by `database/init.sql` (it is in git) and use a strong
      `POSTGRES_PASSWORD` in `.env`.
- [ ] Don't expose PostgreSQL to the internet.
- [ ] Juan's original routes still send raw database errors (`c.String(500, err.Error())`); switch them to
      `internalError`.
- [ ] Never commit `.env`, `google-services.json`, Firebase service-account files or signing keys.
- [ ] Set `TZ=Europe/Helsinki` on the server and database containers. Both run in UTC now, so shift
      reminders and missed-task checks come 2–3 hours late. Not configured yet.
- [ ] Sign-in by email: an Entra sign-in whose `oid` is unknown is matched to an existing user by email,
      even if that user is already linked to another `oid`. The email is taken from `preferred_username`
      first, and that claim is not guaranteed to be verified. If the tenant ever issues a token with an
      email the person doesn't own, they get that user's account and role. Match by `oid` only once a
      user is linked, and use a verified email claim for the first link.
- [ ] Automated database backups (scheduled `pg_dump` and a tested restore). None exist yet.
- [ ] A limit on photo storage (per user or in total). Only the size of each upload is limited now.
- [ ] A time window for clock-in. A worker can clock in to their shift at any time, on any day.

## Reporting a problem

Tell the team privately (not in a public issue) and include how to reproduce it.
