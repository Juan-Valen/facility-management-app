package fi.metropolia.facilitymanagement.data.remote.retrofit

import retrofit2.http.PATCH
import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.AppNotification
import fi.metropolia.facilitymanagement.data.remote.DeviceRequest
import fi.metropolia.facilitymanagement.data.remote.ReadNotificationsRequest
import fi.metropolia.facilitymanagement.data.Checklist
import fi.metropolia.facilitymanagement.data.remote.AddTaskRequest
import fi.metropolia.facilitymanagement.data.remote.TickTaskRequest
import fi.metropolia.facilitymanagement.data.remote.TaskPhotoResponse
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.Shift
import fi.metropolia.facilitymanagement.data.remote.AddToCartRequest
import fi.metropolia.facilitymanagement.data.remote.AuditRequest
import fi.metropolia.facilitymanagement.data.remote.AuditResponse
import fi.metropolia.facilitymanagement.data.remote.Endpoints
import fi.metropolia.facilitymanagement.data.remote.KeyCheckoutRequest
import fi.metropolia.facilitymanagement.data.remote.KeyVerifyRequest
import fi.metropolia.facilitymanagement.data.remote.KeyVerifyResponse
import fi.metropolia.facilitymanagement.data.remote.LoginRequest
import fi.metropolia.facilitymanagement.data.remote.LoginResponse
import fi.metropolia.facilitymanagement.data.remote.NewProductRequest
import fi.metropolia.facilitymanagement.data.remote.RegisterTagRequest
import fi.metropolia.facilitymanagement.data.remote.SendMessageRequest
import fi.metropolia.facilitymanagement.data.remote.SetQuantityRequest
import fi.metropolia.facilitymanagement.data.remote.StartChatRequest
import fi.metropolia.facilitymanagement.data.remote.UploadImageResponse
import retrofit2.Response
import fi.metropolia.facilitymanagement.data.remote.RestockRequest
import fi.metropolia.facilitymanagement.data.remote.MinStockRequest
import fi.metropolia.facilitymanagement.data.Restock
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.HTTP
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit definition of the WeClean REST API (Android).
 * Same endpoints as the Ktor [fi.metropolia.facilitymanagement.data.remote.WeCleanApi] used on iOS;
 * see backlog/API_CONTRACT.md. Paths are relative to ApiConfig.baseUrl.
 */
interface WeCleanService {

    // Auth
    @POST(Endpoints.LOGIN)
    suspend fun login(@Body request: LoginRequest): LoginResponse

    // Shifts
    @GET(Endpoints.ME)
    suspend fun getMe(): Me

    @GET(Endpoints.USERS)
    suspend fun getUsers(): List<UserSummary>

    @GET(Endpoints.ROLE_CHANGES)
    suspend fun getRoleChanges(): List<fi.metropolia.facilitymanagement.data.RoleChange>

    @PUT("users/{id}/role")
    suspend fun setUserRole(@Path("id") id: String, @Body request: fi.metropolia.facilitymanagement.data.remote.RoleRequest): Response<Unit>

    @POST(Endpoints.SHIFTS)
    suspend fun createShift(@Body request: NewShiftRequest): Shift

    @POST("shifts/{id}/clock-in")
    suspend fun clockIn(@Path("id") id: String): Shift

    @POST("shifts/{id}/clock-out")
    suspend fun clockOut(@Path("id") id: String): Shift

    @PUT("shifts/{id}")
    suspend fun updateShift(@Path("id") id: String, @Body request: NewShiftRequest): Shift

    @DELETE("shifts/{id}")
    suspend fun deleteShift(@Path("id") id: String): Response<Unit>

    @GET(Endpoints.ORDERS_PENDING)
    suspend fun getPendingOrders(): List<OrderSummary>

    @GET(Endpoints.PRODUCTS_LOW_STOCK)
    suspend fun getLowStock(): List<Product>

    @GET(Endpoints.DASHBOARD)
    suspend fun getDashboard(): fi.metropolia.facilitymanagement.data.Dashboard

    @PUT("products/{id}/min-stock")
    suspend fun setMinStock(@Path("id") productId: String, @Body request: MinStockRequest): Product

    @POST(Endpoints.RESTOCKS)
    suspend fun receiveRestock(@Body request: RestockRequest): Restock

    @POST("orders/{id}/approve")
    suspend fun approveOrder(@Path("id") id: String): OrderSummary

    @POST("orders/{id}/reject")
    suspend fun rejectOrder(@Path("id") id: String): OrderSummary

    @GET(Endpoints.SHIFTS)
    suspend fun getShifts(@Query("from") from: String, @Query("to") to: String): List<Shift>

    @GET("shifts/{id}")
    suspend fun getShift(@Path("id") id: String): Shift

    // Products — null query params are omitted by Retrofit
    @GET(Endpoints.PRODUCTS)
    suspend fun getProducts(@Query("query") query: String?, @Query("status") status: String?): List<Product>

    @GET("products/{id}")
    suspend fun getProduct(@Path("id") id: String): Product

    @GET(Endpoints.HEALTH)
    suspend fun health(): Response<Unit>

    @GET("products/barcode/{barcode}")
    suspend fun getProductByBarcode(@Path("barcode") barcode: String): Product

    @POST(Endpoints.PRODUCTS)
    suspend fun createProduct(@Body request: NewProductRequest): Product

    // Cart
    @GET(Endpoints.CART)
    suspend fun getCart(): Cart

    @POST(Endpoints.CART_ITEMS)
    suspend fun addToCart(@Body request: AddToCartRequest): Cart

    @PUT("cart/items/{productId}")
    suspend fun setCartQuantity(@Path("productId") productId: String, @Body request: SetQuantityRequest): Cart

    @DELETE("cart/items/{productId}")
    suspend fun removeFromCart(@Path("productId") productId: String): Cart

    @DELETE(Endpoints.CART)
    suspend fun clearCart(): Cart

    @POST(Endpoints.CART_CHECKOUT)
    suspend fun checkout(@Header("Idempotency-Key") clientId: String? = null): OrderSummary

    // Orders
    @GET(Endpoints.ORDERS)
    suspend fun getOrders(): List<OrderSummary>

    // Areas
    @GET(Endpoints.AREAS)
    suspend fun getAreas(): List<Area>

    @GET(Endpoints.AREA_STATS)
    suspend fun getAreaStats(): AreaStats

    @POST("areas/{areaId}/audits")
    suspend fun logAudit(@Path("areaId") areaId: String, @Body request: AuditRequest): AuditResponse

    @POST("keyrings/{keyRingId}/verify")
    suspend fun verifyKeyRing(@Path("keyRingId") keyRingId: String, @Body request: KeyVerifyRequest): KeyVerifyResponse

    // Keys
    @POST(Endpoints.DEVICES)
    suspend fun registerDevice(@Body request: DeviceRequest): Response<Unit>

    @HTTP(method = "DELETE", path = Endpoints.DEVICES, hasBody = true)
    suspend fun unregisterDevice(@Body request: DeviceRequest): Response<Unit>

    @GET(Endpoints.NOTIFICATIONS)
    suspend fun getNotifications(@Query("after") after: String?): List<AppNotification>

    @POST(Endpoints.NOTIFICATIONS_READ)
    suspend fun markNotificationsRead(@Body request: ReadNotificationsRequest): Response<Unit>

    @GET("areas/{id}/tasks")
    suspend fun getChecklist(@Path("id") areaId: String, @Query("date") date: String?): Checklist

    @POST("areas/{id}/tasks")
    suspend fun addAreaTask(@Path("id") areaId: String, @Body request: AddTaskRequest): Checklist

    @DELETE("tasks/{id}")
    suspend fun removeAreaTask(@Path("id") taskId: String): Response<Unit>

    @PATCH("tasks/{id}")
    suspend fun editAreaTask(@Path("id") taskId: String, @Body request: fi.metropolia.facilitymanagement.data.remote.EditTaskRequest): Checklist

    @PUT("tasks/{id}/assignee")
    suspend fun assignTask(@Path("id") taskId: String, @Body request: fi.metropolia.facilitymanagement.data.remote.AssignTaskRequest): Checklist

    @POST("tasks/{id}/done")
    suspend fun tickTask(@Path("id") taskId: String, @Body request: TickTaskRequest): Checklist

    @DELETE("tasks/{id}/done")
    suspend fun untickTask(@Path("id") taskId: String, @Query("date") date: String): Checklist

    @POST(Endpoints.TASK_PHOTOS)
    suspend fun uploadTaskPhoto(@Body jpeg: RequestBody): TaskPhotoResponse

    @GET("task-photos/{id}")
    suspend fun downloadTaskPhoto(@Path("id") id: String): ResponseBody

    @GET("areas/{id}/reports")
    suspend fun getReports(@Path("id") areaId: String): List<fi.metropolia.facilitymanagement.data.ProblemReport>

    @POST("areas/{id}/reports")
    suspend fun createReport(@Path("id") areaId: String, @Body request: fi.metropolia.facilitymanagement.data.remote.NewReportRequest): fi.metropolia.facilitymanagement.data.ProblemReport

    @POST("reports/{id}/resolve")
    suspend fun resolveReport(@Path("id") id: String): fi.metropolia.facilitymanagement.data.ProblemReport

    @GET(Endpoints.KEYS)
    suspend fun getKeys(): List<KeyItem>

    @POST("keys/{keyId}/checkout")
    suspend fun checkoutKey(
        @Path("keyId") keyId: String,
        @Body request: KeyCheckoutRequest,
        @Header("Idempotency-Key") clientId: String? = null,
    ): KeyItem

    @POST("keys/{keyId}/return")
    suspend fun returnKey(@Path("keyId") keyId: String): KeyItem

    @GET("keys/{keyId}/history")
    suspend fun getKeyHistory(@Path("keyId") keyId: String): List<fi.metropolia.facilitymanagement.data.KeyHistoryEntry>

    @GET("keys/by-tag/{uid}")
    suspend fun getKeyByTag(@Path("uid") uid: String): KeyItem

    @PUT("keys/{keyId}/tag")
    suspend fun registerKeyTag(@Path("keyId") keyId: String, @Body request: RegisterTagRequest): KeyItem

    // Chat
    @GET(Endpoints.CHAT_ME)
    suspend fun getChatMe(): ChatUser

    @GET(Endpoints.CHAT_CONTACTS)
    suspend fun getChatContacts(): List<ChatUser>

    @GET(Endpoints.CHAT_CONVERSATIONS)
    suspend fun getConversations(): List<Conversation>

    @POST(Endpoints.CHAT_CONVERSATIONS)
    suspend fun startConversation(@Body request: StartChatRequest): Conversation

    @GET("chat/conversations/{id}/messages")
    suspend fun getMessages(@Path("id") conversationId: String, @Query("after") afterMillis: Long?): List<ChatMessage>

    @GET("chat/conversations/{id}/messages")
    suspend fun getOlderMessages(
        @Path("id") conversationId: String,
        @Query("before") beforeMillis: Long,
        @Query("limit") limit: Int,
    ): List<ChatMessage>

    @DELETE("chat/conversations/{id}/messages/{messageId}")
    suspend fun deleteMessage(@Path("id") conversationId: String, @Path("messageId") messageId: String): ChatMessage

    /** Raw JPEG body (built-in RequestBody converter). */
    @POST("chat/conversations/{id}/images")
    suspend fun uploadImage(@Path("id") conversationId: String, @Body jpeg: RequestBody): UploadImageResponse

    /** Not @Streaming: Retrofit buffers the body, so reading it later does no network I/O on the caller's thread. */
    @GET("chat/conversations/{id}/images/{imageId}")
    suspend fun downloadImage(@Path("id") conversationId: String, @Path("imageId") imageId: String): ResponseBody

    @POST("chat/conversations/{id}/messages")
    suspend fun sendMessage(@Path("id") conversationId: String, @Body request: SendMessageRequest): ChatMessage

    @POST("chat/conversations/{id}/read")
    suspend fun markRead(@Path("id") conversationId: String): Response<Unit>
}
