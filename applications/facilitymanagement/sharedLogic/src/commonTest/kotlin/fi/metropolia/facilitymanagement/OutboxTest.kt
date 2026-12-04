package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.offline.InMemoryBlobStore
import fi.metropolia.facilitymanagement.data.offline.Outbox
import fi.metropolia.facilitymanagement.data.offline.PendingOp
import fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
import fi.metropolia.facilitymanagement.data.repository.ServerError
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutboxTest {
    private val store = InMemoryBlobStore()
    private val outbox = Outbox(store)
    private val down = Result.failure<Unit>(IllegalStateException(SERVER_DOWN))
    private fun permanent(e: Throwable) = e is ServerError && e.status in 400..499

    private fun keyOut(id: String, key: String = "1") = PendingOp.CheckoutKey(id, key, "Set $key")

    @Test
    fun sendsInTheOrderTheyWereMade() = runTest {
        outbox.add(keyOut("a", "1")); outbox.add(PendingOp.ReturnKey("b", "1", "Set 1")); outbox.add(keyOut("c", "2"))
        val sent = mutableListOf<String>()
        val r = outbox.drain({ sent += it.id; Result.success(Unit) }, ::permanent)
        assertEquals(listOf("a", "b", "c"), sent)
        assertEquals(3, r.sent)
        assertTrue(outbox.isEmpty())
    }

    @Test
    fun offlineStopsAndKeepsTheRestForTheNextTry() = runTest {
        outbox.add(keyOut("a")); outbox.add(keyOut("b", "2"))
        var up = false
        val sent = mutableListOf<String>()
        val first = outbox.drain({ if (up) { sent += it.id; Result.success(Unit) } else down }, ::permanent)
        assertEquals(SERVER_DOWN, first.stoppedBy?.message)
        assertEquals(2, outbox.size)
        repeat(10) { outbox.drain({ down }, ::permanent) } // being offline for long never drops anything
        assertEquals(2, outbox.size)
        up = true
        val second = outbox.drain({ sent += it.id; Result.success(Unit) }, ::permanent)
        assertNull(second.stoppedBy)
        assertEquals(listOf("a", "b"), sent)
    }

    @Test
    fun refusedOpsAreDroppedAndReportedWithoutBlockingTheQueue() = runTest {
        outbox.add(keyOut("a")); outbox.add(keyOut("b", "2"))
        val r = outbox.drain({ if (it.id == "a") Result.failure(ServerError(409, "already checked out")) else Result.success(Unit) }, ::permanent)
        assertEquals(1, r.sent)
        assertEquals("a", r.dropped.single().first.id)
        assertEquals("already checked out", r.dropped.single().second)
        assertTrue(outbox.isEmpty())
    }

    @Test
    fun serverErrorsAreRetriedAFewTimesThenDropped() = runTest {
        outbox.add(keyOut("a"))
        val boom = Result.failure<Unit>(ServerError(500, "internal error"))
        repeat(Outbox.MAX_ATTEMPTS - 1) {
            assertTrue(outbox.drain({ boom }, ::permanent).dropped.isEmpty())
            assertEquals(1, outbox.size)
        }
        assertEquals(1, outbox.drain({ boom }, ::permanent).dropped.size)
        assertTrue(outbox.isEmpty())
    }

    @Test
    fun dedupesAndMergesWritesThatReplaceEachOther() {
        outbox.add(keyOut("a")); outbox.add(keyOut("a")) // same client id
        outbox.add(PendingOp.SetCartQuantity("c1", "P1", 1))
        outbox.add(PendingOp.SetCartQuantity("c2", "P1", 3)) // replaces c1
        outbox.add(PendingOp.PlaceOrder("o1", "LOCAL-1"))
        outbox.add(PendingOp.SetCartQuantity("c3", "P1", 2)) // after the order: a new cart, kept
        outbox.add(PendingOp.TickTask("t1", "task", "2026-12-04", "Mop"))
        outbox.add(PendingOp.UntickTask("t2", "task", "2026-12-04", "Mop")) // cancels t1
        outbox.add(PendingOp.TickTask("t3", "task", "2026-12-05", "Mop")) // other day: kept
        assertEquals(listOf("a", "c2", "o1", "c3", "t3"), outbox.ops.value.map { it.id })
    }

    @Test
    fun survivesARestart() {
        outbox.add(keyOut("a")); outbox.add(PendingOp.PlaceOrder("o1", "LOCAL-1"))
        val reopened = Outbox(store)
        assertEquals(outbox.ops.value, reopened.ops.value)
    }
}
