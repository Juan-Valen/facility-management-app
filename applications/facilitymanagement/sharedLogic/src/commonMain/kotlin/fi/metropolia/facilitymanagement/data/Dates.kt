package fi.metropolia.facilitymanagement.data

/** Days since 1970-01-01 in the device's local time zone. */
expect fun currentLocalEpochDay(): Long

/** Current time, epoch milliseconds (UTC). */
expect fun currentTimeMillis(): Long

/** Offset of the device's time zone from UTC at [epochMillis], in milliseconds. */
expect fun localOffsetMillis(epochMillis: Long): Long

data class SimpleDate(val year: Int, val month: Int, val day: Int) {
    val iso: String get() = "$year-${month.pad()}-${day.pad()}"
    private fun Int.pad() = toString().padStart(2, '0')
}

/** Dependency-free date helpers (proleptic Gregorian, ISO weeks, Monday-first). */
object Dates {
    private val DAY_LABELS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
    private val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val MONTH_SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val MONTH_FULL = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    fun fromEpochDay(epochDay: Long): SimpleDate {
        val z = epochDay + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return SimpleDate(y, m, d)
    }

    fun toEpochDay(date: SimpleDate): Long {
        val y = (if (date.month <= 2) date.year - 1 else date.year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (date.month + 9) % 12
        val doy = (153 * mp + 2) / 5 + date.day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    fun parse(iso: String): SimpleDate {
        val p = iso.split("-")
        return SimpleDate(p[0].toInt(), p[1].toInt(), p[2].toInt())
    }

    fun epochOf(iso: String): Long = toEpochDay(parse(iso))

    fun isoOf(epochDay: Long): String = fromEpochDay(epochDay).iso

    fun addDays(iso: String, days: Int): String = isoOf(epochOf(iso) + days)

    /** 1 = Monday … 7 = Sunday. */
    fun isoDayOfWeek(epochDay: Long): Int = ((epochDay + 3).mod(7L) + 1).toInt()

    /** "Mon" … "Sun" for an ISO date. */
    fun weekdayShort(iso: String): String = DAY_SHORT[isoDayOfWeek(epochOf(iso)) - 1]

    fun mondayOf(epochDay: Long): Long = epochDay - (isoDayOfWeek(epochDay) - 1)

    fun isoWeek(epochDay: Long): Int {
        val thursday = mondayOf(epochDay) + 3
        val jan1 = toEpochDay(SimpleDate(fromEpochDay(thursday).year, 1, 1))
        return ((thursday - jan1) / 7 + 1).toInt()
    }

    fun weekOf(epochDay: Long): List<WeekDay> {
        val monday = mondayOf(epochDay)
        return (0..6).map { i ->
            val d = fromEpochDay(monday + i)
            WeekDay(DAY_LABELS[i], d.iso, d.day)
        }
    }

    fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    fun daysInMonth(year: Int, month: Int): Int = when (month) {
        2 -> if (isLeapYear(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** First and last ISO date of the month containing [iso]. */
    fun monthRange(iso: String): Pair<String, String> {
        val d = parse(iso)
        return SimpleDate(d.year, d.month, 1).iso to SimpleDate(d.year, d.month, daysInMonth(d.year, d.month)).iso
    }

    /** Shifts [iso] by [months], clamping the day (Jan 31 + 1 → Feb 28/29). */
    fun addMonths(iso: String, months: Int): String {
        val d = parse(iso)
        val total = d.year * 12 + (d.month - 1) + months
        val y = total.floorDiv(12)
        val m = total.mod(12) + 1
        return SimpleDate(y, m, minOf(d.day, daysInMonth(y, m))).iso
    }

    /** Monday-first month grid; `null` = padding cell. Always full weeks (35 or 42 cells). */
    fun monthGrid(iso: String): List<MonthCell?> {
        val d = parse(iso)
        val first = toEpochDay(SimpleDate(d.year, d.month, 1))
        val leading = isoDayOfWeek(first) - 1
        val days = daysInMonth(d.year, d.month)
        val cells = ArrayList<MonthCell?>(42)
        repeat(leading) { cells += null }
        for (day in 1..days) cells += MonthCell(SimpleDate(d.year, d.month, day).iso, day)
        while (cells.size % 7 != 0) cells += null
        return cells
    }

    fun monthLabel(iso: String): String = MONTH_SHORT[iso.substring(5, 7).toInt() - 1]

    fun monthTitle(iso: String): String = "${MONTH_FULL[iso.substring(5, 7).toInt() - 1]} ${iso.substring(0, 4)}"

    fun dayOfMonth(iso: String): Int = iso.substring(8, 10).toInt()

    /** e.g. "Thu, Nov 19". */
    /** Epoch millis of a UTC timestamp from the server ("2026-12-04T02:50:52Z"); null if it isn't one. */
    fun epochMillisOf(isoUtc: String): Long? {
        if (isoUtc.length < 19 || isoUtc[10] != 'T') return null
        return try {
            val day = epochOf(isoUtc.take(10))
            val h = isoUtc.substring(11, 13).toInt(); val m = isoUtc.substring(14, 16).toInt(); val sec = isoUtc.substring(17, 19).toInt()
            ((day * 86_400L) + h * 3600L + m * 60L + sec) * 1000L
        } catch (e: Exception) {
            null
        }
    }

    /** "HH:MM" in the device's time zone for a server UTC timestamp ([offset] is injectable for tests). */
    fun localTime(isoUtc: String, offset: (Long) -> Long = ::localOffsetMillis): String {
        val millis = epochMillisOf(isoUtc) ?: return ""
        val local = millis + offset(millis)
        val minutes = (local.mod(86_400_000L) / 60_000L).toInt()
        return "${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"
    }

    /** "4.12. 14:05" in local time (Finnish day.month. order). */
    fun localDateTime(isoUtc: String, offset: (Long) -> Long = ::localOffsetMillis): String {
        val millis = epochMillisOf(isoUtc) ?: return ""
        val d = fromEpochDay((millis + offset(millis)).floorDiv(86_400_000L))
        return "${d.day}.${d.month}. ${localTime(isoUtc, offset)}"
    }

    /** "45 min", "3 h 5 min", "2 d 4 h". */
    fun duration(minutes: Int): String = when {
        minutes < 60 -> "${maxOf(minutes, 0)} min"
        minutes < 24 * 60 -> if (minutes % 60 == 0) "${minutes / 60} h" else "${minutes / 60} h ${minutes % 60} min"
        else -> "${minutes / (24 * 60)} d ${minutes % (24 * 60) / 60} h"
    }

    fun shortLabel(iso: String): String =
        "${DAY_SHORT[isoDayOfWeek(epochOf(iso)) - 1]}, ${monthLabel(iso)} ${dayOfMonth(iso)}"
}
