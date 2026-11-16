package fi.metropolia.facilitymanagement.data

import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone
import platform.Foundation.timeIntervalSince1970
import kotlin.math.floor

actual fun currentLocalEpochDay(): Long {
    val now = NSDate()
    val offset = NSTimeZone.localTimeZone.secondsFromGMTForDate(now).toDouble()
    return floor((now.timeIntervalSince1970 + offset) / 86_400.0).toLong()
}
