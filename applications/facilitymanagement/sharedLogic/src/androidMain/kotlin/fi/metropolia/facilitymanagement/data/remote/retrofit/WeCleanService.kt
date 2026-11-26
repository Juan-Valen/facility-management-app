package fi.metropolia.facilitymanagement.data.remote.retrofit

import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.OrderSummary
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
import fi.metropolia.facilitymanagement.data.remote.SendMessageRequest
import fi.metropolia.facilitymanagement.data.remote.SetQuantityRequest
import fi.metropolia.facilitymanagement.data.remote.StartChatRequest
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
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
    @GET(Endpoints.SHIFTS)
    suspend fun getShifts(@Query("from") from: String, @Query("to") to: String): List<Shift>

    @GET("shifts/{id}")
    suspend fun getShift(@Path("id") id: String): Shift

    // Products — null query params are omitted by Retrofit
    @GET(Endpoints.PRODUCTS)
    suspend fun getProducts(@Query("query") query: String?, @Query("status") status: String?): List<Product>

    @GET("products/{id}")
    suspend fun getProduct(@Path("id") id: String): Product

    @GET("products/barcode/{barcode}")
    suspend fun getProductByBarcode(@Path("barcode") barcode: String): Product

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
    suspend fun checkout(): OrderSummary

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
    @GET(Endpoints.KEYS)
    suspend fun getKeys(): List<KeyItem>

    @POST("keys/{keyId}/checkout")
    suspend fun checkoutKey(@Path("keyId") keyId: String, @Body request: KeyCheckoutRequest): KeyItem

    @POST("keys/{keyId}/return")
    suspend fun returnKey(@Path("keyId") keyId: String): KeyItem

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

    @POST("chat/conversations/{id}/messages")
    suspend fun sendMessage(@Path("id") conversationId: String, @Body request: SendMessageRequest): ChatMessage

    @POST("chat/conversations/{id}/read")
    suspend fun markRead(@Path("id") conversationId: String): Response<Unit>
}
