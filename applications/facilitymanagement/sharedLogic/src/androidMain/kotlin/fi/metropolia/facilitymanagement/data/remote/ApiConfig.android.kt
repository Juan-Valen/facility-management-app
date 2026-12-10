package fi.metropolia.facilitymanagement.data.remote

/** Emulator → host. Debug app builds override it with the building Mac's Wi-Fi IP (MainActivity, BuildConfig.DEV_SERVER_HOST). */
actual fun defaultBaseUrl(): String = "http://10.0.2.2:8080/api/"
