package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.remote.AddToCartRequest
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.KeyVerifyRequest
import fi.metropolia.facilitymanagement.data.remote.SetQuantityRequest
import fi.metropolia.facilitymanagement.data.remote.WeCleanApi
import fi.metropolia.facilitymanagement.data.remote.createHttpClient
import fi.metropolia.facilitymanagement.data.repository.RemoteRepository
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.UserDto
import kotlin.test.AfterTest
import kotlin.test.assertFailsWith
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeCleanApiTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    private val cartJson = """{"items":[{"product":{"id":"PRD-1","barcode":"1","name":"A","description":"d","stock":5},"quantity":2}]}"""

    @BeforeTest
    fun setUp() {
        ApiConfig.baseUrl = "https://test/api/"
        Session.authenticate(UserDto("test", "Test", "")) { "test-token" }
    }

    @AfterTest
    fun clearSession() {
        Session.clear()
        ApiConfig.baseUrl = fi.metropolia.facilitymanagement.data.remote.defaultBaseUrl()
    }

    @Test
    fun remoteRequestsUseCurrentTokenAndStopAfterLogout() = runTest {
        var value = "first"
        Session.authenticate(UserDto("test", "Test", "")) { value }
        var calls = 0
        val client = api { request ->
            calls++
            assertEquals("Bearer $value", request.headers[HttpHeaders.Authorization])
            ok("[]")
        }
        client.getShifts("a", "b")
        value = "second"
        client.getShifts("a", "b")
        Session.clear()
        assertFailsWith<IllegalStateException> { client.getShifts("a", "b") }
        assertEquals(2, calls)
    }

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        WeCleanApi(createHttpClient(MockEngine(handler)))

    private fun MockRequestHandleScope.ok(body: String) = respond(body, HttpStatusCode.OK, jsonHeaders)

    private fun HttpRequestData.bodyText() = (body as TextContent).text

    @Test
    fun getShiftsSendsRange() = runTest {
        val shifts = api { req ->
            assertEquals("/api/shifts", req.url.encodedPath)
            assertEquals("2026-11-16", req.url.parameters["from"])
            assertEquals("2026-11-22", req.url.parameters["to"])
            ok("""[{"id":"s1","date":"2026-11-19","title":"T","employee":"E","type":"Hazardous","time":"7-15","location":"L","extra":1}]""")
        }.getShifts("2026-11-16", "2026-11-22")
        assertEquals("s1", shifts.single().id)
    }

    @Test
    fun searchProductsSendsQueryAndStatus() = runTest {
        api { req ->
            assertEquals("/api/products", req.url.encodedPath)
            assertEquals("glove", req.url.parameters["query"])
            assertEquals("LowStock", req.url.parameters["status"])
            ok("[]")
        }.getProducts(" glove ", StockStatus.LowStock)
    }

    @Test
    fun searchProductsOmitsEmptyParams() = runTest {
        api { req ->
            assertTrue(req.url.parameters.isEmpty())
            ok("[]")
        }.getProducts("", null)
    }

    @Test
    fun cartEndpoints() = runTest {
        val calls = mutableListOf<String>()
        val api = api { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            when (req.url.encodedPath) {
                "/api/cart/checkout" -> ok("""{"id":"ORD-1","status":"PLACED","createdAt":"2026-11-19T10:00:00Z","totalQuantity":2}""")
                else -> {
                    if (req.method == HttpMethod.Post) assertEquals("""{"productId":"PRD-1","quantity":2}""", req.bodyText())
                    if (req.method == HttpMethod.Put) assertEquals("""{"quantity":3}""", req.bodyText())
                    ok(cartJson)
                }
            }
        }
        assertEquals(2, api.addToCart(AddToCartRequest("PRD-1", 2)).totalQuantity)
        api.setCartQuantity("PRD-1", SetQuantityRequest(3))
        api.removeFromCart("PRD-1")
        api.getCart()
        api.clearCart()
        assertEquals("ORD-1", api.checkout().id)
        assertEquals(
            listOf(
                "POST /api/cart/items", "PUT /api/cart/items/PRD-1", "DELETE /api/cart/items/PRD-1",
                "GET /api/cart", "DELETE /api/cart", "POST /api/cart/checkout",
            ),
            calls
        )
    }

    @Test
    fun newEndpointsMatchTheServerAndOmittedFieldsDecode() = runTest {
        val shift = """{"id":"7","date":"2026-03-02","title":"T","employee":"E","employeeId":"3","type":"Normal","time":"08:00 – 12:00","location":"","notes":"","startTime":"08:00","endTime":"12:00","clockedInAt":null,"clockedOutAt":null}"""
        val report = """{"id":"1","areaId":"2","description":"Leak","photoId":null,"reportedBy":"A","createdAt":"x","resolved":false,"resolvedBy":null}"""
        val seen = mutableListOf<String>()
        val client = api { req ->
            seen += "${req.method.value} ${req.url.encodedPath} ${(req.body as? TextContent)?.text.orEmpty()}"
            when {
                req.url.encodedPath.contains("shifts") -> ok(shift)
                req.url.encodedPath.startsWith("/api/tasks") -> ok("""{"areaId":"2","date":"2026-03-02"}""")
                req.url.encodedPath == "/api/dashboard" -> ok("""{"tasks":{"areas":null,"people":[]}}""")
                req.method == HttpMethod.Get -> ok("[$report]")
                else -> ok(report)
            }
        }
        val req = fi.metropolia.facilitymanagement.data.remote.NewShiftRequest("2026-03-02", "T", "3", "Normal", "08:00", "12:00")
        val s = client.updateShift("7", req)
        assertEquals(null, s.areaId) // the server omits areaId when there is none
        assertEquals(null, s.clockedInAt)
        client.clockShift("7", out = false)
        client.clockShift("7", out = true)
        client.editAreaTask("9", null, "up")
        assertEquals(null, client.getReports("2").single().photoId)
        client.createReport("2", "Leak", null)
        client.resolveReport("1")
        assertTrue(client.getDashboard().tasks.areas.isEmpty())
        assertEquals(listOf(
            """PUT /api/shifts/7 {"date":"2026-03-02","title":"T","employeeId":"3","type":"Normal","startTime":"08:00","endTime":"12:00"}""",
            "POST /api/shifts/7/clock-in ",
            "POST /api/shifts/7/clock-out ",
            """PATCH /api/tasks/9 {"move":"up"}""",
            "GET /api/areas/2/reports ",
            """POST /api/areas/2/reports {"description":"Leak"}""",
            "POST /api/reports/1/resolve ",
            "GET /api/dashboard ",
        ), seen)
    }

    @Test
    fun verifyKeyRingPostsBody() = runTest {
        val res = api { req ->
            assertEquals(HttpMethod.Post, req.method)
            assertEquals("/api/keyrings/k1/verify", req.url.encodedPath)
            assertEquals("""{"nfcTag":"NF-1"}""", req.bodyText())
            ok("""{"keyRingId":"k1","verified":true}""")
        }.verifyKeyRing("k1", KeyVerifyRequest("NF-1"))
        assertTrue(res.verified)
    }

    @Test
    fun httpErrorBecomesFailure() = runTest {
        val api = api { respond("""{"message":"boom"}""", HttpStatusCode.InternalServerError, jsonHeaders) }
        assertTrue(RemoteRepository(api).findProductByBarcode("123").isFailure)
    }

    @Test
    fun unknownBarcodeIsNullNotAnError() = runTest {
        val api = api { req ->
            assertEquals("/api/products/barcode/0012345678905", req.url.encodedPath) // UPC-A → EAN-13
            respond("""{"message":"not found"}""", HttpStatusCode.NotFound, jsonHeaders)
        }
        assertEquals(null, RemoteRepository(api).findProductByBarcode("012345678905").getOrThrow())
    }

    @Test
    fun chatEndpoints() = runTest {
        val calls = mutableListOf<String>()
        val msg = """{"id":"m1","conversationId":"c1","senderId":"me","text":"hi","sentAt":1,"status":"Sent","clientId":"local-1","updatedAt":1}"""
        val api = api { req ->
            calls += "${req.method.value} ${req.url.encodedPath}${if (req.url.parameters.isEmpty()) "" else "?" + req.url.encodedQuery}"
            when {
                req.url.encodedPath.endsWith("/read") -> ok("")
                req.method == HttpMethod.Post && req.url.encodedPath.endsWith("/messages") -> {
                    assertEquals("""{"text":"hi","clientId":"local-1"}""", req.bodyText())
                    ok(msg)
                }
                req.url.encodedPath.endsWith("/messages") -> ok("[$msg]")
                req.method == HttpMethod.Post -> ok("""{"id":"c1","participant":{"id":"u1","name":"A","role":"Worker"}}""")
                else -> ok("[]")
            }
        }
        api.getConversations()
        api.startConversation(fi.metropolia.facilitymanagement.data.remote.StartChatRequest("u1"))
        assertEquals("local-1", api.sendMessage("c1", fi.metropolia.facilitymanagement.data.remote.SendMessageRequest("hi", "local-1")).clientId)
        assertEquals(1, api.getMessages("c1", afterMillis = 42).size)
        api.markRead("c1")
        assertEquals(
            listOf(
                "GET /api/chat/conversations", "POST /api/chat/conversations", "POST /api/chat/conversations/c1/messages",
                "GET /api/chat/conversations/c1/messages?after=42", "POST /api/chat/conversations/c1/read",
            ),
            calls
        )
    }

    @Test
    fun localDevServerGetsDevUserHeaderButNoToken() = runTest {
        ApiConfig.baseUrl = "http://localhost:8080/api/"
        ApiConfig.allowLocalHttp = true
        try {
            Session.authenticate(UserDto("id", "sam@weclean.fi", "")) { "secret-token" }
            api { req ->
                assertEquals("sam@weclean.fi", req.headers[ApiConfig.DEV_USER_HEADER])
                assertEquals(null, req.headers[HttpHeaders.Authorization])
                ok("[]")
            }.getKeys()
        } finally {
            ApiConfig.allowLocalHttp = false
        }
    }

    @Test
    fun remoteServerNeverGetsDevUserHeader() = runTest {
        Session.authenticate(UserDto("id", "sam@weclean.fi", "")) { "tok" }
        api { req ->
            assertEquals(null, req.headers[ApiConfig.DEV_USER_HEADER])
            ok("[]")
        }.getKeys()
    }

    @Test
    fun keyByTagNotFoundIsNull() = runTest {
        val repo = RemoteRepository(api { req ->
            assertEquals("/api/keys/by-tag/04FFFFFFFFFFFF", req.url.encodedPath)
            respond("""{"message":"unknown tag"}""", HttpStatusCode.NotFound, jsonHeaders)
        })
        assertEquals(null, repo.findKeyByTag("04FFFFFFFFFFFF").getOrThrow())
    }

    @Test
    fun registerKeyTagSendsUid() = runTest {
        val key = api { req ->
            assertEquals(HttpMethod.Put, req.method)
            assertEquals("/api/keys/7/tag", req.url.encodedPath)
            assertEquals("""{"uid":"04A23B1C5D6E80"}""", req.bodyText())
            ok("""{"id":"7","name":"K","tag":"04A23B1C5D6E80","area":"A"}""")
        }.registerKeyTag("7", fi.metropolia.facilitymanagement.data.remote.RegisterTagRequest("04A23B1C5D6E80"))
        assertEquals("04A23B1C5D6E80", key.tag)
    }
}
