package fi.metropolia.facilitymanagement.data.remote

import platform.Foundation.NSProcessInfo

/** Simulator → localhost. Real iPhone (Debug) → the building Mac's Wi-Fi IP (DEV_SERVER_HOST, sharedLogic/build.gradle.kts). */
actual fun defaultBaseUrl(): String {
    val simulator = NSProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"] != null
    return if (simulator || DEV_SERVER_HOST.isEmpty()) "http://localhost:8080/api/" else "http://$DEV_SERVER_HOST:8080/api/"
}
