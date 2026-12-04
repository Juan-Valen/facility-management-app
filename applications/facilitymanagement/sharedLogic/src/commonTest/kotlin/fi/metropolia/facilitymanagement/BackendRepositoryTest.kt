package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.KeyKind
import fi.metropolia.facilitymanagement.data.KeyRing
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.repository.BackendRepository
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Stands in for Juan's server: its own areas and keys, products from the mock catalog. */
private class FakeServer(var up: Boolean, val failing: Boolean = false) : WeCleanRepository by MockRepository() {
    override suspend fun isReachable() = up
    override suspend fun searchProducts(query: String, status: StockStatus?) =
        if (failing) Result.failure(Exception("connect timed out")) else catalog.searchProducts(query, status)
    override suspend fun getAreas() = if (failing) Result.failure(Exception("connect timed out")) else Result.success(
        listOf(Area("1", "Helsinki Central Office", "Helsinki", "Normal", "Not recorded",
            keyRings = listOf(KeyRing("set-1", "Key set 1.1", "Reception", KeyKind.NfcRing, nfcTag = "1234"))))
    )
    override suspend fun getKeys() = Result.success(listOf(KeyItem("set-1", "Key set 1.1", "1234", "Helsinki Central Office")))
    override suspend fun findKeyByTag(uid: String) = Result.success(getKeys().getOrThrow().firstOrNull { it.tag == uid })
}

private val catalog = MockRepository()

class BackendRepositoryTest {
    private var now = 1_800_000_000_000L

    @Test
    fun serverDownFailsWithClearMessageInsteadOfDemoData() = runTest {
        val repo = BackendRepository(FakeServer(up = false, failing = true), MockRepository(), clock = { now })
        assertEquals(SERVER_DOWN, repo.getAreas().exceptionOrNull()?.message)
        assertEquals(SERVER_DOWN, repo.searchProducts("").exceptionOrNull()?.message)
        assertTrue(!repo.isReachable())
    }

    @Test
    fun serverUpUsesServerAreasAndKeys() = runTest {
        val repo = BackendRepository(FakeServer(up = true), MockRepository(), clock = { now })
        assertEquals(listOf("Helsinki Central Office"), repo.getAreas().getOrThrow().map { it.name })
        assertEquals(listOf("set-1"), repo.getKeys().getOrThrow().map { it.id })
    }

    @Test
    fun cartAndCheckoutAreKeptOnTheDeviceAndLowerStock() = runTest {
        val repo = BackendRepository(FakeServer(up = true), MockRepository(), clock = { now })
        val viro = repo.findProductByBarcode("6430012345679").getOrThrow()!!
        repo.addToCart(viro.id, 2).getOrThrow()
        assertEquals(2, repo.getCart().getOrThrow().totalQuantity)
        val order = repo.checkout().getOrThrow()
        assertEquals(2, order.totalQuantity)
        assertTrue(order.createdAt.endsWith("Z"))
        assertTrue(repo.getCart().getOrThrow().isEmpty)
        assertEquals(16, repo.searchProducts(viro.name).getOrThrow().first().stock)
        assertEquals(1, repo.getOrders().getOrThrow().size)
    }

    @Test
    fun cannotOrderMoreThanStock() = runTest {
        val repo = BackendRepository(FakeServer(up = true), MockRepository(), clock = { now })
        val mop = repo.searchProducts("", StockStatus.OutOfStock).getOrThrow().first()
        assertTrue(repo.addToCart(mop.id, 1).isFailure)
    }

    @Test
    fun keyCheckoutIsKeptOnTheDevice() = runTest {
        val repo = BackendRepository(FakeServer(up = true), MockRepository(), clock = { now })
        assertEquals("You", repo.checkoutKey("set-1").getOrThrow().checkedOutBy)
        assertEquals(1, repo.getAreaStats().getOrThrow().keysOut)
        assertTrue(repo.checkoutKey("set-1").isFailure)
        assertNull(repo.returnKey("set-1").getOrThrow().checkedOutBy)
    }

    @Test
    fun keyRingIsVerifiedByItsTag() = runTest {
        val repo = BackendRepository(FakeServer(up = true), MockRepository(), clock = { now })
        repo.getAreas()
        assertTrue(repo.verifyKeyRing("set-1", "1234").getOrThrow().verified)
        assertTrue(!repo.verifyKeyRing("set-1", "9999").getOrThrow().verified)
    }

    @Test
    fun nfcLookupShowsWhoHasTheKeyOnThisDevice() = runTest {
        val repo = BackendRepository(FakeServer(up = true), MockRepository(), clock = { now })
        repo.checkoutKey("set-1").getOrThrow()
        assertEquals("You", repo.findKeyByTag("1234").getOrThrow()!!.checkedOutBy)
        assertNull(repo.findKeyByTag("04FFFFFFFFFFFF").getOrThrow())
    }

    @Test
    fun nfcLookupWhenServerIsDownSaysSo() = runTest {
        val down = object : WeCleanRepository by FakeServer(up = false) {
            override suspend fun findKeyByTag(uid: String) = Result.failure<KeyItem?>(Exception("connect refused"))
        }
        val repo = BackendRepository(down, MockRepository(), clock = { now })
        assertEquals(SERVER_DOWN, repo.findKeyByTag("1234").exceptionOrNull()?.message)
    }
}
