package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.Checklist
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.offline.InMemoryBlobStore
import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest
import fi.metropolia.facilitymanagement.data.offline.OfflineRepository
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
import fi.metropolia.facilitymanagement.data.repository.ServerError
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The mock as "server", with a plug to pull. Counts calls with a client id to check idempotency. */
private class FlakyServer(val real: MockRepository = MockRepository()) : WeCleanRepository by real {
    var up = true
    val keyClientIds = mutableListOf<String?>()
    val orderClientIds = mutableListOf<String?>()
    private fun <T> down() = Result.failure<T>(IllegalStateException(SERVER_DOWN))
    /** Like BackendRepository: the mock's "409 …" failures become ServerErrors. */
    private suspend fun <T> online(block: suspend () -> Result<T>): Result<T> = if (!up) down() else block().recoverCatching { e ->
        val code = e.message?.take(3)?.toIntOrNull() ?: throw e
        throw ServerError(code, e.message!!.drop(4))
    }

    override suspend fun isReachable() = up
    override suspend fun getKeys() = online { real.getKeys() }
    override suspend fun findKeyByTag(uid: String) = online { real.findKeyByTag(uid) }
    override suspend fun checkoutKey(keyId: String, clientId: String?) = online { keyClientIds += clientId; real.checkoutKey(keyId, clientId) }
    override suspend fun returnKey(keyId: String) = online { real.returnKey(keyId) }
    override suspend fun searchProducts(query: String, status: StockStatus?) = online { real.searchProducts(query, status) }
    override suspend fun getCart() = online { real.getCart() }
    override suspend fun addToCart(productId: String, quantity: Int) = online { real.addToCart(productId, quantity) }
    override suspend fun setCartQuantity(productId: String, quantity: Int) = online { real.setCartQuantity(productId, quantity) }
    override suspend fun checkout(clientId: String?) = online { orderClientIds += clientId; real.checkout(clientId) }
    override suspend fun getOrders() = online { real.getOrders() }
    override suspend fun getChecklist(areaId: String, date: String?) = online { real.getChecklist(areaId, date) }
    override suspend fun tickTask(taskId: String, date: String, note: String?, photoId: String?) = online { real.tickTask(taskId, date, note, photoId) }
    override suspend fun untickTask(taskId: String, date: String) = online { real.untickTask(taskId, date) }
    override suspend fun getShifts(from: String, to: String) = online { real.getShifts(from, to) }
    override suspend fun createShift(request: NewShiftRequest) = online { real.createShift(request) }
    override suspend fun updateShift(id: String, request: NewShiftRequest) = online { real.updateShift(id, request) }
    override suspend fun deleteShift(id: String) = online { real.deleteShift(id) }
    override suspend fun editAreaTask(taskId: String, title: String?, move: String?) = online { real.editAreaTask(taskId, title, move) }
}

class OfflineRepositoryTest {
    private val server = FlakyServer()
    private val store = InMemoryBlobStore()
    private var ids = 0
    private val repo = OfflineRepository(server, store, newId = { "id${++ids}" })

    @Test
    fun readsComeFromTheCacheWhenOffline() = runTest {
        val online = repo.getKeys().getOrThrow()
        assertFalse(repo.offline.value)
        server.up = false
        assertEquals(online, repo.getKeys().getOrThrow())
        assertTrue(repo.offline.value)
        // NFC look-up by tag works offline from the cached key sets.
        assertEquals("key2", repo.findKeyByTag("04:a2:3b:1c:5d:6e:80").getOrThrow()?.id)
        // Never loaded → still a clear connection error, not empty data.
        assertEquals(SERVER_DOWN, repo.getOrders().exceptionOrNull()?.message)
    }

    @Test
    fun keyCheckoutQueuedOfflineIsSentOnceWithItsClientId() = runTest {
        repo.getKeys()
        server.up = false
        val local = repo.checkoutKey("key2").getOrThrow()
        assertEquals("You", local.checkedOutBy)
        assertEquals(1, repo.pendingChanges.value)
        assertEquals("You", repo.getKeys().getOrThrow().first { it.id == "key2" }.checkedOutBy) // cache updated
        assertFalse(repo.syncNow())

        server.up = true
        assertTrue(repo.syncNow())
        assertEquals(0, repo.pendingChanges.value)
        assertEquals(listOf<String?>("id1"), server.keyClientIds)
        assertEquals("You", server.real.getKeys().getOrThrow().first { it.id == "key2" }.checkedOutBy)
        // The same op sent again (e.g. the reply was lost) is not a second checkout.
        assertTrue(server.real.checkoutKey("key2", "id1").isSuccess)
    }

    @Test
    fun ordersPlacedOfflineAreQueuedAndReplacedByTheRealOne() = runTest {
        repo.searchProducts("")
        repo.getCart(); repo.getOrders()
        server.up = false
        repo.addToCart("PRD-1105", 2)
        repo.addToCart("PRD-1105", 1) // merged into one "set quantity 3"
        val queued = repo.checkout().getOrThrow()
        assertTrue(queued.isQueued)
        assertEquals(3, queued.totalQuantity)
        assertTrue(repo.getCart().getOrThrow().isEmpty)
        assertEquals(117, repo.searchProducts("").getOrThrow().first { it.id == "PRD-1105" }.stock) // shown as taken
        assertEquals(2, repo.pendingChanges.value)

        server.up = true
        val orders = repo.getOrders().getOrThrow() // reading syncs first
        assertEquals(0, repo.pendingChanges.value)
        assertEquals(1, server.orderClientIds.size)
        assertFalse(orders.first().isQueued)
        assertEquals(3, orders.first().totalQuantity)
    }

    @Test
    fun refusedWritesAreReportedAndTheRestStillSyncs() = runTest(UnconfinedTestDispatcher()) {
        val problems = mutableListOf<String>()
        val job = launch { repo.problems.toList(problems) }
        repo.getKeys()
        server.up = false
        repo.checkoutKey("key2")
        repo.returnKey("key1")
        server.up = true
        server.real.checkoutKey("key2", "someone-else") // someone else took it meanwhile
        assertTrue(repo.syncNow())
        assertEquals(1, problems.size)
        assertTrue(problems.single().startsWith("Key Ring #11 check-out couldn't be saved"), problems.single())
        assertNull(server.real.getKeys().getOrThrow().first { it.id == "key1" }.checkedOutBy)
        job.cancel()
    }

    @Test
    fun taskTicksWorkOfflineAndCancelOut() = runTest {
        val date = "2026-12-04"
        repo.getChecklist("a1", date)
        server.up = false
        val ticked = repo.tickTask("a1-t1", date).getOrThrow()
        assertEquals(1, ticked.done)
        assertTrue(ticked.tasks.first { it.id == "a1-t1" }.done)
        repo.tickTask("a1-t2", date)
        repo.untickTask("a1-t2", date) // cancels the queued tick
        assertEquals(1, repo.pendingChanges.value)
        assertEquals(1, repo.getChecklist("a1", date).getOrThrow().done)
        // Notes/photos need the server.
        assertEquals(SERVER_DOWN, repo.tickTask("a1-t3", date, note = "x").exceptionOrNull()?.message)

        server.up = true
        assertTrue(repo.syncNow())
        val real = server.real.getChecklist("a1", date).getOrThrow()
        assertEquals(listOf("a1-t1"), real.tasks.filter { it.done }.map { it.id })
    }

    @Test
    fun onlineWritesGoStraightThrough() = runTest {
        repo.getKeys()
        assertEquals("You", repo.checkoutKey("key2").getOrThrow().checkedOutBy)
        assertEquals(0, repo.pendingChanges.value)
        assertEquals(listOf<String?>("id1"), server.keyClientIds) // a client id even online: a lost reply can be retried
        // A server "no" while online is not queued.
        assertEquals(409, (repo.checkoutKey("key1").exceptionOrNull() as ServerError).status)
        assertEquals(0, repo.pendingChanges.value)
    }

    @Test
    fun theQueueSurvivesARestart() = runTest {
        repo.getKeys()
        server.up = false
        repo.checkoutKey("key2")
        val reopened = OfflineRepository(server, store)
        assertEquals(1, reopened.pendingChanges.value)
        server.up = true
        assertTrue(reopened.syncNow())
        assertEquals("You", server.real.getKeys().getOrThrow().first { it.id == "key2" }.checkedOutBy)
    }

    @Test
    fun shiftAndTaskWritesUpdateTheCacheAndFailClearlyOffline() = runTest {
        val day = "2026-03-02"
        repo.getShifts(day, day)
        val made = repo.createShift(NewShiftRequest(day, "Lobby", "u1", "Normal", "08:00", "12:00")).getOrThrow()
        repo.updateShift(made.id, NewShiftRequest(day, "Lobby", "u1", "Normal", "09:00", "12:00")).getOrThrow()
        val checklist = repo.getChecklist("a1").getOrThrow()
        val task = checklist.tasks.first()
        repo.editAreaTask(task.id, title = "Renamed").getOrThrow()
        server.up = false
        assertEquals("09:00", repo.getShifts(day, day).getOrThrow().single { it.id == made.id }.startTime)
        assertEquals("Renamed", repo.getChecklist("a1", checklist.date).getOrThrow().tasks.first().title)
        // Planning needs the server: a clear error and nothing queued.
        assertEquals(SERVER_DOWN, repo.deleteShift(made.id).exceptionOrNull()?.message)
        assertEquals(SERVER_DOWN, repo.editAreaTask(task.id, move = "down").exceptionOrNull()?.message)
        assertEquals(0, repo.pendingChanges.value)
        server.up = true
        repo.deleteShift(made.id).getOrThrow()
        server.up = false
        assertTrue(repo.getShifts(day, day).getOrThrow().none { it.id == made.id })
    }
}
