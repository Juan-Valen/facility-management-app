package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.UserDto
import fi.metropolia.facilitymanagement.data.remote.retrofit.RetrofitClient
import fi.metropolia.facilitymanagement.data.repository.ApiHttpException
import fi.metropolia.facilitymanagement.data.repository.RetrofitRepository
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Retrofit stack tested offline: a fake interceptor answers instead of the network. */
class RetrofitRepositoryTest {
    private val requests = mutableListOf<Request>()
    private var nextBody = "[]"
    private var nextCode = 200

    private val fakeServer = Interceptor { chain ->
        requests += chain.request()
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(nextCode)
            .message("mock")
            .body(nextBody.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private lateinit var repo: RetrofitRepository

    @BeforeTest
    fun setUp() {
        ApiConfig.baseUrl = "https://test/api/"
        Session.authenticate(UserDto("u1", "Tester", "")) { "test-token" }
        repo = RetrofitRepository(RetrofitClient.create(client = RetrofitClient.okHttpClient(fakeServer)))
    }

    @AfterTest
    fun tearDown() = Session.clear()

    private fun Request.bodyText() = Buffer().also { body?.writeTo(it) }.readUtf8()

    @Test
    fun shiftsSendRangeAndBearerToken() = runTest {
        nextBody = """[{"id":"s1","date":"2026-11-19","title":"T","employee":"E","type":"Normal","time":"7-15","location":"L","extra":1}]"""
        val shifts = repo.getShifts("2026-11-16", "2026-11-22").getOrThrow()
        assertEquals("s1", shifts.single().id)
        val req = requests.single()
        assertEquals("/api/shifts", req.url.encodedPath)
        assertEquals("2026-11-16", req.url.queryParameter("from"))
        assertEquals("Bearer test-token", req.header("Authorization"))
    }

    @Test
    fun productSearchOmitsEmptyParams() = runTest {
        repo.searchProducts("", null).getOrThrow()
        repo.searchProducts(" glove ", StockStatus.LowStock).getOrThrow()
        assertEquals(0, requests[0].url.querySize)
        assertEquals("glove", requests[1].url.queryParameter("query"))
        assertEquals("LowStock", requests[1].url.queryParameter("status"))
    }

    @Test
    fun cartCallsUseRightMethodsAndBodies() = runTest {
        nextBody = """{"items":[{"product":{"id":"PRD-1","barcode":"1","name":"A","description":"d","stock":5},"quantity":2}]}"""
        assertEquals(2, repo.addToCart("PRD-1", 2).getOrThrow().totalQuantity)
        repo.setCartQuantity("PRD-1", 3).getOrThrow()
        repo.removeFromCart("PRD-1").getOrThrow()
        assertEquals(
            listOf("POST /api/cart/items", "PUT /api/cart/items/PRD-1", "DELETE /api/cart/items/PRD-1"),
            requests.map { "${it.method} ${it.url.encodedPath}" }
        )
        assertEquals("""{"productId":"PRD-1","quantity":2}""", requests[0].bodyText())
        assertEquals("""{"quantity":3}""", requests[1].bodyText())
    }

    @Test
    fun pathSegmentsAreEncoded() = runTest {
        nextBody = """{"id":"x","barcode":"A/B","name":"n","description":"d","stock":1}"""
        repo.findProductByBarcode("A/B").getOrThrow()
        assertEquals("/api/products/barcode/A%2FB", requests.single().url.encodedPath)
    }

    @Test
    fun httpErrorKeepsStatusCode() = runTest {
        nextCode = 409
        nextBody = """{"message":"Only 6 in stock"}"""
        val error = repo.addToCart("PRD-1", 99).exceptionOrNull()
        assertIs<ApiHttpException>(error)
        assertEquals(409, error.code)
        assertTrue(error.body!!.contains("Only 6"))
    }

    @Test
    fun plainHttpIsRejectedForAuthenticatedCalls() = runTest {
        ApiConfig.baseUrl = "http://test/api/"
        val insecure = RetrofitRepository(RetrofitClient.create(client = RetrofitClient.okHttpClient(fakeServer)))
        assertTrue(insecure.getKeys().isFailure)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun nfcTagLookupAndRegistration() = runTest {
        nextBody = """{"id":"1","name":"Key set 1.1","tag":"04A23B1C5D6E80","area":"HQ","checkedOutBy":null}"""
        assertEquals("1", repo.findKeyByTag("04A23B1C5D6E80").getOrThrow()!!.id)
        repo.registerKeyTag("1", "04A23B1C5D6E80").getOrThrow()
        assertEquals(listOf("GET /api/keys/by-tag/04A23B1C5D6E80", "PUT /api/keys/1/tag"), requests.map { "${it.method} ${it.url.encodedPath}" })
        assertEquals("""{"uid":"04A23B1C5D6E80"}""", requests[1].bodyText())
        nextCode = 404
        nextBody = """{"message":"unknown tag"}"""
        assertEquals(null, repo.findKeyByTag("04FFFFFFFFFFFF").getOrThrow())
        nextCode = 409
        assertIs<ApiHttpException>(repo.registerKeyTag("2", "04A23B1C5D6E80").exceptionOrNull())
    }
}
