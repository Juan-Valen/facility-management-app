# FacilityManagement Gradle project

This directory is the Gradle root for the Android and iOS apps. See the repository-level [README](../../README.md) for the project overview, team handoff, and run instructions.

## Run Android

From this directory:

```bash
./gradlew :androidApp:assembleDebug
```

You can also run the `androidApp` configuration from Android Studio. The app uses mock data by default.

## Tests

```bash
./gradlew :sharedLogic:testAndroidHostTest :sharedUI:testAndroidHostTest
```

On macOS with Xcode installed, run the iOS simulator tests:

```bash
./gradlew :sharedLogic:iosSimulatorArm64Test :sharedUI:iosSimulatorArm64Test
```

To launch iOS, open `iosApp/iosApp.xcodeproj` in Xcode.
