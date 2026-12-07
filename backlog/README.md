# Team backlog and handoff

The app talks to the Go server in `server/`, which stores everything in PostgreSQL (`database/init.sql`).
Run both with `docker compose up --build -d`; the `migrate` service updates the database schema on every
start. Debug builds can also run on built-in demo data (Settings → Developer options). Use
[API_CONTRACT.md](API_CONTRACT.md) as the source of truth for endpoints, payloads and status codes, and
[DATABASE_CHANGES.md](DATABASE_CHANGES.md) for the tables the app added.

## Done

- [x] Server endpoints for the app, including sign-in (Entra or dev), roles and per-user cart/order data.
- [x] Database schema, seed data and local setup (see the root [README](../README.md)).
- [x] Login UI and session lifecycle. New sign-ins wait as Pending until a manager approves them.
- [x] NFC key sets on Android and iOS, and camera barcode scanning with manual entry as a fallback.
- [x] Checklists: rename, reorder, assign tasks; problem reports; missed-tasks alert.
- [x] Shifts: plan, edit, repeat weekly, overlap check, clock in/out.
- [x] Team management: approve, change roles, deactivate; every change is logged.

## Priority 0 — Backend and integration

**Owner: Juan (backend/database); coordinate client integration with Tanvir.**

- [ ] Review `DATABASE_CHANGES.md`, especially the rows marked **⚠ review**.
- [ ] Try one real Entra token from the app (`AUTH_MODE=entra`); so far it is tested with locally signed tokens.
- [ ] Change the `appuser` password in `database/init.sql` before any real deployment.
- [ ] Switch the original routes in `main.go` from raw SQL errors to `internalError`.
- [ ] Test all screens against the server, including error states, on the Android emulator and iOS simulator.

**Acceptance:** Android emulator and iOS simulator can sign in, load their data, perform the supported actions, and show useful errors when the service rejects a request.

## Priority 1 — Device features and accounts

- [ ] Verify NFC and camera scanning on physical devices. Emulator/simulator support alone is not acceptance.
- [ ] iOS NFC needs a paid Apple Developer account (NFC Tag Reading capability).
- [ ] Push and crash reporting need a Firebase project (`google-services.json`); see [DEPLOYMENT.md](DEPLOYMENT.md).
- [ ] Pick a host and put HTTPS in front of the server; see [DEPLOYMENT.md](DEPLOYMENT.md).

## Priority 2 — Product and UX follow-up

Confirm these are in the agreed project scope before starting:

- [ ] Server notification texts are English only; the app itself is English and Finnish.
- [ ] Product image loading and empty/error states.
- [ ] Review whether the unused KMP template `Greeting` class should be removed.

## Team coordination

- Backend/database review and Entra testing are assigned to Juan.
- Tanvir coordinates client integration and contract fixes.
- No task is assigned to Quang Minh in the checked-in docs. The team should assign a specific deliverable and acceptance criteria.
- Update this checklist as work starts/completes; include the owner and how the work was verified.
