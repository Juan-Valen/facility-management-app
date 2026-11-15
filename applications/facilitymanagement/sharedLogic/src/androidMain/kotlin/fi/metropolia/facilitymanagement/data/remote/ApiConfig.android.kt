package fi.metropolia.facilitymanagement.data.remote

/** 10.0.2.2 = host machine from the Android emulator. Use the PC's LAN IP on a real device. */
actual fun defaultBaseUrl(): String = "http://10.0.2.2:8080/api/"
