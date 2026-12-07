# WeClean REST API Contract

Contract between the WeClean app (KMP client) and the backend.
**Client:** Tanvir (done) · **Backend + DB:** Juan
Client code: `applications/facilitymanagement/sharedLogic/src/commonMain/kotlin/fi/metropolia/facilitymanagement/data/`

---

## 1. Connecting the app to the backend

**Current state (Dec 2026):** the app talks to Juan's Go server for **areas, products and keys** (`BackendRepository`).
Cart, orders, audits, key-ring checks and key checkout are kept on the device, and shifts and chat use demo data,
until the database has tables for them. Chat uses the server (`server/chat.go`).

Run it locally: start PostgreSQL with `database/init.sql`, then `cd server && export DATABASE_URL=… && go run .`
(see `server/README.md`). Debug builds reach it over plain HTTP at `10.0.2.2:8080` (Android emulator) or
`localhost:8080` (iOS Simulator); no token is sent over HTTP. `GET /api/health` tells the app the server is up.

| Step | Where | What |
|---|---|---|
| 1 | Backend | Serve the endpoints below under `/api/` on port `8080` |
| 2 | `data/remote/ApiConfig.kt` | `useMockData = false` |
| 3 | `androidMain/.../ApiConfig.android.kt` | Base URL for Android (default `http://10.0.2.2:8080/api/` = emulator → host PC) |
| 4 | `iosMain/.../ApiConfig.ios.kt` | Base URL for iOS (default `http://localhost:8080/api/`) |
| 5 | Real phone | Use the PC's LAN IP, e.g. `http://192.168.1.20:8080/api/` |

The base URL **must end with `/`**. Endpoint paths are relative (no leading `/`).

### Mobile authentication

For remote data, configure the HTTPS base URL and set `ApiConfig.apiScope` to the WeClean API delegated scope granted to the mobile app in Entra. The backend must validate the token signature, issuer, API audience and delegated permission.

Register the iOS bundle identifier and `msauth.<bundle-id>://auth` redirect URI in Sivus. Test sign-in, session restoration, sign-out and a protected API call with Xcode on a simulator or device.

### Client file map

| File | Role |
|---|---|
| `data/Models.kt` | Domain models = response DTOs (`Shift`, `Product`, `Cart`, `CartItem`, `OrderSummary`, `Area`, `KeyRing`, `AreaStats`, `KeyItem`) |
| `data/remote/Dtos.kt` | Request bodies (`LoginRequest`, `AddToCartRequest`, `SetQuantityRequest`, `NewShiftRequest`, `EditTaskRequest`, `AssignTaskRequest`, `NewReportRequest`, `RoleRequest`, …) |
| `data/Models.kt` (more) | `Dashboard` (`TaskStats`, `AreaProgress`, `NamedQuantity`), `ProblemReport`, `UserSummary`, `RoleChange` |
| `data/remote/ApiConfig.kt` | `ApiConfig` (base URL, mock switch, timeout) + `Endpoints` (all paths) |
| `data/remote/WeCleanApi.kt` | **iOS**: Ktor client, one function per endpoint, bearer token (`Session`) |
| `androidMain/.../remote/retrofit/WeCleanService.kt` | **Android**: Retrofit interface, one annotated function per endpoint |
| `androidMain/.../remote/retrofit/RetrofitClient.kt` | **Android**: OkHttp client + `AuthInterceptor` (same host check, HTTPS rule and bearer token as iOS) |
| `data/ChatModels.kt`, `data/repository/ChatRepository.kt` | Chat models + `ChatRepository` (Mock / Ktor `RemoteChatRepository` / Android `RetrofitChatRepository`) |
| `androidMain/.../repository/RetrofitRepository.kt` | **Android**: repository on top of Retrofit; HTTP errors become `ApiHttpException(code, body)` |
| `data/repository/WeCleanRepository.kt` | `RemoteRepository` (real API) / `MockRepository` (stateful demo backend, follows the same rules) / `ServiceLocator` |
| `sharedLogic/src/commonTest/.../WeCleanApiTest.kt` | API tests with Ktor `MockEngine` |

Stack: Android → Retrofit 3.0.0 + OkHttp 5.5.1 · iOS → Ktor 3.6.1 (Darwin) · kotlinx.serialization 1.13.0 · coroutines 1.11.0

---

## 2. Conventions

| Topic | Rule |
|---|---|
| Format | JSON, `Content-Type: application/json`, UTF-8 |
| Auth | `POST /auth/login` returns a token. All other requests send `Authorization: Bearer <token>` |
| Dates | `YYYY-MM-DD` (ISO 8601). Timestamps `YYYY-MM-DDTHH:mm:ssZ` |
| Enums | Case-sensitive strings, exactly as listed |
| IDs | Strings |
| Unknown fields | Ignored by the client, so extra fields are safe |
| Optional fields | May be omitted or `null` (marked `?`) |
| Timeout | 15 s connect / request |
| Errors | Non-2xx status + `{"message": "..."}`. The client shows a generic message |

### Status codes

| Code | When |
|---|---|
| 200 | OK (GET, actions) |
| 201 | Created (`POST /cart/checkout`, `POST /areas/{id}/audits`, `POST /shifts`, `POST /areas/{id}/reports`) |
| 400 | Invalid body / params |
| 401 | Missing or invalid token (always `{"message": "sign in required"}`; the reason is only in the server log) |
| 403 | Signed in, but the role can't do this |
| 404 | Resource not found (e.g. unknown barcode) |
| 409 | Conflict (cart quantity > stock, key already checked out, overlapping shift, clock-in/out not allowed) |
| 413 | Body too large: 1 MB for JSON, 5 MB for photos (`POST /task-photos`, chat images) — part 14 |
| 429 | Too many requests from this address (default 20/s, bursts of 60) — part 14 |
| 500 | Server error |

**Security (part 14).** In `AUTH_MODE=entra` every route except `GET /api/health` needs
`Authorization: Bearer <MSAL access token>`; the server checks signature (tenant JWKS, RS256), issuer, tenant,
audience, expiry and the required scope. Responses carry `nosniff`, `X-Frame-Options: DENY`, a strict CSP and
`Referrer-Policy: no-referrer`; HSTS over HTTPS. No CORS unless `CORS_ALLOWED_ORIGINS` lists web origins.
Juan's legacy routes (`/emails`, `/userId`, `/newUser`) are manager-only; the others need a known role.

---

## 3. Endpoints

| # | Method | Path | Used by (screen) | Client function |
|---|---|---|---|---|
| 1 | POST | `auth/login` | Login (Juan) | `login()` |
| 2 | GET | `shifts?from=&to=` | Shifts: week strip / month view | `getShifts()` |
| 3 | GET | `shifts/{id}` | (future detail) | `getShift()` |
| 4 | GET | `products?query=&status=` | Supplies: list, search, stock filter | `getProducts()` |
| 5 | GET | `products/{id}` | (future detail) | `getProduct()` |
| 6 | GET | `products/barcode/{barcode}` | Supplies: barcode scan | `getProductByBarcode()` |
| 6b | POST | `products` | Supplies: add a scanned product that isn't in WeClean | `createProduct()` |
| 7 | GET | `cart` | Supplies badge, Cart screen | `getCart()` |
| 8 | POST | `cart/items` | Supplies: Add to Cart | `addToCart()` |
| 9 | PUT | `cart/items/{productId}` | Cart / product stepper (−/+) | `setCartQuantity()` |
| 10 | DELETE | `cart/items/{productId}` | Cart: remove item | `removeFromCart()` |
| 11 | DELETE | `cart` | Cart: Clear | `clearCart()` |
| 12 | POST | `cart/checkout` | Cart: Place Order | `checkout()` |
| 13 | GET | `orders` | Cart: Recent orders | `getOrders()` |
| 14 | GET | `areas` | Areas | `getAreas()` |
| 15 | GET | `areas/stats` | Areas: stat tiles | `getAreaStats()` |
| 16 | POST | `areas/{areaId}/audits` | Areas: Log Custodial Audit | `logAudit()` |
| 17 | POST | `keyrings/{keyRingId}/verify` | Areas: NFC Check | `verifyKeyRing()` |
| 18 | GET | `keys` | Keys | `getKeys()` |
| 19 | POST | `keys/{keyId}/checkout` | Keys: Check out | `checkoutKey()` |
| 20 | POST | `keys/{keyId}/return` | Keys: Return key | `returnKey()` |
| 20a | GET | `keys/by-tag/{uid}` | NFC: scanned tag → key set | `findKeyByTag()` |
| 20b | PUT | `keys/{keyId}/tag` | NFC: scan to register a tag | `registerKeyTag()` |

When each one is called:
- **Launch:** #2 (current week), #4, #7, #13, #14, #15, #18.
- **Shifts:**
  - Changing week calls #2 for that week.
  - Opening month view calls #2 for that month.
  - Ranges already loaded are cached until refresh.
- **Supplies search:** #4 is called 300 ms after typing stops. Only the latest request is used.
- **Cart:** the change shows immediately, then the server's cart replaces it. If the call fails, the change is undone.
- **Refresh button:** reloads the current tab.

### 1. `POST /auth/login`
Request
```json
{ "email": "marcus@weclean.fi", "password": "secret" }
```
Response `200`
```json
{ "token": "eyJhbGciOi...", "user": { "id": "u1", "name": "Marcus Vance", "role": "CLEANER" } }
```
Errors: `401` wrong credentials. The client stores both in `Session`; `user.id` is used for key checkout.

### 2. `GET /shifts?from=2026-11-16&to=2026-11-22`
Returns all shifts with `from <= date <= to`. The range is a week (Mon–Sun) or a whole month (1st to last day).
```json
[
  { "id": "s1", "date": "2026-11-19", "title": "Sanitization", "employee": "Marcus Vance",
    "type": "Normal", "time": "07:00 – 15:00", "location": "Surgery Wing 3B",
    "notes": "Standard surface sanitization." }
]
```

| Field | Type | Notes |
|---|---|---|
| id | string | Unique across all dates |
| date | string | `YYYY-MM-DD` |
| title | string | Card title |
| employee | string | Display name |
| type | enum | `Normal` · `Training` · `Hazardous` (chip color) |
| time | string | Display text, e.g. `07:00 – 15:00` (sorted as text within a day) |
| location | string | |
| notes | string? | Default `""` |

### 3. `GET /shifts/{id}`
Response: a single `Shift`. `404` if not found.

### 4. `GET /products?query=glove&status=LowStock`
Both parameters are optional; the client leaves out empty ones.
- `query`: case-insensitive "contains" match on `id`, `name`, `description` or `barcode`.
- `status`: `InStock` (stock ≥ 10), `LowStock` (1–9) or `OutOfStock` (0).
```json
[
  { "id": "PRD-7702", "barcode": "6430012345679", "name": "ViroGuard Broad-Spectrum Disinfectant",
    "description": "Hospital-Grade Disinfectant & Virucide Spray | 1L RTU",
    "stock": 18, "details": "Contact time 60 s.", "imageUrl": null }
]
```

| Field | Type | Notes |
|---|---|---|
| id | string | Shown as the `PRD-xxxx` chip |
| barcode | string | EAN/UPC, unique |
| name, description | string | |
| stock | int | `0` → Out of Stock · `< 10` → Low Stock · otherwise In Stock |
| details | string? | Product Details dialog |
| imageUrl | string? | Not rendered yet |

### 5. `GET /products/{id}` · 6. `GET /products/barcode/{barcode}`
Response: a single `Product`. `404` if unknown: the app then offers *Scan again*, *Search by name* and *Add product*. Any other error shows "Couldn't look up the barcode".

**Barcode format:** the app sends barcodes normalised: digits only (spaces and dashes removed), and a 12-digit UPC-A gets a leading `0` (= the same product as its 13-digit EAN-13). Store barcodes the same way (13 digits for EAN-13/UPC-A, 8 for EAN-8) so they match.

### 6b. `POST /products`
Body: `{ "barcode": "0905041769960", "name": "Floor Polish", "description": "1L bottle", "stock": 12 }`
Response: `201` + the new `Product`. `400` if name or barcode is empty or stock < 0, `409` if the barcode already exists. Only managers may add products (`403` otherwise).

### Cart (#7–#12)
The cart is stored on the server per user (identified by the token). Every cart endpoint except checkout returns the **full updated cart**:
```json
{ "items": [
    { "product": { "id": "PRD-7702", "barcode": "6430012345679", "name": "ViroGuard ...",
                   "description": "...", "stock": 18 }, "quantity": 2 }
] }
```

| Endpoint | Body | Rule |
|---|---|---|
| `POST cart/items` | `{ "productId": "PRD-7702", "quantity": 1 }` | Adds to the existing quantity. `409` if the total would exceed stock. `404` for an unknown product |
| `PUT cart/items/{productId}` | `{ "quantity": 3 }` | Sets the absolute quantity. `0` removes the item. `409` if above stock |
| `DELETE cart/items/{productId}` | – | Removes the item (no error if it isn't in the cart) |
| `DELETE cart` | – | Empties the cart → `{ "items": [] }` |
| `GET cart` | – | Current cart (empty `items` if none) |

Keep items in the order they were added.

### 12. `POST /cart/checkout`
No body. The server must:
1. Check that every item's quantity is ≤ stock (otherwise `409`).
2. Create the order.
3. Reduce stock.
4. Empty the cart.

`400` if the cart is empty.

Response `201`
```json
{ "id": "ORD-1001", "status": "PLACED", "createdAt": "2026-11-19T10:00:00Z", "totalQuantity": 3 }
```

### 13. `GET /orders`
The user's orders, newest first: `OrderSummary[]` (same shape as the checkout response).

### 14. `GET /areas`
```json
[
  {
    "id": "a1", "name": "Surgery Wing 3B - Sterile Corridor", "zone": "Zone 3B-S",
    "category": "High Sanitation / Bio-Grade", "lastCleaned": "Cleaned 25m ago",
    "chemicals": ["Virucidal RTU (500ml)", "Microfiber Spun-lace", "Bio-Neutralizer Foam"],
    "keyRings": [
      { "id": "k1", "name": "Key Ring #04", "info": "Tag: #NF-8821 • Slot A2",
        "kind": "NfcRing", "nfcTag": "NF-8821", "present": true },
      { "id": "k2", "name": "Emergency Egress Master #01", "info": "Vault Slot A3 • Armed",
        "kind": "VaultMaster", "nfcTag": null, "present": true }
    ]
  }
]
```

| Field | Type | Notes |
|---|---|---|
| lastCleaned | string | Display text (the backend formats it) |
| chemicals | string[] | Default `[]` |
| keyRings[].kind | enum | `NfcRing` (shows the NFC Check button) · `VaultMaster` (shows Locked) |
| keyRings[].nfcTag | string? | Sent back on verify |
| keyRings[].present | bool | Counts toward "x / y Present" |

### 15. `GET /areas/stats`
```json
{ "activeZones": 14, "chemicals": 32, "keysOut": 28 }
```

### 16. `POST /areas/{areaId}/audits`
Request
```json
{ "note": null }
```
Response `201`
```json
{ "id": "AUD-1", "areaId": "a1", "createdAt": "2026-11-19T10:00:00Z" }
```
The backend should also update the area's `lastCleaned`.

### 17. `POST /keyrings/{keyRingId}/verify`
Request
```json
{ "nfcTag": "NF-8821" }
```
Response `200`
```json
{ "keyRingId": "k1", "verified": true }
```
`verified = false` if the tag doesn't match or the ring is not present.

### 18. `GET /keys`
```json
[ { "id": "key1", "name": "Key Ring #04", "tag": "#NF-8821", "area": "Surgery Wing 3B", "checkedOutBy": "Marcus Vance" } ]
```
`checkedOutBy: null` means the key is available.

### 19. `POST /keys/{keyId}/checkout`
Request `{ "employeeId": "u1" }` (from `Session.user.id`) → returns the updated `KeyItem` with `checkedOutBy` = that user's name. `409` if the key is already out.

### 20. `POST /keys/{keyId}/return`
No body → returns the updated `KeyItem` with `checkedOutBy: null`.

### 20a. `GET /keys/by-tag/{uid}` (NFC)
`uid` = the tag UID as uppercase hex without separators (NTAG215: 7 bytes → `04A23B1C5D6E80`). The server also
accepts `:`/`-` separators and lowercase. Returns the `KeyItem` of the key set (`sets` row) with that tag, `404`
for an unknown tag, `400` if it isn't 1–32 letters/digits. Older `sets.rfid` values still match sets without a tag.

### 20b. `PUT /keys/{keyId}/tag` (NFC, managers)
Body `{ "uid": "04A23B1C5D6E80" }` (must be 4–16 hex bytes). Returns the updated `KeyItem`. `409` if another
key set already has this tag, `404` unknown key set. Registering the same tag on the same set again is fine.

NFC client: `rememberNfcScanner` (Android reader mode NFC-A/NFC-V, iOS `NFCTagReaderSession`), `NfcViewModel`, `NfcScreen`.
The link `weclean://nfc?tag=<UID>` opens the same flow (iOS Shortcuts NFC automation while the app has no NFC entitlement).

---

### Implemented on the Go server (part 4)

- `GET /shifts?from&to` (max 62 days), `GET /shifts/{id}`, `DELETE /shifts/{id}` → 204 (managers).
- `POST /shifts` (managers) `{date, title, employeeId, type, startTime "HH:MM", endTime, areaId?, location?, notes?, repeatWeeks?}` → 201, the first shift.
  `type` is `Normal` (default), `Training` or `Hazardous`. `repeatWeeks` (0–12, default 0) also plans the same shift on
  the next weeks. All or nothing. 409 if the person already has an overlapping shift on any of those days.
  400 if the person is unknown, Pending or Inactive, or the area is unknown.
- `PUT /shifts/{id}` (managers), same body (`repeatWeeks` is ignored) → the shift. Same 409 check (the shift itself
  doesn't count). Unknown shift → 400, not 404. The 30-minute reminder is sent again if the date, start or person changed.
- `POST /shifts/{id}/clock-in` and `POST /shifts/{id}/clock-out` (no body) → the shift. Only your own shift.
  In once, then out once, out only after in. 409 `"not your shift, or already clocked in/out"` otherwise (also for an unknown shift).
- Shift JSON: `{id, date, title, employee, employeeId, type, time, location, areaId?, notes, startTime, endTime, clockedInAt, clockedOutAt}`.
  `clockedInAt` / `clockedOutAt` are ISO UTC or null. `areaId` is left out when the shift has no area. Client: `createShift()`,
  `updateShift()`, `clockShift(id, out)` (iOS) / `clockIn()`, `clockOut()` (Android).
- Cart #7–#12 and orders #13 as above. `POST /cart/items` adds to the quantity already in the cart; `PUT` sets it
  (0 removes). 409 `{"message":"only N in stock"}` above stock, 409 on checkout if stock ran out meanwhile.
- `POST /areas/{id}/audits` → 201 `{id: "AUD-1", areaId, createdAt}`.
- `POST /keyrings/{id}/verify` uses the **key set id** (same ids as `/keys`): verified = tag matches and the set isn't out.
- `POST /keys/{id}/checkout` checks the set out to the signed-in user (the `employeeId` body is ignored);
  409 if it is already out. `return` is idempotent.

### Roles (part 5)

- `GET /me` → `{id, name, email, role, permissions: {planShifts, approveOrders, seeDashboard, registerTags, addProducts, ordersNeedApproval}}`.
  The app hides what the role can't do; the server checks the role on every call anyway (403 `"your role can't do this"`).
- Manager / Supervisor only: `POST`/`PUT`/`DELETE /shifts`, `PUT /keys/{id}/tag`, `POST /products`, the team routes below,
  task editing, `POST /reports/{id}/resolve`, `GET /orders/pending`, `POST /orders/{id}/approve`,
  `POST /orders/{id}/reject` (409 if already decided; reject returns the stock).
- Order `status` is `PENDING` (a cleaner's order), `APPROVED` or `REJECTED`; orders carry `userName`.
- Roles: `Manager`, `Supervisor`, `Worker`, `Pending` and `Inactive`. A new Entra sign-in starts as `Pending`
  (in `AUTH_MODE=dev` it gets `DEV_DEFAULT_ROLE`). Pending and Inactive users get 403 on every `/api` route, `/me` too,
  with `"your account is waiting for a manager to approve it"` or `"your account has been deactivated; ask a manager"`.

### Team (part 5)

- `GET /users` (managers) → `[{id, name, email, role}]` by name. Includes Pending and Inactive users.
- `PUT /users/{id}/role {role}` (managers) → 204. `role` is `Manager`, `Supervisor`, `Worker` or `Inactive` (400 otherwise;
  nobody can be set back to `Pending`). Rules: not your own role (403); only a Manager can give or remove `Manager` (403);
  the last Manager can't lose the role (409); unknown user → 404; same role → 204, nothing changes.
  Every change is logged, and the person gets a `role_changed` notification (not when set to `Inactive`).
- `GET /users/role-changes` (managers) → the last 50 changes, newest first:
  `[{id, userId, userName, changedBy, oldRole, newRole, changedAt}]`. `changedBy` is a name (`""` if that user is gone).
- Client: `getUsers()`, `setUserRole()`, `getRoleChanges()`.

### Task checklists (part 6)

- `GET /areas/{id}/tasks?date=YYYY-MM-DD` (default today) → `{areaId, date, tasks: [{id, title, done, doneBy, doneAt, note, photoId, mine, assignedToId, assignedToName}], done, total, percent}`.
  `assignedToId` / `assignedToName` are null when anyone in the area may do the task.
- `POST /tasks/{taskId}/done {date?, note?, photoId?}` → the checklist. Idempotent; future dates → 400; `photoId` must be your own upload.
- `DELETE /tasks/{taskId}/done?date=` → the checklist. Only who ticked it, or a manager (403 otherwise).
- `POST /task-photos` (raw `image/jpeg`, max 5 MB) → 201 `{photoId}`; `GET /task-photos/{id}` → `image/jpeg`.
- Managers: `POST /areas/{id}/tasks {title}` → 201 checklist; `DELETE /tasks/{taskId}` → 204.
- Managers: `PATCH /tasks/{taskId} {title?, move?: "up"|"down"}` → today's checklist. `title` is 1–200 characters.
  `move` swaps the task with its neighbour; the first task can't move up, the last can't move down (no error).
  400 for another `move` value; unknown task → 404. Client: `editAreaTask()`.
- Managers: `PUT /tasks/{taskId}/assignee {userId}` → today's checklist. `userId: null` (or `""`) clears it.
  400 if the user is unknown, Pending or Inactive; unknown task → 404. The person gets a `task_assigned` notification
  (not when you assign yourself). Client: `assignTask()`.
- `GET /areas` now also returns `tasksDone` and `tasksTotal` for today.

### Problem reports

- `GET /areas/{id}/reports` → open reports first (newest first), then the 20 latest resolved ones:
  `[{id, areaId, description, photoId, reportedBy, createdAt, resolved, resolvedBy}]`. `reportedBy` and `resolvedBy` are names.
  An unknown area gives `[]`.
- `POST /areas/{id}/reports {description, photoId?}` (anyone) → 201, the report. `description` is 1–1000 characters.
  `photoId` comes from `POST /task-photos` and must be uploaded by the reporter. Unknown area, or a photo that isn't
  yours → 400 `"unknown area or photo"`. Managers get a `problem_reported` notification (not the reporter).
- `POST /reports/{id}/resolve` (managers) → the report. Unknown or already resolved → 404.
- Client: `getReports()`, `createReport()`, `resolveReport()`.

### Dashboard (part 11)

`GET /dashboard` (managers) → `{generatedAt, tasks: {doneToday, totalToday, doneWeek, days: [{date, value}×7], areas, people},
supplies: {usedWeek, deliveredWeek, days: [...×7], top: [{name, quantity}≤5]}, keys: {total, out, overdue},
stock: {low, out, items: [Product + suggestedQuantity]≤5}, pendingOrders}`. Week = the last 7 local dates, today last.
Supplies "used" = items in orders that weren't rejected; "delivered" = restocks.
`tasks.areas` = `[AreaProgress {areaId, name, done, total}]`: today's tasks per area, least finished first (areas
without tasks are left out). `tasks.people` = `[{name, quantity}]`: tasks each person ticked this week, most first.

### Key history (part 10)

- Key items now include `checkedOutAt` (ISO UTC of the open checkout, or null) and `overdue`.
- Overdue rule (server, `overdueSQL`): still out after the holder's shift that day ended (and no later shift that day),
  or more than 12 h after checkout without a shift. The holder and managers get one `key_overdue` notification.
- `GET /keys/:id/history?limit=1–200 (default 50)` → newest first:
  `[{id, userName, checkedOutAt, returnedAt|null, returnedBy|null (someone else returned it), overdue, late, minutes}]`.
  `late` = returned after the deadline. 404 unknown key set.

### Stock alerts & reorder (part 9)

- Products now include `minStock` (default 10). Low stock = `0 < stock < minStock`; `?status=` filters use it.
- `GET /products/low-stock` → products with `stock < minStock` (out of stock included), emptiest first, each with
  `suggestedQuantity` = `max(1, 2 × minStock − stock)`.
- `PUT /products/:id/min-stock {minStock: 0–100000}` → the product (managers).
- `POST /restocks {items: [{productId, quantity 1–100000}]}` → 201 `{id, createdAt, totalQuantity}` (managers). All or nothing;
  the same product twice is summed; unknown product → 404.

### Offline retries (part 8)

`POST /cart/checkout` and `POST /keys/:id/checkout` accept an optional `Idempotency-Key` header (≤ 64 chars, per user).
A repeat with the same key returns the first result with **200** instead of acting again (201 the first time).
The apps send one with every checkout, so a reply lost on a bad connection or a write queued offline is safe to retry.

### Notifications (part 7)

- `POST /devices {token, platform: "android"|"ios"}` → 204; `DELETE /devices {token}` → 204.
- `GET /notifications?after=<id>` → newest 50 newer than `after`, oldest first:
  `[{id, kind, title, body, data: {conversationId|orderId|keyId|shiftId…}, createdAt, read}]`.
  Kinds: `chat`, `order_pending`, `order_decided`, `low_stock`, `shift_soon`, `key_overdue`, and:
  - `task_assigned`: to the person a task was assigned to. `data: {areaId, taskId}`.
  - `tasks_missed`: once per area and day, after the area's last shift that day ends with tasks not done.
    To the worker on that shift and the managers. `data: {areaId, date}`.
  - `problem_reported`: to the managers. `data: {areaId, reportId}`.
  - `role_changed`: to the person whose role changed (also when a Pending account is approved). `data: {}`.
- `POST /notifications/read {upTo}` → 204.
- Push: when the server has `FCM_PROJECT_ID` + `FCM_CREDENTIALS_FILE`, the same notification is also sent with FCM HTTP v1.

### Chat (#21–#29)

In-app chat between roles (Manager, Supervisor, Worker), one-to-one, WhatsApp-style.
- **Updates:** the app polls. The open chat is fetched every 3 s with `?after=<cursor>`, and the chat list every 10 s while the Chats tab is visible. A WebSocket can replace polling later without changing these endpoints.
- **Times:** all times are epoch milliseconds (UTC). The app formats them in the device's time zone.

| # | Method | Path | Body | Response |
|---|---|---|---|---|
| 21 | GET | `chat/me` | – | `ChatUser` (the signed-in user) |
| 22 | GET | `chat/contacts` | – | `ChatUser[]`: people the user may chat with (the server applies role rules) |
| 23 | GET | `chat/conversations` | – | `Conversation[]`, newest activity first |
| 24 | POST | `chat/conversations` | `{ "participantId": "u-sarah" }` | `Conversation`: the existing 1:1 conversation, or a new one |
| 25 | GET | `chat/conversations/{id}/messages` | – | `ChatMessage[]`, oldest first: the newest **30** messages |
| 25 | GET | `chat/conversations/{id}/messages?after=<millis>` | – | Only messages whose `updatedAt > after` (new, status changed or deleted) |
| 25 | GET | `chat/conversations/{id}/messages?before=<millis>&limit=30` | – | Up to `limit` (max 100) messages with `sentAt < before`, oldest first. Fewer than `limit` = start of the chat |
| 25 | POST | `chat/conversations/{id}/messages` | `{ "text": "...", "clientId": "local-…", "replyToId": "m40", "imageId": "img7" }` | `ChatMessage` (`201`). `replyToId` and `imageId` are optional; with `imageId`, `text` is a caption and may be empty |
| 26 | POST | `chat/conversations/{id}/read` | – | `204`: marks the other person's messages as Read |
| 27 | DELETE | `chat/conversations/{id}/messages/{messageId}` | – | `ChatMessage` with `deleted: true`, `text: ""` and `imageId: null` (delete for everyone). Own messages only (`403` otherwise) |
| 28 | POST | `chat/conversations/{id}/images` | raw JPEG, `Content-Type: image/jpeg`, max 5 MB | `201 { "imageId": "img7" }`. Then send it with #25 |
| 29 | GET | `chat/conversations/{id}/images/{imageId}` | – | the JPEG (`Content-Type: image/jpeg`) |

```jsonc
// ChatUser   (role: "Manager" | "Supervisor" | "Worker")
{ "id": "u-sarah", "name": "Sarah T.", "role": "Worker", "subtitle": "Patient Ward 2A" }

// ChatMessage   (status: "Sent" | "Delivered" | "Read")
{ "id": "m42", "conversationId": "c-sarah", "senderId": "me", "text": "Are you on site?",
  "sentAt": 1795660000000, "status": "Delivered", "clientId": "local-1795660000000-1", "updatedAt": 1795660000500,
  "replyToId": "m40", "deleted": false, "imageId": null }

// Conversation
{ "id": "c-sarah", "participant": { ...ChatUser }, "lastMessage": { ...ChatMessage },
  "unreadCount": 2, "updatedAt": 1795660000000 }
```

Server rules:
- **`updatedAt`:** set it whenever a message is created, its status changes **or** it is deleted. The app uses it as the polling cursor, so status changes (✓ → ✓✓ → blue ✓✓) also reach the sender.
- **`clientId`:** if the same `clientId` is sent twice for a conversation (a retry), return the stored message instead of creating a duplicate. Echo `clientId` in the response.
- **Status:** a message starts as **Sent**. It becomes **Delivered** when the recipient's app fetches it, and **Read** after `POST …/read`.
- **Who can chat with whom:** for example, Managers with everyone, and Workers with Managers and Supervisors. Return `403` if the user isn't allowed to chat with `participantId`, or isn't part of the conversation.
- **Validation:** text must be 1–2000 characters after trimming (`400` otherwise). `replyToId` must be a message in the same conversation (`400` otherwise).
- **Photos:** the app sends JPEGs of at most 1600 px with metadata removed. The server must still check the size (`413` over 5 MB) and that the bytes really are a JPEG (`415` otherwise, check the `FF D8 FF` start). Only members of the conversation may upload or download its photos (`403`). An `imageId` can be used in one message only, in the conversation it was uploaded to (`400` otherwise).
- **Delete:** keep the row (so replies still point to it), set `deleted = true`, empty the text and bump `updatedAt`. Return deleted messages in every list with `text: ""`.

Database: see [`CHAT_DATABASE.md`](CHAT_DATABASE.md) (tables added to Juan's `init.sql`).

**Implemented** in `server/chat.go` (Dec 2026); the app uses it (`ApiConfig.useMockChat = false`). Details:
- `POST chat/conversations` answers `201` when it creates the conversation, `200` when it already existed.
- A retried `clientId` answers `201` with the stored message.
- Messages turn **Delivered** when the recipient fetches the conversation list or the messages.

## 4. Suggested database schema

```sql
users        (id PK, name, email UNIQUE, password_hash, role)
shifts       (id PK, date, title, employee_id FK users, type, start_time, end_time, location, notes)
products     (id PK, barcode UNIQUE, name, description, stock INT, details, image_url)
cart_items   (user_id FK users, product_id FK products, quantity INT, added_at, PK(user_id, product_id))
orders       (id PK, user_id FK users, status, created_at)
order_items  (order_id FK orders, product_id FK products, quantity INT, PK(order_id, product_id))
areas        (id PK, name, zone, category, last_cleaned_at)
area_chemicals (area_id FK areas, name)
key_rings    (id PK, area_id FK areas, name, info, kind, nfc_tag, present BOOL)
audits       (id PK, area_id FK areas, user_id FK users, note, created_at)
keys         (id PK, name, tag, area, checked_out_by FK users NULL)
```
Mapping notes:
- `shifts.time` is `"start – end"`, built from `start_time` and `end_time`.
- `shifts.employee` is `users.name`.
- `areas.lastCleaned` is display text built from `last_cleaned_at`.

---

## 5. Testing

```bash
# Quick check (backend running)
curl "http://localhost:8080/api/shifts?from=2026-11-16&to=2026-11-22"
curl http://localhost:8080/api/products/barcode/6430012345679

# Client tests
cd applications/facilitymanagement
./gradlew :sharedLogic:testAndroidHostTest :sharedUI:testAndroidHostTest
```
- Android emulator: the host PC is `10.0.2.2`.
- Cleartext HTTP is enabled for development only: `usesCleartextTraffic` in `AndroidManifest.xml` and `NSAllowsLocalNetworking` in iOS `Info.plist`. Use HTTPS in production and remove both.
- Mock data (`MockData.kt`) mirrors these examples, so the UI looks the same with mock and real data.

## 6. Not wired yet (client)
- Login UI (Juan) must call `WeCleanApi.login()`. The token and user are stored in `Session`.
- NFC on iOS needs the paid-account entitlement (see `iosApp/README.md`); Android reads tags today.
- `imageUrl` is not rendered yet; the app shows a placeholder icon.
