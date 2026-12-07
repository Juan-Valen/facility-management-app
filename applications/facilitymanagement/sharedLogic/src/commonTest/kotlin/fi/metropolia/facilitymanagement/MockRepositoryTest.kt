package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.UserDto
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The mock behaves like the Go server (ops.go) for shifts. */
class MockRepositoryTest {
    private val repo = MockRepository()
    private fun req(emp: String, start: String, end: String, date: String = "2026-03-02", weeks: Int = 0) =
        NewShiftRequest(date, "Lobby", emp, "Normal", start, end, repeatWeeks = weeks)

    @AfterTest
    fun tearDown() = Session.clear()

    @Test
    fun overlappingShiftsAre409IncludingRepeatsButNotTheShiftItself() = runTest {
        val first = repo.createShift(req("u1", "08:00", "12:00")).getOrThrow()
        assertTrue(repo.createShift(req("u1", "11:00", "13:00")).exceptionOrNull()?.message!!.startsWith("409"))
        assertTrue(repo.createShift(req("u1", "09:00", "10:00", date = "2026-02-23", weeks = 1)).exceptionOrNull()?.message!!.startsWith("409"))
        repo.createShift(req("u1", "12:00", "14:00")).getOrThrow() // touching is fine
        repo.createShift(req("u2", "08:00", "12:00")).getOrThrow() // someone else
        repo.updateShift(first.id, req("u1", "07:00", "11:00")).getOrThrow() // overlaps only itself
        assertTrue(repo.createShift(req("u1", "08:00", "09:00", weeks = 13)).exceptionOrNull()?.message!!.startsWith("400"))
    }

    @Test
    fun anEditedShiftStaysVisible() = runTest {
        val s = repo.createShift(req("u1", "08:00", "12:00")).getOrThrow()
        repo.updateShift(s.id, req("u1", "09:00", "12:00")).getOrThrow()
        assertEquals("09:00", repo.getShifts("2026-03-02", "2026-03-02").getOrThrow().single { it.id == s.id }.startTime)
    }

    @Test
    fun onlyTheOwnerClocksInAndTheTimesAreKept() = runTest {
        val s = repo.createShift(req("u1", "08:00", "12:00")).getOrThrow()
        Session.user = UserDto("u2", "David Kim", "Worker")
        assertTrue(repo.clockShift(s.id, out = false).exceptionOrNull()?.message!!.startsWith("409"))
        Session.user = UserDto("u1", "Aino Virtanen", "Worker")
        assertTrue(repo.clockShift(s.id, out = true).exceptionOrNull()?.message!!.startsWith("409")) // out before in
        repo.clockShift(s.id, out = false).getOrThrow()
        assertTrue(repo.clockShift(s.id, out = false).isFailure) // in once
        assertNotNull(repo.getShifts("2026-03-02", "2026-03-02").getOrThrow().single { it.id == s.id }.clockedInAt)
    }
}
