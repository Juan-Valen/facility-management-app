# WeClean Facility Management

WeClean is a Kotlin Multiplatform app for cleaning teams. It brings shift planning, supplies, work areas, and key tracking together in one place on Android and iOS.

## Where the project is now

The first version of the shared frontend is complete. The app has screens for Shifts, Supplies, Cart, Areas, Keys, and Chats (WhatsApp-style messaging between managers, supervisors and workers), and each screen currently uses local mock data. The networking layer is in place (Retrofit on Android, Ktor on iOS), but the app has not yet been connected to a running backend.

A few things are still demos: barcode entry is manual, NFC checks are simulated, and there is no sign-in screen yet.

## What the team is working on

- **Tanvir:** completed the initial shared frontend, ViewModels, mock data flow, Ktor client (iOS), Retrofit client (Android), and tests.
- **Quang Minh:** is taking the improvement pass. Review the app as a user, polish the screens and interactions, fix issues you find, and summarize what changed so the team can review it.
- **Juan:** is responsible for the backend, database, and sign-in work. The endpoints and expected payloads are described in the [API contract](backlog/API_CONTRACT.md).

Once the backend is available, connect the app to it and verify the main flows on Android and iOS. Keep mock mode enabled until that works end to end. NFC, camera scanning, and detail screens can be picked up if they are part of the agreed delivery.

## Try the app

You’ll need Android Studio with Kotlin Multiplatform support. To run on iOS, you’ll also need macOS and Xcode.

From the repository root:

```bash
cd applications/facilitymanagement
./gradlew :androidApp:assembleDebug
```

You can also run the `androidApp` configuration from Android Studio. To launch iOS, open `applications/facilitymanagement/iosApp/iosApp.xcodeproj` in Xcode.

The app uses mock data by default, so you can explore the screens without a backend.

## Run the tests

From `applications/facilitymanagement`:

```bash
./gradlew :sharedLogic:testAndroidHostTest :sharedUI:testAndroidHostTest
```

On macOS with Xcode, you can also run the iOS simulator tests:

```bash
./gradlew :sharedLogic:iosSimulatorArm64Test :sharedUI:iosSimulatorArm64Test
```

The tests cover date helpers, API requests, and ViewModel behavior.

## How the app is organized

```
applications/facilitymanagement/
├── androidApp/   Android entry point
├── iosApp/       iOS app and SwiftUI host
├── sharedUI/     Compose screens, ViewModels, and navigation
└── sharedLogic/  Models, repositories, mock data, Ktor API client (iOS), Retrofit client (androidMain)
```

Android and iOS both use the shared Compose UI. The screens call ViewModels, which use `WeCleanRepository`. `ServiceLocator` chooses the in-memory `MockRepository` or the real backend through `createRemoteRepository()`: **Android uses `RetrofitRepository`** (Retrofit + OkHttp, `androidMain/.../remote/retrofit/`) and **iOS uses `RemoteRepository`** (Ktor + Darwin). Retrofit only runs on the JVM, so iOS keeps Ktor. Both follow the same endpoints and auth rules in `backlog/API_CONTRACT.md`.

To connect a backend, follow the setup notes and endpoint definitions in [the API contract](backlog/API_CONTRACT.md). The Android emulator uses `http://10.0.2.2:8080/api/`; the iOS simulator uses `http://localhost:8080/api/`. A physical device needs the development computer’s LAN address.

The app currently allows cleartext HTTP for local development. Use HTTPS and remove the development-only allowances before a production release.
