package fi.metropolia.facilitymanagement.data.remote

import io.ktor.http.encodeURLPathPart

/** Platform default backend URL (Android emulator → 10.0.2.2, iOS simulator → localhost). */
expect fun defaultBaseUrl(): String

object ApiConfig {
    /** Must end with "/". Endpoint paths in [Endpoints] are relative to it. */
    var baseUrl: String = defaultBaseUrl()

    /**
     * true = demo data only. false = Juan's server for areas, products and keys (see BackendRepository);
     * if the server isn't reachable the app falls back to demo data, so a demo always works.
     */
    var useMockData: Boolean = false

    /**
     * true = DemoChatRepository (canned replies, no server). The Go server has the chat tables and
     * endpoints now, so the app uses the real chat; the demo repository stays for tests and demos.
     */
    var useMockChat: Boolean = false

    /**
     * Debug builds only (set by the app at start): allow plain HTTP to a dev server on this computer
     * (iOS Simulator → localhost, Android emulator → 10.0.2.2). Tokens are never sent over HTTP.
     */
    var allowLocalHttp: Boolean = false

    private val localDevHosts = setOf("localhost", "127.0.0.1", "10.0.2.2", "::1", "[::1]")

    /**
     * Debug builds: plain HTTP is allowed to this computer (emulator/simulator) and to a dev server on the
     * same Wi-Fi (private IPv4 such as 192.168.x.x, or a `name.local` host), so the app can be shown on a
     * real phone. Never in release builds, and tokens are never sent over HTTP.
     */
    fun isLocalDevServer(scheme: String, host: String): Boolean {
        if (!allowLocalHttp || !scheme.equals("http", ignoreCase = true)) return false
        val h = host.lowercase()
        return h in localDevHosts || h.endsWith(".local") || isPrivateIpv4(h)
    }

    internal fun isPrivateIpv4(host: String): Boolean {
        val parts = host.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)
    }

    /**
     * Local dev server only: who the dev server should treat as signed in (it has no token over HTTP).
     * The signed-in email; nothing secret. Never sent to a non-local server.
     */
    fun devUserHeader(): String? = Session.user?.name?.trim()?.takeIf { it.contains('@') && it.length <= 320 }

    const val DEV_USER_HEADER = "X-Dev-User"

    // Delegated scope exposed by the WeClean backend in Entra. Required in remote mode.
    var apiScope: String = ""

    const val TIMEOUT_MS: Long = 15_000
}

/** Every REST endpoint the app calls. Full contract: backlog/API_CONTRACT.md */
object Endpoints {
    // Auth
    const val LOGIN = "auth/login"                                        // POST
    const val HEALTH = "health"                                           // GET, no auth

    // Signed-in user & roles
    const val ME = "me"                                                   // GET
    const val USERS = "users"                                             // GET (managers)
    fun userRole(id: String) = "users/${id.path()}/role"                  // PUT (managers)
    const val ROLE_CHANGES = "users/role-changes"                         // GET (managers)

    // Shifts
    const val SHIFTS = "shifts"                                           // GET ?from=&to=
    fun shift(id: String) = "shifts/${id.path()}"                         // GET
    fun shiftClock(id: String, out: Boolean) = "shifts/${id.path()}/" + if (out) "clock-out" else "clock-in" // POST (own shift)

    // Products
    const val PRODUCTS = "products"                                       // GET ?query=&status=
    const val PRODUCTS_LOW_STOCK = "products/low-stock"                   // GET (part 9)
    const val RESTOCKS = "restocks"                                       // POST (managers)
    const val DASHBOARD = "dashboard"                                     // GET (managers, part 11)
    fun minStock(productId: String) = "products/$productId/min-stock"     // PUT (managers)
    fun product(id: String) = "products/${id.path()}"                     // GET
    fun productByBarcode(code: String) = "products/barcode/${code.path()}" // GET

    // Cart
    const val CART = "cart"                                               // GET, DELETE
    const val CART_ITEMS = "cart/items"                                   // POST
    fun cartItem(productId: String) = "cart/items/${productId.path()}"    // PUT, DELETE
    const val CART_CHECKOUT = "cart/checkout"                             // POST

    // Orders
    const val ORDERS = "orders"                                           // GET
    const val ORDERS_PENDING = "orders/pending"                           // GET (managers)
    fun orderApprove(id: String) = "orders/${id.path()}/approve"          // POST (managers)
    fun orderReject(id: String) = "orders/${id.path()}/reject"            // POST (managers)

    // Areas
    const val AREAS = "areas"                                             // GET
    const val AREA_STATS = "areas/stats"                                  // GET
    fun areaAudits(areaId: String) = "areas/${areaId.path()}/audits"      // POST
    fun keyRingVerify(keyRingId: String) = "keyrings/${keyRingId.path()}/verify" // POST

    // Notifications
    const val DEVICES = "devices"                                         // POST, DELETE {token, platform}
    const val NOTIFICATIONS = "notifications"                             // GET ?after=
    const val NOTIFICATIONS_READ = "notifications/read"                   // POST {upTo}

    // Task checklists
    fun areaTasks(areaId: String) = "areas/${areaId.path()}/tasks"       // GET ?date=, POST {title} (managers)
    fun task(taskId: String) = "tasks/${taskId.path()}"                   // DELETE, PATCH (managers)
    fun taskAssignee(taskId: String) = "tasks/${taskId.path()}/assignee"  // PUT (managers)
    fun taskDone(taskId: String) = "tasks/${taskId.path()}/done"          // POST {date,note,photoId}, DELETE ?date=
    fun areaReports(areaId: String) = "areas/${areaId.path()}/reports"    // GET, POST
    fun resolveReport(id: String) = "reports/${id.path()}/resolve"        // POST (managers)
    const val TASK_PHOTOS = "task-photos"                                 // POST image/jpeg
    fun taskPhoto(id: String) = "task-photos/${id.path()}"                // GET → image/jpeg

    // Keys
    const val KEYS = "keys"                                               // GET
    fun keyCheckout(keyId: String) = "keys/${keyId.path()}/checkout"      // POST
    fun keyReturn(keyId: String) = "keys/${keyId.path()}/return"          // POST
    fun keyHistory(keyId: String) = "keys/${keyId.path()}/history"        // GET (part 10)
    fun keyByTag(uid: String) = "keys/by-tag/${uid.path()}"               // GET (NFC scan)
    fun keyTag(keyId: String) = "keys/${keyId.path()}/tag"                // PUT {uid} (register a tag)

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
