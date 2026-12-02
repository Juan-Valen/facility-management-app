package fi.metropolia.facilitymanagement.data.remote

import io.ktor.http.encodeURLPathPart

/** Platform default backend URL (Android emulator → 10.0.2.2, iOS simulator → localhost). */
expect fun defaultBaseUrl(): String

object ApiConfig {
    /** Must end with "/". Endpoint paths in [Endpoints] are relative to it. */
    var baseUrl: String = defaultBaseUrl()

    /** true = in-app mock data, false = real backend. Flip when the backend is up. */
    var useMockData: Boolean = true

    // Delegated scope exposed by the WeClean backend in Entra. Required in remote mode.
    var apiScope: String = ""

    const val TIMEOUT_MS: Long = 15_000
}

/** Every REST endpoint the app calls. Full contract: backlog/API_CONTRACT.md */
object Endpoints {
    // Auth
    const val LOGIN = "auth/login"                                        // POST

    // Shifts
    const val SHIFTS = "shifts"                                           // GET ?from=&to=
    fun shift(id: String) = "shifts/${id.path()}"                         // GET

    // Products
    const val PRODUCTS = "products"                                       // GET ?query=&status=
    fun product(id: String) = "products/${id.path()}"                     // GET
    fun productByBarcode(code: String) = "products/barcode/${code.path()}" // GET

    // Cart
    const val CART = "cart"                                               // GET, DELETE
    const val CART_ITEMS = "cart/items"                                   // POST
    fun cartItem(productId: String) = "cart/items/${productId.path()}"    // PUT, DELETE
    const val CART_CHECKOUT = "cart/checkout"                             // POST

    // Orders
    const val ORDERS = "orders"                                           // GET

    // Areas
    const val AREAS = "areas"                                             // GET
    const val AREA_STATS = "areas/stats"                                  // GET
    fun areaAudits(areaId: String) = "areas/${areaId.path()}/audits"      // POST
    fun keyRingVerify(keyRingId: String) = "keyrings/${keyRingId.path()}/verify" // POST

    // Keys
    const val KEYS = "keys"                                               // GET
    fun keyCheckout(keyId: String) = "keys/${keyId.path()}/checkout"      // POST
    fun keyReturn(keyId: String) = "keys/${keyId.path()}/return"          // POST

    // Chat
    const val CHAT_ME = "chat/me"                                         // GET
    const val CHAT_CONTACTS = "chat/contacts"                             // GET
    const val CHAT_CONVERSATIONS = "chat/conversations"                   // GET, POST
    fun chatMessages(conversationId: String) = "chat/conversations/${conversationId.path()}/messages" // GET ?after= | ?before=&limit=, POST
    fun chatMessage(conversationId: String, messageId: String) =
        "chat/conversations/${conversationId.path()}/messages/${messageId.path()}"                    // DELETE
    fun chatImages(conversationId: String) = "chat/conversations/${conversationId.path()}/images"   // POST image/jpeg
    fun chatImage(conversationId: String, imageId: String) =
        "chat/conversations/${conversationId.path()}/images/${imageId.path()}"                        // GET → image/jpeg
    fun chatRead(conversationId: String) = "chat/conversations/${conversationId.path()}/read"         // POST

    private fun String.path(): String = encodeURLPathPart()
}
