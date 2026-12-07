![WeClean](docs/weclean-thumbnail.png)

# WeClean Facility Management

WeClean is a mobile app for cleaning teams. Workers see their shifts and checklists, take supplies, check key
sets in and out with NFC and chat with their manager. Managers plan shifts, approve orders, restock and follow
the work on a dashboard. It runs on **Android and iOS** from one Kotlin Multiplatform code base, talks to a
**Go** server, and stores everything in **PostgreSQL**.

<p>
<img src="docs/screenshots/android/areas.png" width="160" alt="Areas">
<img src="docs/screenshots/android/supplies.png" width="160" alt="Supplies">
<img src="docs/screenshots/android/keys.png" width="160" alt="Keys">
<img src="docs/screenshots/android/shifts.png" width="160" alt="Shifts">
<img src="docs/screenshots/android/dashboard.png" width="160" alt="Dashboard">
</p>

## Features

| Area | What it does |
|---|---|
| **Areas & checklists** | Each work area shows its chemicals and key rings, a custodial audit log, and today's checklist. Tasks are ticked with optional photo proof. Managers add, rename, reorder (⋮ menu), assign and remove tasks. Anyone can report a problem in an area, with an optional photo; managers resolve it. When an area's last shift of the day ends with unticked tasks, the worker and the managers get an alert |
| **Supplies** | Search by name, ID or barcode (camera scan), cart and checkout. Workers' orders wait for a manager's approval. Low-stock alerts lead to a suggested reorder list; deliveries are added back to stock |
| **Keys & NFC** | Every key set carries an NFC sticker. Scan it to look the set up, check it out, return it or verify it. Managers register new tags. Each set has a check-out history; sets not returned after the shift are flagged as overdue |
| **Shifts** | Week and month view. Managers plan, edit and delete shifts, and can repeat a shift weekly for up to 12 weeks. A shift that overlaps another shift of the same person is refused. Workers clock in and out of their own shift |
| **Chats** | One-to-one chat with photos, replies, quick answers, read receipts and deletion |
| **Dashboard** | For managers: each area's checklist progress today, tasks done per person this week, and tasks done, supplies used, keys out and low stock over the last 7 days, as charts or tables |
| **Notifications** | Shift starting soon, task assigned, tasks missed, problem reported, role changed, key overdue, order waiting for approval or decided, low stock, new chat messages |
| **Offline** | Recent data stays readable without a connection. Cart changes, orders, key check-outs/returns and ticked tasks are queued and sent when the phone is back online. Tap the offline banner to sync now |
| **Languages & themes** | English and Finnish (follows the phone's language), light and dark theme, screen-reader labels |
| **Roles** | Manager, Supervisor and Worker. The server checks every request; the app hides what a role can't do |
| **Team** | New sign-ins wait as Pending until a manager approves them. Managers change roles and deactivate people (Inactive, history kept). Every role change is logged |

## Quick start

You need JDK 21, Android Studio (with Kotlin Multiplatform) and, for iOS, a Mac with Xcode. For the server:
Go 1.25 and PostgreSQL 16, or Docker.

```bash
# 1. Server + database in Docker (http://127.0.0.1:8080)
cp .env.example .env              # set POSTGRES_PASSWORD
docker compose up --build -d     # the migrate service updates the database schema on every start

# 2. Android app on an emulator (debug builds reach the server at 10.0.2.2:8080)
cd applications/facilitymanagement
./gradlew :androidApp:installDebug
```

### Setting up `.env`

Each person makes their own `.env`. It holds passwords, so never commit it or send it to anyone; git
already ignores it.

1. Copy the template: `cp .env.example .env`
2. Open `.env` and set `POSTGRES_PASSWORD` to any password you like. It only has to match on your own
   machine.
3. To test on a real phone on the same Wi-Fi, remove the `#` in front of `BIND_ADDR=0.0.0.0`. Then, in
   the app, open Settings → Server address and enter your computer's Wi-Fi IP, for example
   `192.168.0.102:8080`. Only do this on a trusted network, because dev sign-in lets anyone act as any
   user.
4. Start everything with `docker compose up -d --build`. The database is created on the first start and
   updated automatically on every start after that.

Leave the other settings as they are for local development. `AUTH_MODE=entra` and the `ENTRA_*` values
are only needed for real Microsoft sign-in (see [deployment](backlog/DEPLOYMENT.md)).

For iOS, open `applications/facilitymanagement/iosApp/iosApp.xcodeproj` in Xcode and run it on the
Simulator; it reaches the server at `localhost:8080`. Without a server, turn on **Demo data** under
Settings → Developer options (debug builds) to try the app with built-in sample data.

Running everything without Docker, on a real phone, and the full test suite: see the
[developer guide](docs/DEVELOPMENT.md).

## Documentation

| Document | For |
|---|---|
| [User guide](docs/USER_GUIDE.md) | What each screen does, per role |
| [Architecture](docs/ARCHITECTURE.md) | How the app, server and database fit together |
| [Developer guide](docs/DEVELOPMENT.md) | Setup, running, testing, CI, adding features |
| [Security](docs/SECURITY.md) | Sign-in, permissions, data protection |
| [API contract](backlog/API_CONTRACT.md) | Every REST endpoint and payload |
| [Database changes](backlog/DATABASE_CHANGES.md) | Tables and columns the app added to the schema |
| [Server](server/README.md) | Server configuration (environment variables) and tests |
| [Deployment](backlog/DEPLOYMENT.md) | Docker, HTTPS, Firebase and Apple setup |

## Repository layout

```
applications/facilitymanagement/   The mobile app (Kotlin Multiplatform)
  androidApp/                      Android entry point, sign-in, push, crash reporting
  iosApp/                          iOS entry point (SwiftUI host, sign-in)
  sharedUI/                        Compose screens, ViewModels, strings (English + Finnish)
  sharedLogic/                     Models, repositories, offline cache, API clients
server/                            Go REST API (Echo) + Dockerfile
database/                          PostgreSQL schema and seed data (init.sql) + Dockerfile
backlog/                           API contract, database changes, deployment notes
docs/                              This documentation and screenshots
scripts/check.sh                   Runs every check (server, shared tests, Android, iOS)
docker-compose.yml                 Server + database for local use or self-hosting
```

## Team

- **Tanvir** – mobile app (shared UI and logic, Android and iOS), app-side API and the server endpoints for the app
- **Juan** – database and the original server
- **Quang Minh** – barcode scanning and UI improvements

Metropolia University of Applied Sciences, Software Engineering project.
