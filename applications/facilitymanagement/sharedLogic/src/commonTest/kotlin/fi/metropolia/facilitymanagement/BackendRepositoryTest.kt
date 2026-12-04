package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.repository.BackendRepository
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
import fi.metropolia.facilitymanagement.data.repository.ServerError
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Stands in for the server: the mock implements the same rules (stock limits, checkouts…). */
private class FakeServer(var up: Boolean, val failing: Boolean = false) : WeCleanRepository by MockRepository() {
    override suspend fun isReachable() = up
    override suspend fun searchProducts(query: String, status: StockStatus?) =
        if (failing) Result.failure(Exception("connect timed out")) else Result.success(emptyList<fi.metropolia.facilitymanagement.data.Product>())
    override suspend fun getAreas() = Result.failure<List<fi.metropolia.facilitymanagement.data.Area>>(Exception("connect timed out"))
}

class BackendRepositoryTest {
    @Test
    fun serverDownFailsWithClearMessageInsteadOfDemoData() = runTest {
        val repo = BackendRepository(FakeServer(up = false, failing = true))
        assertEquals(SERVER_DOWN, repo.getAreas().exceptionOrNull()?.message)
        assertEquals(SERVER_DOWN, repo.searchProducts("").exceptionOrNull()?.message)
        assertTrue(!repo.isReachable())
    }

    @Test
    fun cartCheckoutAndKeysGoToTheServer() = runTest {
        val repo = BackendRepository(FakeServer(up = true))
        val p = MockRepository().searchProducts("").getOrThrow().first { it.stock > 2 }
        repo.addToCart(p.id, 2).getOrThrow()
        assertEquals(2, repo.checkout().getOrThrow().totalQuantity)
        assertEquals(1, repo.getOrders().getOrThrow().size)
        val key = repo.getKeys().getOrThrow().first { it.checkedOutBy == null }
        assertTrue(repo.checkoutKey(key.id).getOrThrow().checkedOutBy != null)
        assertNull(repo.returnKey(key.id).getOrThrow().checkedOutBy)
    }

    @Test
    fun httpErrorsCarryTheServerMessage() = runTest {
        val ktor = object : WeCleanRepository by FakeServer(up = true) {
            override suspend fun addToCart(productId: String, quantity: Int) = Result.failure<fi.metropolia.facilitymanagement.data.Cart>(
                Exception("Client request(POST http://10.0.2.2:8080/api/cart/items) invalid: 409 Conflict. Text: \"{\"message\":\"only 3 in stock\"}\""))
        }
        val e = BackendRepository(ktor).addToCart("PRD-1", 9).exceptionOrNull()
        assertIs<ServerError>(e)
        assertEquals(409, e.status)
        assertEquals("Only 3 in stock", e.message)

        val retrofit = ServerError.from(Exception("HTTP 404: {\"message\":\"unknown key set\"}"))!!
        assertEquals(404, retrofit.status)
        assertNull(ServerError.from(Exception("connect timed out")))
    }

    @Test
    fun nfcLookupWhenServerIsDownSaysSo() = runTest {
        val down = object : WeCleanRepository by FakeServer(up = false) {
            override suspend fun findKeyByTag(uid: String) = Result.failure<KeyItem?>(Exception("connect refused"))
        }
        assertEquals(SERVER_DOWN, BackendRepository(down).findKeyByTag("1234").exceptionOrNull()?.message)
    }
}
