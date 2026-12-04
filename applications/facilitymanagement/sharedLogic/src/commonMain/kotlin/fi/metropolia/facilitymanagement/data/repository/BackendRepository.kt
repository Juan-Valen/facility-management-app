package fi.metropolia.facilitymanagement.data.repository

import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.CartItem
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.Shift
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.currentTimeMillis
import fi.metropolia.facilitymanagement.data.remote.AuditResponse
import fi.metropolia.facilitymanagement.data.remote.KeyVerifyResponse
import fi.metropolia.facilitymanagement.data.remote.NewProductRequest
import fi.metropolia.facilitymanagement.data.remote.Session

/**
 * Connects the app to Juan's server, which has the database tables for areas, products and keys.
 * No demo data: if the server is down, calls fail with [SERVER_DOWN] and the screens show it.
 *
 * - **From the server:** areas, area stats, products (search, barcode lookup, new product) and key sets.
 * - **Kept on this device** until the database has tables for them: cart, orders, audits,
 *   key-ring checks and key checkout. Ordered amounts are subtracted from the server stock
 *   locally, so the screens stay consistent during a session.
 * - **Shifts:** still from [shifts] (sample week) until the database has a shifts table.
 */
class BackendRepository(
    private val server: WeCleanRepository,
    private val shifts: WeCleanRepository,
    private val clock: () -> Long = ::currentTimeMillis,
) : WeCleanRepository {

    // Device-side state (no tables for these yet).
    private val products = mutableMapOf<String, Product>()   // last seen server products by id
    private val cart = linkedMapOf<String, Int>()             // productId -> quantity
    private val ordered = mutableMapOf<String, Int>()         // productId -> quantity ordered this session
    private val orders = mutableListOf<OrderSummary>()
    private val checkedOut = mutableMapOf<String, String>()   // keyId -> who has it
    private var areas: List<Area> = emptyList()
    private var orderCounter = 1000
    private var auditCounter = 0

    override suspend fun isReachable(): Boolean = server.isReachable()

    /** Turns a connection failure into a clear message; HTTP errors from a running server pass through. */
    private suspend fun <T> Result<T>.explained(): Result<T> =
        if (isFailure && !server.isReachable()) Result.failure(IllegalStateException(SERVER_DOWN)) else this

    private fun <T> fail(message: String) = Result.failure<T>(IllegalStateException(message))

    /** Server stock minus what was ordered on this device. */
    private fun Product.withLocalStock() = copy(stock = (stock - (ordered[id] ?: 0)).coerceAtLeast(0))

    private fun remember(list: List<Product>) = list.map { it.withLocalStock().also { p -> products[p.id] = p } }

    private fun cartSnapshot() = Cart(cart.mapNotNull { (id, qty) -> products[id]?.let { CartItem(it, qty) } })

    /** ISO-8601 UTC timestamp, e.g. "2026-12-02T21:40:05Z". */
    private fun now(): String {
        val millis = clock()
        val secondsOfDay = (millis.mod(86_400_000L) / 1000).toInt()
        fun Int.pad() = toString().padStart(2, '0')
        return "${Dates.isoOf(millis.floorDiv(86_400_000L))}T${(secondsOfDay / 3600).pad()}:${(secondsOfDay / 60 % 60).pad()}:${(secondsOfDay % 60).pad()}Z"
    }

    // Shifts: no table yet.
    override suspend fun getShifts(from: String, to: String): Result<List<Shift>> = shifts.getShifts(from, to)

    // Products
    override suspend fun searchProducts(query: String, status: StockStatus?): Result<List<Product>> {
        // Filter by status here: local orders can change a product's stock status.
        return server.searchProducts(query, null).explained().map { list ->
            remember(list).filter { status == null || it.status == status }
        }
    }

    override suspend fun findProductByBarcode(barcode: String): Result<Product?> {
        return server.findProductByBarcode(barcode).explained().map { p -> p?.let { remember(listOf(it)).first() } }
    }

    override suspend fun createProduct(request: NewProductRequest): Result<Product> {
        return server.createProduct(request).explained().map { remember(listOf(it)).first() }
    }

    // Cart & orders (device-side while the server is used)
    override suspend fun getCart(): Result<Cart> = Result.success(cartSnapshot())

    override suspend fun addToCart(productId: String, quantity: Int): Result<Cart> {
        return setCartQuantity(productId, (cart[productId] ?: 0) + quantity)
    }

    override suspend fun setCartQuantity(productId: String, quantity: Int): Result<Cart> {
        val p = products[productId] ?: return fail("404 Unknown product")
        if (quantity > p.stock) return fail("409 Only ${p.stock} in stock")
        if (quantity <= 0) cart.remove(productId) else cart[productId] = quantity
        return Result.success(cartSnapshot())
    }

    override suspend fun removeFromCart(productId: String): Result<Cart> {
        cart.remove(productId)
        return Result.success(cartSnapshot())
    }

    override suspend fun clearCart(): Result<Cart> {
        cart.clear()
        return Result.success(cartSnapshot())
    }

    override suspend fun checkout(): Result<OrderSummary> {
        if (cart.isEmpty()) return fail("400 Cart is empty")
        if (cart.any { (id, qty) -> qty > (products[id]?.stock ?: 0) }) return fail("409 Not enough stock")
        cart.forEach { (id, qty) ->
            ordered[id] = (ordered[id] ?: 0) + qty
            products[id]?.let { products[id] = it.copy(stock = it.stock - qty) }
        }
        val order = OrderSummary("ORD-${++orderCounter}", "PLACED", now(), cart.values.sum())
        orders.add(0, order)
        cart.clear()
        return Result.success(order)
    }

    override suspend fun getOrders(): Result<List<OrderSummary>> =
        Result.success(orders.toList())

    // Areas
    override suspend fun getAreas(): Result<List<Area>> {
        return server.getAreas().explained().onSuccess { areas = it }
    }

    override suspend fun getAreaStats(): Result<AreaStats> {
        return server.getAreaStats().explained().map { it.copy(keysOut = checkedOut.size) }
    }

    override suspend fun logAudit(areaId: String, note: String?): Result<AuditResponse> {
        return Result.success(AuditResponse("AUD-${++auditCounter}", areaId, now()))
    }

    /** Verified when the ring is present and the scanned tag matches its RFID. */
    override suspend fun verifyKeyRing(keyRingId: String, nfcTag: String?): Result<KeyVerifyResponse> {
        val ring = areas.flatMap { it.keyRings }.firstOrNull { it.id == keyRingId } ?: return fail("404 Unknown key ring")
        return Result.success(KeyVerifyResponse(keyRingId, ring.present && (ring.nfcTag == null || ring.nfcTag == nfcTag)))
    }

    // Keys
    override suspend fun getKeys(): Result<List<KeyItem>> {
        return server.getKeys().explained().map { list -> list.map { it.copy(checkedOutBy = checkedOut[it.id] ?: it.checkedOutBy) } }
    }

    override suspend fun checkoutKey(keyId: String): Result<KeyItem> {
        val key = getKeys().getOrElse { return Result.failure(it) }.firstOrNull { it.id == keyId } ?: return fail("404 Unknown key")
        if (key.checkedOutBy != null) return fail("409 Already checked out by ${key.checkedOutBy}")
        val who = Session.user?.name?.takeIf { it.isNotBlank() } ?: "You"
        checkedOut[keyId] = who
        return Result.success(key.copy(checkedOutBy = who))
    }

    override suspend fun findKeyByTag(uid: String): Result<KeyItem?> =
        server.findKeyByTag(uid).explained().map { k -> k?.let { it.copy(checkedOutBy = checkedOut[it.id] ?: it.checkedOutBy) } }

    override suspend fun registerKeyTag(keyId: String, uid: String): Result<KeyItem> =
        server.registerKeyTag(keyId, uid).explained().map { it.copy(checkedOutBy = checkedOut[it.id] ?: it.checkedOutBy) }

    override suspend fun returnKey(keyId: String): Result<KeyItem> {
        val key = getKeys().getOrElse { return Result.failure(it) }.firstOrNull { it.id == keyId } ?: return fail("404 Unknown key")
        checkedOut.remove(keyId)
        return Result.success(key.copy(checkedOutBy = null))
    }
}

const val SERVER_DOWN = "Can't reach the WeClean server. Check that it is running."
