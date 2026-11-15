# WeClean – Facility Management App

Cross-platform (Android + iOS) facility/cleaning-operations app built with **Kotlin Multiplatform** and **Compose Multiplatform**. Metropolia Mobile Development Project.

## Features

| Tab | Purpose | Status |
|---|---|---|
| Areas | Stats, zone cards, chemicals, key rings (NFC check), audit log | Done |
| Supplies | Search, stock filter, barcode scan, cart (stepper, checkout, orders) | Done (camera scan → manual entry for now) |
| Keys | Key list, filter, check out / return, NFC card | Done (NFC not wired) |
| Shifts | Week + month calendar, navigation, search, filters | Done |

Default tab on launch: **Keys**. Header sync = refresh current tab; cart icon (badge) on Supplies opens the Cart screen.

## Tech Stack

| Component | Version |
|---|---|
| Kotlin | 2.4.21 |
| Compose Multiplatform | 1.12.2 |
| Material 3 | 1.12.0-alpha03 |
| AndroidX Lifecycle (ViewModel) | 2.11.0 |
| Android Gradle Plugin | 9.1.1 |
| Gradle | 9.5.1 |
| Android SDK | min 24 / target & compile 37 |
| JVM target | 11 |
| iOS targets | iosArm64, iosSimulatorArm64 |
| Ktor client (OkHttp / Darwin) | 3.6.1 |
| kotlinx.serialization | 1.13.0 |
| kotlinx.coroutines | 1.11.0 |

## Project Structure

```
facility-management-app/
├── backlog/
│   ├── README.md                 # Project backlog
│   └── API_CONTRACT.md           # REST endpoints, JSON, DB schema (for backend)
└── applications/facilitymanagement/   # Gradle root (FacilityManagement)
    ├── androidApp/               # Android entry point (MainActivity)
    ├── iosApp/                   # Xcode project, SwiftUI host (ContentView.swift)
    ├── sharedUI/                 # Compose UI shared by Android & iOS
    │   └── src/commonMain/.../facilitymanagement/
    │       ├── App.kt              # Scaffold, header, bottom nav, snackbar, routing
    │       ├── AppGraph.kt         # Manual DI (repository) + MessageBus (snackbars)
    │       ├── MainViewModel.kt    # Tab + cart navigation
    │       ├── *ViewModel.kt       # Shifts / Supplies (search + cart) / Areas / Keys
    │       ├── *Screen.kt          # Shifts / Supplies / Cart / Areas / Keys
    │       ├── Components.kt       # Header, SearchBar, StatusChip, ScanCard, QuantityStepper
    │       └── Theme.kt            # WeColors
    │   └── src/iosMain/.../MainViewController.kt  # iOS UIViewController bridge
    ├── sharedLogic/src/commonMain/.../data/
    │   ├── Models.kt               # Shift, Product, Cart, OrderSummary, Area, KeyRing, KeyItem
    │   ├── Dates.kt                # Week/month/ISO-week helpers (expect currentLocalEpochDay)
    │   ├── MockData.kt             # Demo data
    │   ├── remote/                 # ApiConfig + Endpoints, Dtos, WeCleanApi (Ktor), Session
    │   └── repository/             # WeCleanRepository, RemoteRepository, MockRepository, ServiceLocator
    └── gradle/libs.versions.toml # Version catalog
```

Package: `fi.metropolia.facilitymanagement`

## Architecture

```
androidApp (MainActivity) ─┐
                           ├─> sharedUI (App + tab ViewModels) ─> sharedLogic (repository → API)
iosApp (SwiftUI ContentView)┘   exported as static framework "SharedUI"
```

- **MVVM, one ViewModel per tab:** each exposes `StateFlow<…UiState>` (`@Immutable`). Screens collect their own state, so `App()` only observes nav, cart count and loading.
- **Navigation:** `MainTab` bottom bar. The cart is a full screen (`showCart`) opened from the header cart icon or the "View cart" bar.
- **Data:** ViewModels → `WeCleanRepository` (Mock or Remote) → `WeCleanApi` (Ktor).
- **Messages:** `AppGraph.messages.show(…)` → snackbar.
- **iOS:** `sharedUI` builds the static framework `SharedUI`; `ContentView` embeds `MainViewController()`.

### Screen logic

| Screen | Logic |
|---|---|
| Shifts | Week strip with prev/next arrows, Today button, month grid ("Full Month"), dots on days with shifts, ISO week number. Each week/month is loaded once, then cached. Search covers the whole week |
| Supplies | Server search (300 ms debounce; only the latest request counts), stock filter, barcode lookup. Add to Cart becomes a −/+ stepper limited to stock |
| Cart | Item list with stepper/remove, Clear (with confirm), Place Order → checkout, recent orders. Changes show immediately and are undone if the server rejects them |
| Areas | Stats, search (also matches chemicals and key rings), NFC verify, one audit per area |
| Keys | Filter All/Available/Checked out, check out and return |

### Theme colors

| Name | Hex |
|---|---|
| Navy | `#063B52` |
| Teal | `#087EA4` |
| Canvas | `#F2F4F5` |
| Ink | `#17232B` |
| Muted | `#75818A` |

## Data layer / Backend

```
Screen → <Tab>ViewModel → WeCleanRepository ─┬─ MockRepository   (default, in-memory, 400 ms latency)
                                             └─ RemoteRepository → WeCleanApi (Ktor) → REST /api/
```

| What | Where |
|---|---|
| Endpoints, JSON, status codes, DB schema | `backlog/API_CONTRACT.md` |
| Mock ↔ backend switch | `ApiConfig.useMockData` (`data/remote/ApiConfig.kt`) |
| Base URL | `ApiConfig.android.kt` (`http://10.0.2.2:8080/api/`) · `ApiConfig.ios.kt` (`http://localhost:8080/api/`) |
| Auth token | `Session.token`, set by `WeCleanApi.login()` and sent as a Bearer token |

Endpoint groups: auth · shifts · products (search, barcode) · cart (add / set quantity / remove / clear / checkout) · orders · areas (stats, audits, key ring verify) · keys (check out / return).

Mock data covers every UI state:
- **Shifts:** all three shift types; Sunday is empty.
- **Products:** in stock, low stock and out of stock.
- **Areas:** one missing key ring, and one area without key rings.
- **Keys:** some checked out, some available.

## Getting Started

### Prerequisites
- Android Studio (latest) with KMP plugin
- JDK 11+
- Xcode (macOS, for iOS)

### Run
```bash
cd applications/facilitymanagement

# Android
./gradlew :androidApp:assembleDebug
# or use the androidApp run configuration in Android Studio
```
iOS: open `applications/facilitymanagement/iosApp/iosApp.xcodeproj` in Xcode → Run.

### Test
```bash
# Android host tests
./gradlew :sharedUI:testAndroidHostTest :sharedLogic:testAndroidHostTest
# iOS simulator tests
./gradlew :sharedLogic:iosSimulatorArm64Test :sharedUI:iosSimulatorArm64Test
```

| Test file | Covers |
|---|---|
| `sharedLogic/.../DatesTest.kt` | Epoch conversion, ISO weeks, month grid, leap years |
| `sharedLogic/.../WeCleanApiTest.kt` | Endpoint paths, query params, JSON bodies, HTTP errors (Ktor `MockEngine`) |
| `sharedUI/.../ShiftsViewModelTest.kt` | Week/month navigation, year boundary, filter, search |
| `sharedUI/.../SuppliesViewModelTest.kt` | Search, stock filter, cart limits, stepper, checkout, barcode |
| `sharedUI/.../AreasKeysViewModelTest.kt` | NFC verify, audit, key check out / return, filters |
| `sharedUI/.../MainViewModelTest.kt` | Tab / cart navigation |

### Try in the app (mock data)
- **Barcode dialog:** `6430012345678` or `PRD-1105` finds a product; `999` shows "not found".
- **Supplies filter:** Low / Out of stock. `PRD-4410` can't be added.
- **Cart:** add items → cart icon or "View cart" → Place Order. Stock goes down, and the order appears under Recent orders.
- **Shifts:** use the arrows, Full Month and Today buttons. Sunday shows "No shifts".
- **Areas:** NFC Check on Key Ring #12 fails because it's missing.
- **Keys:** check out a key, then return it.

## Adding a Feature

1. **Model:** add it to `data/Models.kt` with `@Serializable`, and document the JSON in `API_CONTRACT.md`.
2. **Endpoint:**
   - Add the path to `Endpoints`.
   - Add a function to `WeCleanApi`.
   - Add the method to `WeCleanRepository` and implement it in both `RemoteRepository` and `MockRepository`.
3. **State:** create a `XxxViewModel` with an `@Immutable XxxUiState` exposed as a `StateFlow`. Take `repository` and `messages` as constructor parameters, with defaults from `AppGraph`.
4. **UI:** create `XxxScreen(vm)` that collects its own state, and route to it in the `when` block in `App()`.
5. **Platform code** (NFC, camera): put it in `androidMain` / `iosMain` using `expect`/`actual`.
6. **Tests:** test the ViewModel with `MockRepository` and `TestMain.set()`.

## Roadmap / TODO
- Implement NFC scanning (Android `NfcAdapter`, iOS `CoreNFC`)
- Camera barcode scanning (ML Kit / AVFoundation) → `SuppliesViewModel.onBarcodeScanned()`
- Area detail / shift detail screens
- Product images (`Product.imageUrl`)
- Backend: implement `backlog/API_CONTRACT.md`, then set `ApiConfig.useMockData = false`
- Login screen (Juan) → `WeCleanApi.login()`
- Replace template code in `sharedLogic` (`Greeting`, `Platform`)

## Team
- Tanvir Nibir – Frontend (KMP / Compose)
- Juan
- Quang Minh
