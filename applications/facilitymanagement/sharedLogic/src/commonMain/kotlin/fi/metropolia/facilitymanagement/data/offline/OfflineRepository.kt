package fi.metropolia.facilitymanagement.data.offline

import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.Barcodes
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.CartItem
import fi.metropolia.facilitymanagement.data.Checklist
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.NfcTag
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.Shift
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.currentTimeMillis
import fi.metropolia.facilitymanagement.data.remote.NewProductRequest
import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.repository.SERVER_DOWN
import fi.metropolia.facilitymanagement.data.repository.ServerError
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import fi.metropolia.facilitymanagement.data.repository.matches
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** Online/offline state for the banner ("Offline – changes will sync"). */
interface Connectivity {
    val offline: StateFlow<Boolean>
    /** Writes waiting to be sent. */
    val pendingChanges: StateFlow<Int>
    /** Queued writes the server refused when they were sent (e.g. the key was taken meanwhile). */
    val problems: SharedFlow<String>
    /** Sends what is queued; true if nothing is left. */
    suspend fun syncNow(): Boolean
}

/**
 * Offline mode on top of the server repository:
 * - **Reads** (areas, products, keys, shifts, checklists, orders, cart, your role) are cached on the device;
 *   without a connection the last copy is used, so the NFC key look-up works offline too.
 * - **Writes** that matter on site (cart and orders, key check-out/return, task ticks) are applied to the cache
 *   and queued in the [Outbox] when offline, then replayed in order with their client ids (the server treats a
 *   retry as the same request). Everything else (approvals, planning, photos…) needs a connection.
 */
class OfflineRepository(
    private val server: WeCleanRepository,
    private val cache: BlobStore = platformBlobStore(),
    private val outbox: Outbox = Outbox(cache),
    private val newId: () -> String = ::newClientId,
    private val clock: () -> Long = ::currentTimeMillis,
) : WeCleanRepository, Connectivity {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _offline = MutableStateFlow(false)
    override val offline: StateFlow<Boolean> = _offline.asStateFlow()
    private val _pending = MutableStateFlow(outbox.size)
    override val pendingChanges: StateFlow<Int> = _pending.asStateFlow()
    private val _problems = MutableSharedFlow<String>(extraBufferCapacity = 16)
    override val problems: SharedFlow<String> = _problems.asSharedFlow()

    /** Your name as the server writes it (cached GET me), for changes shown before they sync. */
    private val me: String
        get() = load<Me>("me")?.name?.takeIf { it.isNotBlank() } ?: Session.user?.name?.takeIf { it.isNotBlank() } ?: "You"

    // ---- Cache (per signed-in user) ----

    private fun scoped(name: String) = "u${Session.user?.id ?: "anon"}_$name.json"
    private inline fun <reified T> load(name: String): T? =
        cache.read(scoped(name))?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }
    private inline fun <reified T> keep(name: String, value: T) = cache.write(scoped(name), json.encodeToString(value))

    // ---- Online / offline ----

    private fun permanent(e: Throwable): Boolean = e is ServerError && e.status in 400..499 && e.status != 408 && e.status != 429

    /** Server call; on a connection problem the cached [fallback] (if any) is returned instead. */
    private suspend fun <T> read(call: suspend () -> Result<T>, fallback: () -> T?): Result<T> {
        syncNow()
        val r = call()
        val e = r.exceptionOrNull()
        if (e == null) { _offline.value = false; return r }
        if (!isConnectionError(e)) return r
        _offline.value = true
        return fallback()?.let { Result.success(it) } ?: r
    }

    /** Online-only calls still update the offline flag. */
    private suspend fun <T> onlineOnly(call: suspend () -> Result<T>): Result<T> {
        syncNow()
        return call().also { r ->
            val e = r.exceptionOrNull()
            if (e == null) _offline.value = false else if (isConnectionError(e)) _offline.value = true
        }
    }

    /**
     * A write that can wait: sent at once when online and nothing is queued before it; otherwise [local]
     * applies it to the cache and [ops] are queued.
     */
    private suspend fun <T> queueable(ops: () -> List<PendingOp>, online: suspend () -> Result<T>, local: () -> Result<T>): Result<T> {
        if (syncNow()) {
            val r = online()
            val e = r.exceptionOrNull()
            if (e == null) { _offline.value = false; return r }
            if (!isConnectionError(e)) return r
            _offline.value = true
        }
        val result = local()
        if (result.isSuccess) {
            ops().forEach(outbox::add)
            _pending.value = outbox.size
        }
        return result
    }

    override suspend fun syncNow(): Boolean {
        if (outbox.isEmpty()) return true
        val result = outbox.drain(::send, ::permanent)
        _pending.value = outbox.size
        result.dropped.forEach { (op, why) -> _problems.tryEmit("${op.label} couldn't be saved: $why") }
        val stop = result.stoppedBy
        if (stop != null) {
            if (isConnectionError(stop)) _offline.value = true
            return false
        }
        _offline.value = false
        return outbox.isEmpty()
    }

    private suspend fun send(op: PendingOp): Result<Unit> = when (op) {
        is PendingOp.SetCartQuantity -> server.setCartQuantity(op.productId, op.quantity).map { keep("cart", it) }
        is PendingOp.PlaceOrder -> server.checkout(op.id).map { real ->
            keep("orders", load<List<OrderSummary>>("orders").orEmpty().map { if (it.id == op.localOrderId) real else it })
        }
        is PendingOp.CheckoutKey -> server.checkoutKey(op.keyId, op.id).map { updateKey(it) }
        is PendingOp.ReturnKey -> server.returnKey(op.keyId).map { updateKey(it) }
        is PendingOp.TickTask -> server.tickTask(op.taskId, op.date).map { keep(checklistName(it.areaId, it.date), it) }
        is PendingOp.UntickTask -> server.untickTask(op.taskId, op.date).map { keep(checklistName(it.areaId, it.date), it) }
    }

    private fun failOffline(): Nothing = throw IllegalStateException(SERVER_DOWN)
    private fun <T> refused(message: String) = Result.failure<T>(IllegalStateException(message))

    // ---- Me, users ----

    override suspend fun getMe() = read({ server.getMe().onSuccess { keep("me", it) } }) { load<Me>("me") }
    override suspend fun getUsers() = read({ server.getUsers().onSuccess { keep("users", it) } }) { load<List<UserSummary>>("users") }

    // ---- Shifts ----

    override suspend fun getShifts(from: String, to: String) = read({
        server.getShifts(from, to).onSuccess { list ->
            val kept = load<Map<String, List<Shift>>>("shifts").orEmpty().filterKeys { it < from || it > to }
            keep("shifts", kept + list.groupBy { it.date })
        }
    }) {
        load<Map<String, List<Shift>>>("shifts")?.filterKeys { it in from..to }?.values?.flatten()
    }

    /** Puts the server's copy of a written shift in the cache ([shift] null: deleted). */
    // shortcut: repeatWeeks copies only appear after the next online getShifts.
    private fun keepShift(id: String, shift: Shift?) {
        val days = load<Map<String, List<Shift>>>("shifts") ?: return
        val rest = days.mapValues { (_, list) -> list.filterNot { it.id == id } }
        keep("shifts", if (shift == null) rest else rest + (shift.date to rest[shift.date].orEmpty() + shift))
    }

    override suspend fun createShift(request: NewShiftRequest) = onlineOnly { server.createShift(request).onSuccess { keepShift(it.id, it) } }
    override suspend fun updateShift(id: String, request: NewShiftRequest) = onlineOnly { server.updateShift(id, request).onSuccess { keepShift(id, it) } }
    override suspend fun clockShift(id: String, out: Boolean) = onlineOnly { server.clockShift(id, out).onSuccess { keepShift(id, it) } }
    override suspend fun deleteShift(id: String) = onlineOnly { server.deleteShift(id).onSuccess { keepShift(id, null) } }
    override suspend fun setUserRole(userId: String, role: String) = onlineOnly { server.setUserRole(userId, role) }
    override suspend fun getRoleChanges() = onlineOnly { server.getRoleChanges() }

    // ---- Products ----

    private fun products(): List<Product>? = load("products")

    override suspend fun searchProducts(query: String, status: StockStatus?) = read({
        server.searchProducts(query, status).onSuccess { if (query.isBlank() && status == null) keep("products", it) }
    }) { products()?.filter { it.matches(query, status) } }

    override suspend fun findProductByBarcode(barcode: String) = read({ server.findProductByBarcode(barcode) }) {
        products()?.let { list -> list.firstOrNull { Barcodes.same(it.barcode, Barcodes.normalize(barcode)) } ?: return@read null }
    }.let { r ->
        // Offline and not in the cache: "unknown" would be wrong, so it stays a connection error.
        if (r.isSuccess && r.getOrNull() == null && _offline.value) Result.failure(IllegalStateException(SERVER_DOWN)) else r
    }

    override suspend fun createProduct(request: NewProductRequest) = onlineOnly { server.createProduct(request) }

    override suspend fun getLowStock() = read({ server.getLowStock() }) {
        products()?.filter { it.needsReorder }?.sortedBy { it.stock.toDouble() / maxOf(it.minStock, 1) }
            ?.map { it.copy(suggestedQuantity = fi.metropolia.facilitymanagement.data.suggestedReorder(it.stock, it.minStock)) }
    }
    override suspend fun getDashboard() = read({ server.getDashboard().onSuccess { keep("dashboard", it) } }) {
        load<fi.metropolia.facilitymanagement.data.Dashboard>("dashboard")
    }
    override suspend fun setMinStock(productId: String, minStock: Int) = onlineOnly { server.setMinStock(productId, minStock) }
    override suspend fun receiveRestock(items: Map<String, Int>) = onlineOnly { server.receiveRestock(items) }

    // ---- Cart & orders ----

    private fun cart(): Cart = load("cart") ?: Cart()
    private fun product(id: String): Product? = cart().items.firstOrNull { it.product.id == id }?.product ?: products()?.firstOrNull { it.id == id }

    override suspend fun getCart() = read({ server.getCart().onSuccess { keep("cart", it) } }) { load<Cart>("cart") }

    private fun setLocalQuantity(productId: String, quantity: Int): Result<Cart> {
        val p = product(productId) ?: return refused("Unknown product")
        if (quantity > p.stock) return refused("Only ${p.stock} in stock")
        val items = cart().items
        val updated = when {
            quantity <= 0 -> items.filterNot { it.product.id == productId }
            items.any { it.product.id == productId } -> items.map { if (it.product.id == productId) it.copy(quantity = quantity) else it }
            else -> items + CartItem(p, quantity)
        }
        return Result.success(Cart(updated).also { keep("cart", it) })
    }

    private fun setOp(productId: String, quantity: Int) = listOf(PendingOp.SetCartQuantity(newId(), productId, quantity))

    override suspend fun addToCart(productId: String, quantity: Int): Result<Cart> {
        val target = cart().quantityOf(productId) + quantity
        return queueable({ setOp(productId, target) }, { server.addToCart(productId, quantity).onSuccess { keep("cart", it) } }) {
            setLocalQuantity(productId, target)
        }
    }

    override suspend fun setCartQuantity(productId: String, quantity: Int) =
        queueable({ setOp(productId, quantity) }, { server.setCartQuantity(productId, quantity).onSuccess { keep("cart", it) } }) {
            setLocalQuantity(productId, quantity)
        }

    override suspend fun removeFromCart(productId: String) =
        queueable({ setOp(productId, 0) }, { server.removeFromCart(productId).onSuccess { keep("cart", it) } }) {
            setLocalQuantity(productId, 0)
        }

    override suspend fun clearCart(): Result<Cart> {
        val ids = cart().items.map { it.product.id }
        return queueable({ ids.flatMap { setOp(it, 0) } }, { server.clearCart().onSuccess { keep("cart", it) } }) {
            Result.success(Cart().also { keep("cart", it) })
        }
    }

    override suspend fun checkout(clientId: String?): Result<OrderSummary> {
        val id = clientId ?: newId()
        val localId = "LOCAL-${id.takeLast(6).uppercase()}"
        return queueable(
            { listOf(PendingOp.PlaceOrder(id, localId)) },
            { server.checkout(id).onSuccess { o -> keep("cart", Cart()); keep("orders", listOf(o) + load<List<OrderSummary>>("orders").orEmpty()) } },
        ) {
            val c = cart()
            if (c.isEmpty) return@queueable refused("Cart is empty")
            val order = OrderSummary(localId, QUEUED, isoNow(), c.totalQuantity, me)
            val taken = c.items.associate { it.product.id to it.quantity }
            products()?.let { list -> keep("products", list.map { p -> taken[p.id]?.let { p.copy(stock = p.stock - it) } ?: p }) }
            keep("orders", listOf(order) + load<List<OrderSummary>>("orders").orEmpty())
            keep("cart", Cart())
            Result.success(order)
        }
    }

    override suspend fun getOrders() = read({ server.getOrders().onSuccess { keep("orders", it) } }) { load<List<OrderSummary>>("orders") }
    override suspend fun getPendingOrders() = onlineOnly { server.getPendingOrders() }
    override suspend fun approveOrder(id: String) = onlineOnly { server.approveOrder(id) }
    override suspend fun rejectOrder(id: String) = onlineOnly { server.rejectOrder(id) }

    // ---- Areas & checklists ----

    override suspend fun getAreas() = read({ server.getAreas().onSuccess { keep("areas", it) } }) { load<List<Area>>("areas") }
    override suspend fun getAreaStats() = read({ server.getAreaStats().onSuccess { keep("stats", it) } }) { load<AreaStats>("stats") }
    override suspend fun logAudit(areaId: String, note: String?) = onlineOnly { server.logAudit(areaId, note) }
    override suspend fun verifyKeyRing(keyRingId: String, nfcTag: String?) = onlineOnly { server.verifyKeyRing(keyRingId, nfcTag) }

    private fun checklistName(areaId: String, date: String) = "checklist_${areaId}_$date"
    private val checklistIndex = "checklists" // names of cached checklists, to find a task offline

    private fun keepChecklist(c: Checklist) {
        keep(checklistName(c.areaId, c.date), c)
        keep(checklistIndex, (load<List<String>>(checklistIndex).orEmpty() + "${c.areaId}|${c.date}").distinct().takeLast(60))
    }

    private fun cachedChecklistWith(taskId: String, date: String): Checklist? =
        load<List<String>>(checklistIndex).orEmpty().filter { it.endsWith("|$date") }
            .firstNotNullOfOrNull { key -> load<Checklist>(checklistName(key.substringBefore('|'), date))?.takeIf { c -> c.tasks.any { it.id == taskId } } }

    override suspend fun getChecklist(areaId: String, date: String?) = read({
        server.getChecklist(areaId, date).onSuccess(::keepChecklist)
    }) { load<Checklist>(checklistName(areaId, date ?: Dates.isoOf(clock().floorDiv(86_400_000L)))) }

    override suspend fun addAreaTask(areaId: String, title: String) = onlineOnly { server.addAreaTask(areaId, title).onSuccess(::keepChecklist) }
    override suspend fun removeAreaTask(taskId: String) = onlineOnly { server.removeAreaTask(taskId) }
    override suspend fun editAreaTask(taskId: String, title: String?, move: String?) = onlineOnly { server.editAreaTask(taskId, title, move).onSuccess(::keepChecklist) }
    override suspend fun assignTask(taskId: String, userId: String?) = onlineOnly { server.assignTask(taskId, userId).onSuccess(::keepChecklist) }

    private fun markLocally(taskId: String, date: String, done: Boolean): Result<Checklist> {
        val c = cachedChecklistWith(taskId, date) ?: failOffline()
        val tasks = c.tasks.map {
            if (it.id != taskId) it
            else if (done) it.copy(done = true, doneBy = it.doneBy ?: me, doneAt = it.doneAt ?: isoNow(), mine = it.doneBy == null || it.mine)
            else it.copy(done = false, doneBy = null, doneAt = null, note = null, photoId = null, mine = false)
        }
        val n = tasks.count { it.done }
        val updated = c.copy(tasks = tasks, done = n, percent = if (tasks.isEmpty()) 0 else n * 100 / tasks.size)
        keepChecklist(updated)
        return Result.success(updated)
    }

    private fun taskTitle(taskId: String, date: String) = cachedChecklistWith(taskId, date)?.tasks?.firstOrNull { it.id == taskId }?.title ?: "Task"

    override suspend fun tickTask(taskId: String, date: String, note: String?, photoId: String?): Result<Checklist> {
        // Notes and photos need the server; a plain tick can wait.
        if (note != null || photoId != null) return onlineOnly { server.tickTask(taskId, date, note, photoId).onSuccess(::keepChecklist) }
        return queueable({ listOf(PendingOp.TickTask(newId(), taskId, date, taskTitle(taskId, date))) },
            { server.tickTask(taskId, date).onSuccess(::keepChecklist) }) { runCatching { markLocally(taskId, date, true).getOrThrow() } }
    }

    override suspend fun untickTask(taskId: String, date: String) =
        queueable({ listOf(PendingOp.UntickTask(newId(), taskId, date, taskTitle(taskId, date))) },
            { server.untickTask(taskId, date).onSuccess(::keepChecklist) }) { runCatching { markLocally(taskId, date, false).getOrThrow() } }

    override suspend fun uploadTaskPhoto(jpeg: ByteArray) = onlineOnly { server.uploadTaskPhoto(jpeg) }
    override suspend fun downloadTaskPhoto(photoId: String) = onlineOnly { server.downloadTaskPhoto(photoId) }
    override suspend fun getReports(areaId: String) = onlineOnly { server.getReports(areaId) }
    override suspend fun createReport(areaId: String, description: String, photoId: String?) = onlineOnly { server.createReport(areaId, description, photoId) }
    override suspend fun resolveReport(id: String) = onlineOnly { server.resolveReport(id) }

    // ---- Keys ----

    private fun keys(): List<KeyItem>? = load("keys")
    private fun updateKey(k: KeyItem) { keys()?.let { list -> keep("keys", list.map { if (it.id == k.id) k else it }) } }

    override suspend fun getKeys() = read({ server.getKeys().onSuccess { keep("keys", it) } }) { keys() }

    override suspend fun findKeyByTag(uid: String) = read({ server.findKeyByTag(uid).onSuccess { k -> k?.let(::updateKey) } }) {
        val list = keys() ?: return@read null
        list.firstOrNull { NfcTag.normalize(it.tag) == NfcTag.normalize(uid) }
    }.let { r ->
        if (r.isSuccess && r.getOrNull() == null && _offline.value && keys() == null) Result.failure(IllegalStateException(SERVER_DOWN)) else r
    }

    override suspend fun checkoutKey(keyId: String, clientId: String?): Result<KeyItem> {
        val id = clientId ?: newId()
        val name = keys()?.firstOrNull { it.id == keyId }?.name ?: "Key set"
        return queueable({ listOf(PendingOp.CheckoutKey(id, keyId, name)) }, { server.checkoutKey(keyId, id).onSuccess(::updateKey) }) {
            val k = keys()?.firstOrNull { it.id == keyId } ?: failOffline()
            if (k.checkedOutBy != null) return@queueable refused("Already checked out by ${k.checkedOutBy}")
            Result.success(k.copy(checkedOutBy = me).also(::updateKey))
        }
    }

    override suspend fun returnKey(keyId: String): Result<KeyItem> {
        val name = keys()?.firstOrNull { it.id == keyId }?.name ?: "Key set"
        return queueable({ listOf(PendingOp.ReturnKey(newId(), keyId, name)) }, { server.returnKey(keyId).onSuccess(::updateKey) }) {
            val k = keys()?.firstOrNull { it.id == keyId } ?: failOffline()
            Result.success(k.copy(checkedOutBy = null).also(::updateKey))
        }
    }

    override suspend fun getKeyHistory(keyId: String) = read({ server.getKeyHistory(keyId).onSuccess { keep("history_$keyId", it) } }) {
        load<List<fi.metropolia.facilitymanagement.data.KeyHistoryEntry>>("history_$keyId")
    }

    override suspend fun registerKeyTag(keyId: String, uid: String) = onlineOnly { server.registerKeyTag(keyId, uid).onSuccess(::updateKey) }

    // ---- Notifications (live only) ----

    override suspend fun registerDevice(token: String, platform: String) = server.registerDevice(token, platform)
    override suspend fun unregisterDevice(token: String) = server.unregisterDevice(token)
    override suspend fun getNotifications(after: String?) = server.getNotifications(after)
    override suspend fun markNotificationsRead(upTo: String) = server.markNotificationsRead(upTo)

    override suspend fun isReachable(): Boolean = server.isReachable().also { if (it) _offline.value = false }

    private fun isoNow(): String {
        val millis = clock()
        val day = Dates.isoOf(millis.floorDiv(86_400_000L))
        val s = (millis.mod(86_400_000L) / 1000).toInt()
        fun Int.p() = toString().padStart(2, '0')
        return "${day}T${(s / 3600).p()}:${(s / 60 % 60).p()}:${(s % 60).p()}Z"
    }

    companion object {
        /** Status of an order placed offline that hasn't reached the server yet. */
        const val QUEUED = "QUEUED"
    }
}
