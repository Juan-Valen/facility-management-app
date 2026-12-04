package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.SimpleDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DatesTest {
    @Test
    fun epochRoundTrip() {
        assertEquals(SimpleDate(1970, 1, 1), Dates.fromEpochDay(0))
        assertEquals(SimpleDate(2024, 2, 29), Dates.fromEpochDay(Dates.toEpochDay(SimpleDate(2024, 2, 29))))
        for (d in -1000L..30000L step 37) assertEquals(d, Dates.toEpochDay(Dates.fromEpochDay(d)))
    }

    @Test
    fun weekdaysAndIsoWeeks() {
        val oct24 = Dates.toEpochDay(SimpleDate(2024, 10, 24))
        assertEquals(4, Dates.isoDayOfWeek(oct24)) // Thursday
        assertEquals(43, Dates.isoWeek(oct24))
        assertEquals(1, Dates.isoWeek(Dates.toEpochDay(SimpleDate(2026, 1, 1))))
        assertEquals(53, Dates.isoWeek(Dates.toEpochDay(SimpleDate(2026, 12, 31))))
        val week = Dates.weekOf(oct24)
        assertEquals("2024-10-21", week.first().date)
        assertEquals("SUN", week.last().label)
        assertEquals(27, week.last().dayOfMonth)
        assertEquals("Oct", Dates.monthLabel("2024-10-24"))
    }

    @Test
    fun monthHelpers() {
        assertEquals(29, Dates.daysInMonth(2024, 2))
        assertEquals(28, Dates.daysInMonth(2026, 2))
        assertEquals("2026-02-28", Dates.addMonths("2026-01-31", 1))
        assertEquals("2025-12-15", Dates.addMonths("2026-01-15", -1))
        assertEquals("2026-11-01" to "2026-11-30", Dates.monthRange("2026-11-19"))
        val grid = Dates.monthGrid("2026-11-19") // Nov 1 2026 = Sunday
        assertEquals(42, grid.size)
        assertEquals(null, grid[5])
        assertEquals(1, grid[6]?.dayOfMonth)
        assertEquals("November 2026", Dates.monthTitle("2026-11-19"))
        assertEquals("Thu, Nov 19", Dates.shortLabel("2026-11-19"))
        assertEquals("2027-01-01", Dates.addDays("2026-12-31", 1))
    }

    @Test
    fun serverTimestampsShowInLocalTime() {
        assertEquals("04:50", Dates.localTime("2026-12-04T02:50:52Z") { 2 * 3_600_000L })  // Helsinki winter
        assertEquals("23:10", Dates.localTime("2026-12-04T03:10:00Z") { -4 * 3_600_000L }) // previous day
        assertEquals("", Dates.localTime("yesterday"))
    }
}
