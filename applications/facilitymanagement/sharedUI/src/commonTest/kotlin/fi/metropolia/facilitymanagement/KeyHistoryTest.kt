package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.KeyHistoryEntry
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeyHistoryTest {
    @BeforeTest
    fun setUp() = TestMain.set()

    @AfterTest
    fun tearDown() = TestMain.reset()

    @Test
    fun overdueKeysAreCountedAndFiltered() {
        val vm = KeysViewModel(MockRepository(), MessageBus())
        assertEquals(1, vm.uiState.value.overdueCount) // demo key1
        vm.setFilter(KeyFilter.Overdue)
        assertEquals(listOf("key1"), vm.uiState.value.visibleKeys.map { it.id })
        // Returning it clears the badge.
        vm.returnKey(vm.uiState.value.keys.first { it.id == "key1" })
        assertEquals(0, vm.uiState.value.overdueCount)
    }

    @Test
    fun historyRecordsCheckoutsAndReturnsNewestFirst() = runTest {
        val repo = MockRepository()
        val vm = KeysViewModel(repo, MessageBus())
        val key2 = vm.uiState.value.keys.first { it.id == "key2" }
        vm.checkout(key2)
        vm.returnKey(vm.uiState.value.keys.first { it.id == "key2" })
        vm.checkout(vm.uiState.value.keys.first { it.id == "key2" })

        vm.openHistory(key2)
        val h = assertNotNull(vm.uiState.value.history)
        assertFalse(h.isLoading)
        assertEquals(2, h.entries.size)
        assertNull(h.entries[0].returnedAt) // newest: still out
        assertNotNull(h.entries[1].returnedAt)
        vm.closeHistory()
        assertNull(vm.uiState.value.history)

        // Returning someone else's overdue key: recorded as late, with who returned it.
        vm.returnKey(vm.uiState.value.keys.first { it.id == "key1" })
        val late = repo.getKeyHistory("key1").getOrThrow().first()
        assertTrue(late.late)
        assertEquals("You", late.returnedBy)
    }

    @Test
    fun aSlowHistoryForAClosedSheetIsIgnored() = runTest {
        val gate = CompletableDeferred<Unit>()
        val slow = object : WeCleanRepository by MockRepository() {
            override suspend fun getKeyHistory(keyId: String): Result<List<KeyHistoryEntry>> {
                gate.await()
                return Result.success(listOf(KeyHistoryEntry("1", "Bob", "2026-12-04T08:00:00Z")))
            }
        }
        val vm = KeysViewModel(slow, MessageBus())
        vm.openHistory(KeyItem("key2", "Key Ring #11", "", ""))
        assertTrue(vm.uiState.value.history!!.isLoading)
        vm.closeHistory()
        gate.complete(Unit)
        assertNull(vm.uiState.value.history)
    }

    @Test
    fun dateAndDurationLabels() {
        val helsinkiWinter: (Long) -> Long = { 2 * 3_600_000L }
        assertEquals("4.12. 16:05", Dates.localDateTime("2026-12-04T14:05:00Z", helsinkiWinter))
        assertEquals("5.12. 01:30", Dates.localDateTime("2026-12-04T23:30:00Z", helsinkiWinter)) // next local day
        assertEquals("", Dates.localDateTime("nonsense"))
        assertEquals("45 min", Dates.duration(45))
        assertEquals("3 h", Dates.duration(180))
        assertEquals("3 h 5 min", Dates.duration(185))
        assertEquals("2 d 4 h", Dates.duration(2 * 1440 + 240))
        assertEquals("0 min", Dates.duration(-3))
    }
}
