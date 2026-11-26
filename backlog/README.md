# Team backlog and handoff

The client currently runs against an in-memory mock repository. The backend is not included in this repository. Use [API_CONTRACT.md](API_CONTRACT.md) as the source of truth for backend endpoints, payloads, status codes, and the proposed schema.

## Priority 0 — Backend and integration

**Owner recorded in the API contract: Juan (backend/database); coordinate client integration with Tanvir.**

- [ ] Implement the endpoints in API_CONTRACT.md, including authentication and per-user cart/order data.
- [ ] Add database migrations/schema, seed data, and local setup/run instructions.
- [ ] Provide development credentials and confirm the API base URL.
- [ ] Exercise the contract smoke checks and resolve any contract mismatches.
- [ ] Connect the login UI and session lifecycle; do not disable mock mode until the backend and client flow work end to end.
- [ ] Test all screens against the backend, including checkout stock updates, key check out/return, audit logging, and error states.

**Acceptance:** Android emulator and iOS simulator can sign in, load their data, perform the supported actions, and show useful errors when the service rejects a request.

## Priority 1 — Device features

- [ ] Implement NFC reading on Android and iOS; replace simulated key-ring verification and document required device permissions.
- [ ] Implement camera barcode scanning on Android and iOS; keep manual barcode entry as a fallback.
- [ ] Verify behavior on physical devices. Emulator/simulator support alone is not acceptance for camera/NFC.

## Priority 2 — Product and UX follow-up

Confirm these are in the agreed project scope before starting:

- [ ] Shift and area detail screens.
- [ ] Product image loading and empty/error states.
- [ ] Review whether the unused KMP template `Greeting` class should be removed.

## Team coordination

- The API contract assigns backend/database and login UI work to Juan.
- The client implementation is present in shared modules; Tanvir should coordinate integration and contract fixes.
- No task is assigned to Quang Minh in the checked-in docs. The team should assign a specific deliverable and acceptance criteria.
- Update this checklist as work starts/completes; include the owner and how the work was verified.
