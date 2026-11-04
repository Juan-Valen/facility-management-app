package fi.metropolia.facilitymanagement

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform