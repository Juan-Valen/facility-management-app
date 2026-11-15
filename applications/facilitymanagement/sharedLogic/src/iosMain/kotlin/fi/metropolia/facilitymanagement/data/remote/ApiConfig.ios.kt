package fi.metropolia.facilitymanagement.data.remote

/** localhost works on the iOS simulator. Use the Mac's LAN IP on a real device. */
actual fun defaultBaseUrl(): String = "http://localhost:8080/api/"
