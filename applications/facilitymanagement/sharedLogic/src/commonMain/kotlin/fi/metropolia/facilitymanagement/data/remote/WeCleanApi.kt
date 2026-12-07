package fi.metropolia.facilitymanagement.data.remote

import fi.metropolia.facilitymanagement.data.ProblemReport
import io.ktor.client.request.patch
import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.AppNotification
import fi.metropolia.facilitymanagement.data.Checklist
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.Shift
import fi.metropolia.facilitymanagement.data.StockStatus
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.Url
import io.ktor.http.URLProtocol
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.delete
import io.ktor.client.request.get
import fi.metropolia.facilitymanagement.data.Dashboard
import fi.metropolia.facilitymanagement.data.KeyHistoryEntry
import fi.metropolia.facilitymanagement.data.Restock
import io.ktor.client.request.header

import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/** Native clients use MSAL to acquire a backend token; the legacy login endpoint returns one directly. */
/** Header that makes a retried write (offline queue) return its first result. */
const val IDEMPOTENCY_KEY = "Idempotency-Key"

object Session {
    internal var accessToken: (suspend () -> String)? = null
    var token: String? = null
    var user: UserDto? = null

    fun authenticate(identity: UserDto, provider: suspend () -> String) {
        clear()
        user = identity
        accessToken = provider
    }

    fun clear() {
        accessToken = null
        token = null
        user = null
    }
}

private val ApiAuthorization = createClientPlugin("WeCleanAuthorization") {
    onRequest { request, _ ->
        val base = Url(ApiConfig.baseUrl)
        val target = request.url.build()
        require(target.protocol == base.protocol && target.host == base.host && target.port == base.port &&
            target.encodedPath.startsWith(base.encodedPath)) { "Unexpected API destination" }
        val path = target.encodedPath
        val open = path == base.encodedPath + Endpoints.LOGIN || path == base.encodedPath + Endpoints.HEALTH
        // Debug builds may use a local dev server over plain HTTP, without a token (never send one over HTTP).
        val localDev = target.protocol != URLProtocol.HTTPS && ApiConfig.isLocalDevServer(target.protocol.name, target.host)
        if (localDev) ApiConfig.devUserHeader()?.let { request.headers.append(ApiConfig.DEV_USER_HEADER, it) }
        if (!open && !localDev) {
            require(target.protocol == URLProtocol.HTTPS) { "Authenticated API requests require HTTPS" }
            val provider = Session.accessToken
            val bearer = provider?.invoke() ?: Session.token
            check(provider === Session.accessToken) { "The signed-in account changed" }
            check(!bearer.isNullOrBlank()) { "Sign in to access the WeClean API" }
            request.headers.append(HttpHeaders.Authorization, "Bearer $bearer")
        }
    }
}

val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * Shared Ktor client. Engine is picked per platform from the classpath
 * (OkHttp on Android, Darwin on iOS); pass [engine] for tests (MockEngine).
 */
fun createHttpClient(engine: HttpClientEngine? = null): HttpClient {
    val config: HttpClientConfig<*>.() -> Unit = {
        followRedirects = false
        install(ApiAuthorization)
        expectSuccess = true // non-2xx → ClientRequestException / ServerResponseException
        install(ContentNegotiation) { json(ApiJson) }
        install(HttpTimeout) {
            requestTimeoutMillis = ApiConfig.TIMEOUT_MS
            connectTimeoutMillis = ApiConfig.TIMEOUT_MS
        }
        defaultRequest {
            url(ApiConfig.baseUrl)
            contentType(ContentType.Application.Json)
        }
    }
    return if (engine != null) HttpClient(engine, config) else HttpClient(config)
}

/** One function per REST endpoint. See backlog/API_CONTRACT.md. */
class WeCleanApi(private val client: HttpClient = createHttpClient()) {

    // Auth
    suspend fun login(request: LoginRequest): LoginResponse =
        client.post(Endpoints.LOGIN) { setBody(request) }.body<LoginResponse>().also {
            Session.clear()
            Session.token = it.token
            Session.user = it.user
        }

    // Signed-in user & roles
    suspend fun getMe(): Me = client.get(Endpoints.ME).body()
    suspend fun getUsers(): List<UserSummary> = client.get(Endpoints.USERS).body()
    suspend fun setUserRole(id: String, role: String) {
        client.put(Endpoints.userRole(id)) { setBody(RoleRequest(role)) }
    }
    suspend fun getRoleChanges(): List<fi.metropolia.facilitymanagement.data.RoleChange> = client.get(Endpoints.ROLE_CHANGES).body()

    // Shifts
    suspend fun createShift(request: NewShiftRequest): Shift = client.post(Endpoints.SHIFTS) { setBody(request) }.body()
    suspend fun updateShift(id: String, request: NewShiftRequest): Shift = client.put(Endpoints.shift(id)) { setBody(request) }.body()
    suspend fun clockShift(id: String, out: Boolean): Shift = client.post(Endpoints.shiftClock(id, out)).body()
    suspend fun deleteShift(id: String) {
        client.delete(Endpoints.shift(id))
    }

    suspend fun getShifts(from: String, to: String): List<Shift> =
        client.get(Endpoints.SHIFTS) {
            parameter("from", from)
            parameter("to", to)
        }.body()

    suspend fun getShift(id: String): Shift = client.get(Endpoints.shift(id)).body()

    // Products
    suspend fun getProducts(query: String? = null, status: StockStatus? = null): List<Product> =
        client.get(Endpoints.PRODUCTS) {
            if (!query.isNullOrBlank()) parameter("query", query.trim())
            if (status != null) parameter("status", status.name)
        }.body()

    suspend fun getProduct(id: String): Product = client.get(Endpoints.product(id)).body()

    /** true if the server answers `GET health` within [timeoutMs]. */
    suspend fun isReachable(timeoutMs: Long = 2_000): Boolean = try {
        withTimeoutOrNull(timeoutMs) { client.get(Endpoints.HEALTH).status.isSuccess() } ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    suspend fun getProductByBarcode(barcode: String): Product =
        client.get(Endpoints.productByBarcode(barcode)).body()

    suspend fun createProduct(request: NewProductRequest): Product =
        client.post(Endpoints.PRODUCTS) { setBody(request) }.body()

    // Cart
    suspend fun getCart(): Cart = client.get(Endpoints.CART).body()

    suspend fun addToCart(request: AddToCartRequest): Cart =
        client.post(Endpoints.CART_ITEMS) { setBody(request) }.body()

    suspend fun setCartQuantity(productId: String, request: SetQuantityRequest): Cart =
        client.put(Endpoints.cartItem(productId)) { setBody(request) }.body()

    suspend fun removeFromCart(productId: String): Cart = client.delete(Endpoints.cartItem(productId)).body()

    suspend fun clearCart(): Cart = client.delete(Endpoints.CART).body()

    suspend fun checkout(clientId: String? = null): OrderSummary =
        client.post(Endpoints.CART_CHECKOUT) { if (clientId != null) header(IDEMPOTENCY_KEY, clientId) }.body()

    // Orders
    suspend fun getOrders(): List<OrderSummary> = client.get(Endpoints.ORDERS).body()
    suspend fun getPendingOrders(): List<OrderSummary> = client.get(Endpoints.ORDERS_PENDING).body()

    // Stock alerts & reorder (part 9)
    suspend fun getLowStock(): List<Product> = client.get(Endpoints.PRODUCTS_LOW_STOCK).body()
    suspend fun getDashboard(): Dashboard = client.get(Endpoints.DASHBOARD).body()
    suspend fun setMinStock(productId: String, minStock: Int): Product =
        client.put(Endpoints.minStock(productId)) { setBody(MinStockRequest(minStock)) }.body()
    suspend fun receiveRestock(request: RestockRequest): Restock = client.post(Endpoints.RESTOCKS) { setBody(request) }.body()
    suspend fun approveOrder(id: String): OrderSummary = client.post(Endpoints.orderApprove(id)).body()
    suspend fun rejectOrder(id: String): OrderSummary = client.post(Endpoints.orderReject(id)).body()

    // Areas
    suspend fun getAreas(): List<Area> = client.get(Endpoints.AREAS).body()

    suspend fun getAreaStats(): AreaStats = client.get(Endpoints.AREA_STATS).body()

    suspend fun logAudit(areaId: String, request: AuditRequest): AuditResponse =
        client.post(Endpoints.areaAudits(areaId)) { setBody(request) }.body()

    suspend fun verifyKeyRing(keyRingId: String, request: KeyVerifyRequest): KeyVerifyResponse =
        client.post(Endpoints.keyRingVerify(keyRingId)) { setBody(request) }.body()

    // Notifications
    suspend fun registerDevice(request: DeviceRequest) {
        client.post(Endpoints.DEVICES) { setBody(request) }
    }
    suspend fun unregisterDevice(request: DeviceRequest) {
        client.delete(Endpoints.DEVICES) { setBody(request) }
    }
    suspend fun getNotifications(after: String?): List<AppNotification> =
        client.get(Endpoints.NOTIFICATIONS) { if (after != null) parameter("after", after) }.body()
    suspend fun markNotificationsRead(request: ReadNotificationsRequest) {
        client.post(Endpoints.NOTIFICATIONS_READ) { setBody(request) }
    }

    // Task checklists
    suspend fun getChecklist(areaId: String, date: String?): Checklist =
        client.get(Endpoints.areaTasks(areaId)) { if (date != null) parameter("date", date) }.body()
    suspend fun addAreaTask(areaId: String, request: AddTaskRequest): Checklist =
        client.post(Endpoints.areaTasks(areaId)) { setBody(request) }.body()
    suspend fun removeAreaTask(taskId: String) {
        client.delete(Endpoints.task(taskId))
    }
    suspend fun editAreaTask(taskId: String, title: String?, move: String?): Checklist =
        client.patch(Endpoints.task(taskId)) { setBody(EditTaskRequest(title, move)) }.body()
    suspend fun assignTask(taskId: String, userId: String?): Checklist =
        client.put(Endpoints.taskAssignee(taskId)) { setBody(AssignTaskRequest(userId)) }.body()
    suspend fun tickTask(taskId: String, request: TickTaskRequest): Checklist =
        client.post(Endpoints.taskDone(taskId)) { setBody(request) }.body()
    suspend fun untickTask(taskId: String, date: String): Checklist =
        client.delete(Endpoints.taskDone(taskId)) { parameter("date", date) }.body()
    suspend fun uploadTaskPhoto(jpeg: ByteArray): TaskPhotoResponse =
        client.post(Endpoints.TASK_PHOTOS) {
            contentType(ContentType.Image.JPEG)
            setBody(jpeg)
        }.body()
    suspend fun downloadTaskPhoto(id: String): ByteArray = client.get(Endpoints.taskPhoto(id)).body()

    // Problem reports
    suspend fun getReports(areaId: String): List<ProblemReport> = client.get(Endpoints.areaReports(areaId)).body()
    suspend fun createReport(areaId: String, description: String, photoId: String?): ProblemReport =
        client.post(Endpoints.areaReports(areaId)) { setBody(NewReportRequest(description, photoId)) }.body()
    suspend fun resolveReport(id: String): ProblemReport = client.post(Endpoints.resolveReport(id)).body()

    // Keys
    suspend fun getKeys(): List<KeyItem> = client.get(Endpoints.KEYS).body()

    suspend fun checkoutKey(keyId: String, request: KeyCheckoutRequest, clientId: String? = null): KeyItem =
        client.post(Endpoints.keyCheckout(keyId)) {
            setBody(request)
            if (clientId != null) header(IDEMPOTENCY_KEY, clientId)
        }.body()

    suspend fun returnKey(keyId: String): KeyItem = client.post(Endpoints.keyReturn(keyId)).body()
    suspend fun getKeyHistory(keyId: String): List<KeyHistoryEntry> = client.get(Endpoints.keyHistory(keyId)).body()

    suspend fun getKeyByTag(uid: String): KeyItem = client.get(Endpoints.keyByTag(uid)).body()

    suspend fun registerKeyTag(keyId: String, request: RegisterTagRequest): KeyItem =
        client.put(Endpoints.keyTag(keyId)) { setBody(request) }.body()

    // Chat
    suspend fun getChatMe(): ChatUser = client.get(Endpoints.CHAT_ME).body()

    suspend fun getChatContacts(): List<ChatUser> = client.get(Endpoints.CHAT_CONTACTS).body()

    suspend fun getConversations(): List<Conversation> = client.get(Endpoints.CHAT_CONVERSATIONS).body()

    suspend fun startConversation(request: StartChatRequest): Conversation =
        client.post(Endpoints.CHAT_CONVERSATIONS) { setBody(request) }.body()

    suspend fun getMessages(conversationId: String, afterMillis: Long? = null): List<ChatMessage> =
        client.get(Endpoints.chatMessages(conversationId)) {
            if (afterMillis != null) parameter("after", afterMillis)
        }.body()

    /** Up to [limit] messages sent before [beforeMillis], oldest first (scrolling back in history). */
    suspend fun getOlderMessages(conversationId: String, beforeMillis: Long, limit: Int): List<ChatMessage> =
        client.get(Endpoints.chatMessages(conversationId)) {
            parameter("before", beforeMillis)
            parameter("limit", limit)
        }.body()

    /** Deletes one of your own messages for everyone; returns the tombstone (`deleted = true`). */
    suspend fun deleteMessage(conversationId: String, messageId: String): ChatMessage =
        client.delete(Endpoints.chatMessage(conversationId, messageId)).body()

    /** Uploads a JPEG for this conversation; send it with `SendMessageRequest.imageId`. */
    suspend fun uploadImage(conversationId: String, jpeg: ByteArray): UploadImageResponse =
        client.post(Endpoints.chatImages(conversationId)) {
            contentType(ContentType.Image.JPEG)
            setBody(jpeg)
        }.body()

    /** Photo bytes (JPEG). Only members of the conversation may download it. */
    suspend fun downloadImage(conversationId: String, imageId: String): ByteArray =
        client.get(Endpoints.chatImage(conversationId, imageId)).body()

    suspend fun sendMessage(conversationId: String, request: SendMessageRequest): ChatMessage =
        client.post(Endpoints.chatMessages(conversationId)) { setBody(request) }.body()

    suspend fun markRead(conversationId: String) {
        client.post(Endpoints.chatRead(conversationId))
    }
}
