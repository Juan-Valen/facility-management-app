package fi.metropolia.facilitymanagement.data

import java.util.TimeZone

actual fun currentLocalEpochDay(): Long {
    val now = System.currentTimeMillis()
    return Math.floorDiv(now + TimeZone.getDefault().getOffset(now), 86_400_000L)
}

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun localOffsetMillis(epochMillis: Long): Long = TimeZone.getDefault().getOffset(epochMillis).toLong()
