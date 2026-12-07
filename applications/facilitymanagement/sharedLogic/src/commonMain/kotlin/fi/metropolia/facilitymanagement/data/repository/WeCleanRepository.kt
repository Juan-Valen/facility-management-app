package fi.metropolia.facilitymanagement.data.repository

import fi.metropolia.facilitymanagement.data.ProblemReport
import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.StockStats
import fi.metropolia.facilitymanagement.data.KeyStats
import fi.metropolia.facilitymanagement.data.SupplyStats
import fi.metropolia.facilitymanagement.data.TaskStats
import fi.metropolia.facilitymanagement.data.NamedQuantity
import fi.metropolia.facilitymanagement.data.AreaProgress
import fi.metropolia.facilitymanagement.data.DayValue
import fi.metropolia.facilitymanagement.data.Dashboard
import fi.metropolia.facilitymanagement.data.KeyHistoryEntry
import fi.metropolia.facilitymanagement.data.remote.RestockRequest
import fi.metropolia.facilitymanagement.data.remote.RestockLine
import fi.metropolia.facilitymanagement.data.suggestedReorder
import fi.metropolia.facilitymanagement.data.Restock
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.Barcodes
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.CartItem
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.MockData
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.AppNotification
import fi.metropolia.facilitymanagement.data.remote.DeviceRequest
import fi.metropolia.facilitymanagement.data.remote.ReadNotificationsRequest
import fi.metropolia.facilitymanagement.data.AreaTask
import fi.metropolia.facilitymanagement.data.Checklist
import fi.metropolia.facilitymanagement.data.remote.AddTaskRequest
import fi.metropolia.facilitymanagement.data.remote.TickTaskRequest
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Role
import fi.metropolia.facilitymanagement.data.ShiftType
import fi.metropolia.facilitymanagement.data.RoleChange
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.Shift
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.remote.AddToCartRequest
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.AuditRequest
import fi.metropolia.facilitymanagement.data.remote.AuditResponse
import fi.metropolia.facilitymanagement.data.remote.KeyCheckoutRequest
import fi.metropolia.facilitymanagement.data.remote.KeyVerifyRequest
import fi.metropolia.facilitymanagement.data.remote.KeyVerifyResponse
import fi.metropolia.facilitymanagement.data.remote.NewProductRequest
import fi.metropolia.facilitymanagement.data.remote.RegisterTagRequest
import fi.metropolia.facilitymanagement.data.NfcTag
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.SetQuantityRequest
import fi.metropolia.facilitymanagement.data.remote.WeCleanApi
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException

/** Single data entry point for the UI. Swap implementations via [ServiceLocator]. */
interface WeCleanRepository {
    // Signed-in user & roles
    /** The signed-in user with role and permissions (`GET me`). */
    suspend fun getMe(): Result<Me>
    /** Managers: everyone, for shift planning. */
    suspend fun getUsers(): Result<List<UserSummary>>
    /** Managers: give someone a role (Manager, Supervisor, Worker) or deactivate them (Inactive). */
    suspend fun setUserRole(userId: String, role: String): Result<Unit>
    /** Managers: the role audit log, newest first. */
    suspend fun getRoleChanges(): Result<List<RoleChange>>

    // Shifts
    suspend fun getShifts(from: String, to: String): Result<List<Shift>>
    /** Managers plan shifts. */
    suspend fun createShift(request: NewShiftRequest): Result<Shift>
    suspend fun updateShift(id: String, request: NewShiftRequest): Result<Shift>
    /** Clock in ([out] false) or out of your own shift. */
    suspend fun clockShift(id: String, out: Boolean): Result<Shift>
    suspend fun deleteShift(id: String): Result<Unit>

    // Products
    suspend fun searchProducts(query: String = "", status: StockStatus? = null): Result<List<Product>>
    /** Success(null) = no product has this barcode (HTTP 404); failure = network or server error. */
    suspend fun findProductByBarcode(barcode: String): Result<Product?>
    /** Adds a product that was scanned but isn't in WeClean yet. */
    suspend fun createProduct(request: NewProductRequest): Result<Product>

    // Cart & orders
    suspend fun getCart(): Result<Cart>
    suspend fun addToCart(productId: String, quantity: Int = 1): Result<Cart>
    suspend fun setCartQuantity(productId: String, quantity: Int): Result<Cart>
    suspend fun removeFromCart(productId: String): Result<Cart>
    suspend fun clearCart(): Result<Cart>
    /** [clientId] makes a retry return the first order (Idempotency-Key; offline queue). */
    suspend fun checkout(clientId: String? = null): Result<OrderSummary>
    suspend fun getOrders(): Result<List<OrderSummary>>
    /** Managers: cleaners' orders waiting for approval. */
    suspend fun getPendingOrders(): Result<List<OrderSummary>>

    // Stock alerts & reorder (part 9)
    /** Products below their minimum, emptiest first, with [Product.suggestedQuantity]. */
    suspend fun getLowStock(): Result<List<Product>>
    /** Managers: overview numbers (part 11). */
    suspend fun getDashboard(): Result<Dashboard>
    /** Managers: the low-stock line of a product. */
    suspend fun setMinStock(productId: String, minStock: Int): Result<Product>
    /** Managers: a delivery arrived; [items] is productId → quantity, added to stock. */
    suspend fun receiveRestock(items: Map<String, Int>): Result<Restock>
    suspend fun approveOrder(id: String): Result<OrderSummary>
    /** Rejecting gives the stock back. */
    suspend fun rejectOrder(id: String): Result<OrderSummary>

    // Areas
    suspend fun getAreas(): Result<List<Area>>
    suspend fun getAreaStats(): Result<AreaStats>
    suspend fun logAudit(areaId: String, note: String? = null): Result<AuditResponse>
    suspend fun verifyKeyRing(keyRingId: String, nfcTag: String?): Result<KeyVerifyResponse>

    // Notifications
    /** Registers this device's push token (FCM) for the signed-in user. */
    suspend fun registerDevice(token: String, platform: String): Result<Unit>
    suspend fun unregisterDevice(token: String): Result<Unit>
    /** Inbox: notifications newer than [after] (null = the latest), oldest first. */
    suspend fun getNotifications(after: String?): Result<List<AppNotification>>
    suspend fun markNotificationsRead(upTo: String): Result<Unit>

    // Task checklists
    /** The area's checklist for [date] (null = today on the server). */
    suspend fun getChecklist(areaId: String, date: String? = null): Result<Checklist>
    /** Managers edit the checklist. */
    suspend fun addAreaTask(areaId: String, title: String): Result<Checklist>
    suspend fun removeAreaTask(taskId: String): Result<Unit>
    /** Managers: rename ([title]) and/or reorder ([move] "up" / "down"); history stays with the task. */
    suspend fun editAreaTask(taskId: String, title: String? = null, move: String? = null): Result<Checklist>
    /** Managers: who should do the task ([userId] null = nobody in particular); returns the area's checklist. */
    suspend fun assignTask(taskId: String, userId: String?): Result<Checklist>
    /** Marks the task done (idempotent); returns the area's checklist. */
    suspend fun tickTask(taskId: String, date: String, note: String? = null, photoId: String? = null): Result<Checklist>
    suspend fun untickTask(taskId: String, date: String): Result<Checklist>
    /** Uploads a JPEG photo proof; returns its id for [tickTask]. */
    suspend fun uploadTaskPhoto(jpeg: ByteArray): Result<String>
    suspend fun downloadTaskPhoto(photoId: String): Result<ByteArray>

    // Problem reports (photo from uploadTaskPhoto)
    suspend fun getReports(areaId: String): Result<List<ProblemReport>>
    suspend fun createReport(areaId: String, description: String, photoId: String? = null): Result<ProblemReport>
    suspend fun resolveReport(id: String): Result<ProblemReport>

    // Keys
    suspend fun getKeys(): Result<List<KeyItem>>
    suspend fun checkoutKey(keyId: String, clientId: String? = null): Result<KeyItem>
    suspend fun returnKey(keyId: String): Result<KeyItem>
    /** Every check-out of a key set, newest first (part 10). */
    suspend fun getKeyHistory(keyId: String): Result<List<KeyHistoryEntry>>
    /** NFC scan: Success(null) = no key set has this tag (HTTP 404). [uid] is uppercase hex, see NfcTag. */
    suspend fun findKeyByTag(uid: String): Result<KeyItem?>
    /** "Scan to register": puts the tag [uid] on key set [keyId] (409 if another set has it). */
    suspend fun registerKeyTag(keyId: String, uid: String): Result<KeyItem>

    /** true if this data source can be used right now (a server must be running; demo data always can). */
    suspend fun isReachable(): Boolean = true
}

/** Search rule shared by the mock and the backend (`?query=` on id, name, description, barcode). */
fun Product.matches(query: String, status: StockStatus?): Boolean {
    val q = query.trim()
    val textOk = q.isEmpty() || listOf(id, name, description, barcode).any { it.contains(q, ignoreCase = true) }
    return textOk && (status == null || this.status == status)
}

/** Talks to the real backend through [WeCleanApi]. */
class RemoteRepository(private val api: WeCleanApi = WeCleanApi()) : WeCleanRepository {
    override suspend fun getMe() = call { api.getMe() }
    override suspend fun getUsers() = call { api.getUsers() }
    override suspend fun setUserRole(userId: String, role: String) = call { api.setUserRole(userId, role) }
    override suspend fun getRoleChanges() = call { api.getRoleChanges() }
    override suspend fun getShifts(from: String, to: String) = call { api.getShifts(from, to) }
    override suspend fun createShift(request: NewShiftRequest) = call { api.createShift(request) }
    override suspend fun updateShift(id: String, request: NewShiftRequest) = call { api.updateShift(id, request) }
    override suspend fun clockShift(id: String, out: Boolean) = call { api.clockShift(id, out) }
    override suspend fun deleteShift(id: String) = call { api.deleteShift(id) }
    override suspend fun getPendingOrders() = call { api.getPendingOrders() }
    override suspend fun getLowStock() = call { api.getLowStock() }
    override suspend fun getDashboard() = call { api.getDashboard() }
    override suspend fun setMinStock(productId: String, minStock: Int) = call { api.setMinStock(productId, minStock) }
    override suspend fun receiveRestock(items: Map<String, Int>) =
        call { api.receiveRestock(RestockRequest(items.map { (id, q) -> RestockLine(id, q) })) }
    override suspend fun approveOrder(id: String) = call { api.approveOrder(id) }
    override suspend fun rejectOrder(id: String) = call { api.rejectOrder(id) }

    override suspend fun searchProducts(query: String, status: StockStatus?) = call { api.getProducts(query, status) }
    override suspend fun findProductByBarcode(barcode: String): Result<Product?> = try {
        Result.success(api.getProductByBarcode(Barcodes.normalize(barcode)))
    } catch (e: CancellationException) {
        throw e
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) Result.success(null) else Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }
    override suspend fun createProduct(request: NewProductRequest) = call { api.createProduct(request) }
    override suspend fun isReachable(): Boolean = api.isReachable()

    override suspend fun getCart() = call { api.getCart() }
    override suspend fun addToCart(productId: String, quantity: Int) =
        call { api.addToCart(AddToCartRequest(productId, quantity)) }
    override suspend fun setCartQuantity(productId: String, quantity: Int) =
        call { api.setCartQuantity(productId, SetQuantityRequest(quantity)) }
    override suspend fun removeFromCart(productId: String) = call { api.removeFromCart(productId) }
    override suspend fun clearCart() = call { api.clearCart() }
    override suspend fun checkout(clientId: String?) = call { api.checkout(clientId) }
    override suspend fun getOrders() = call { api.getOrders() }

    override suspend fun getAreas() = call { api.getAreas() }
    override suspend fun getAreaStats() = call { api.getAreaStats() }
    override suspend fun logAudit(areaId: String, note: String?) = call { api.logAudit(areaId, AuditRequest(note)) }
    override suspend fun verifyKeyRing(keyRingId: String, nfcTag: String?) =
        call { api.verifyKeyRing(keyRingId, KeyVerifyRequest(nfcTag)) }

    override suspend fun registerDevice(token: String, platform: String) = call { api.registerDevice(DeviceRequest(token, platform)) }
    override suspend fun unregisterDevice(token: String) = call { api.unregisterDevice(DeviceRequest(token)) }
    override suspend fun getNotifications(after: String?) = call { api.getNotifications(after) }
    override suspend fun markNotificationsRead(upTo: String) = call { api.markNotificationsRead(ReadNotificationsRequest(upTo)) }

    override suspend fun getChecklist(areaId: String, date: String?) = call { api.getChecklist(areaId, date) }
    override suspend fun addAreaTask(areaId: String, title: String) = call { api.addAreaTask(areaId, AddTaskRequest(title)) }
    override suspend fun removeAreaTask(taskId: String) = call { api.removeAreaTask(taskId) }
    override suspend fun editAreaTask(taskId: String, title: String?, move: String?) = call { api.editAreaTask(taskId, title, move) }
    override suspend fun assignTask(taskId: String, userId: String?) = call { api.assignTask(taskId, userId) }
    override suspend fun tickTask(taskId: String, date: String, note: String?, photoId: String?) =
        call { api.tickTask(taskId, TickTaskRequest(date, note, photoId)) }
    override suspend fun untickTask(taskId: String, date: String) = call { api.untickTask(taskId, date) }
    override suspend fun uploadTaskPhoto(jpeg: ByteArray) = call { api.uploadTaskPhoto(jpeg).photoId }
    override suspend fun downloadTaskPhoto(photoId: String) = call { api.downloadTaskPhoto(photoId) }
    override suspend fun getReports(areaId: String) = call { api.getReports(areaId) }
    override suspend fun createReport(areaId: String, description: String, photoId: String?) = call { api.createReport(areaId, description, photoId) }
    override suspend fun resolveReport(id: String) = call { api.resolveReport(id) }

    override suspend fun getKeys() = call { api.getKeys() }
    override suspend fun checkoutKey(keyId: String, clientId: String?) =
        call { api.checkoutKey(keyId, KeyCheckoutRequest(Session.user?.id ?: error("Not logged in")), clientId) }
    override suspend fun returnKey(keyId: String) = call { api.returnKey(keyId) }
    override suspend fun getKeyHistory(keyId: String) = call { api.getKeyHistory(keyId) }
    override suspend fun findKeyByTag(uid: String): Result<KeyItem?> = try {
        Result.success(api.getKeyByTag(uid))
    } catch (e: CancellationException) {
        throw e
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) Result.success(null) else Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }
    override suspend fun registerKeyTag(keyId: String, uid: String) = call { api.registerKeyTag(keyId, RegisterTagRequest(uid)) }

    private inline fun <T> call(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * Stateful in-memory backend used until the real one is ready. Mirrors the
 * server rules in API_CONTRACT.md (stock limits, checkout reduces stock, …).
 * [latencyMs] simulates network delay.
 */
class MockRepository(
    private val latencyMs: Long = 0,
    /** Demo data signs you in as a manager so every screen can be shown; tests can pick a cleaner. */
    var role: Role = Role.Manager,
) : WeCleanRepository {
    private val catalog = MockData.products.toMutableList()
    private val stock = MockData.products.associate { it.id to it.stock }.toMutableMap()
    private val minStock = mutableMapOf<String, Int>()
    private var restockCounter = 0
    private var productCounter = 9000
    private val cart = linkedMapOf<String, Int>()
    private val orders = mutableListOf<OrderSummary>()
    private val orderLines = mutableMapOf<String, Map<String, Int>>()
    private val extraShifts = mutableListOf<Shift>()
    private val deletedShifts = mutableSetOf<String>()
    private var shiftCounter = 0
    private val keys = MockData.keys.associateBy { it.id }.toMutableMap()
    private var orderCounter = 1000
    private var auditCounter = 0
    private var timeCounter = 0

    private suspend fun <T> ok(value: T): Result<T> {
        if (latencyMs > 0) delay(latencyMs)
        return Result.success(value)
    }

    private suspend fun <T> fail(message: String): Result<T> {
        if (latencyMs > 0) delay(latencyMs)
        return Result.failure(IllegalStateException(message))
    }

    private fun product(id: String): Product? =
        catalog.firstOrNull { it.id == id }?.let { it.copy(stock = stock[it.id] ?: it.stock, minStock = minStock[it.id] ?: it.minStock) }

    private fun cartSnapshot() = Cart(cart.mapNotNull { (id, qty) -> product(id)?.let { CartItem(it, qty) } })

    private fun now() = "2026-01-01T10:${(timeCounter++ % 60).toString().padStart(2, '0')}:00Z"

    // Shifts: the demo week repeats for every week in the requested range.
    override suspend fun getShifts(from: String, to: String): Result<List<Shift>> {
        val result = mutableListOf<Shift>()
        var monday = Dates.isoOf(Dates.mondayOf(Dates.epochOf(from)))
        while (monday <= to) {
            result += MockData.shiftsForWeek(monday).map { it.copy(id = "${it.id}-${it.date}") }
            monday = Dates.addDays(monday, 7)
        }
        result.removeAll { it.id in deletedShifts } // deleted or edited demo shifts (an edited one lives on in extraShifts)
        result += extraShifts
        return ok(result.filter { it.date in from..to }.distinctBy { it.id }
            .map { s -> clocks[s.id]?.let { (i, o) -> s.copy(clockedInAt = i, clockedOutAt = o) } ?: s })
    }

    override suspend fun getMe(): Result<Me> {
        val user = Session.user
        return ok(Me(user?.id ?: "demo", user?.name?.takeIf { it.isNotBlank() } ?: "Demo user", role = role.name, permissions = Permissions.forRole(role)))
    }

    private val people = MockData.people.toMutableList()
    override suspend fun getUsers() = ok(people.toList())
    private val roleChanges = mutableListOf<RoleChange>()
    override suspend fun setUserRole(userId: String, role: String): Result<Unit> {
        if (this.role == Role.Worker) return fail("403 Your role can't do this")
        val i = people.indexOfFirst { it.id == userId }
        if (i < 0) return fail("404 unknown user")
        val old = people[i].role
        if ((old == "Manager" || role == "Manager") && this.role != Role.Manager) return fail("403 only a Manager can give or remove the Manager role")
        people[i] = people[i].copy(role = role)
        roleChanges.add(0, RoleChange("${roleChanges.size + 1}", userId, people[i].name, Session.user?.name ?: "You", old, role, now()))
        return ok(Unit)
    }
    override suspend fun getRoleChanges() = ok(roleChanges.toList())

    /** Like the server's checkShiftFree: the employee's other shift overlapping [start, end) on [date], if any. */
    private fun clash(employeeId: String, date: String, start: String, end: String, self: String?) = extraShifts.firstOrNull {
        it.id != self && it.employeeId == employeeId && it.date == date && it.startTime < end && it.endTime > start
    }

    override suspend fun createShift(request: NewShiftRequest): Result<Shift> = createShift(request, self = null)

    private suspend fun createShift(request: NewShiftRequest, self: String?): Result<Shift> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        if (request.title.isBlank() || request.endTime <= request.startTime) return fail("400 Check the title and times")
        if (request.repeatWeeks !in 0..12) return fail("400 repeatWeeks must be 0–12")
        for (w in 0..request.repeatWeeks) {
            val date = Dates.addDays(request.date, 7 * w)
            clash(request.employeeId, date, request.startTime, request.endTime, self)?.let { return fail("409 already has a shift then on $date: ${it.title}") }
        }
        val type = ShiftType.entries.firstOrNull { it.name == request.type } ?: return fail("400 Unknown type")
        val employee = MockData.people.firstOrNull { it.id == request.employeeId } ?: return fail("400 Unknown employee")
        val location = MockData.areas.firstOrNull { it.id == request.areaId }?.name.orEmpty()
        val first = Shift("new-${++shiftCounter}", request.date, request.title.trim(), employee.name, type,
            "${request.startTime} – ${request.endTime}", location, request.notes, employee.id, request.startTime, request.endTime, request.areaId)
        extraShifts += first
        for (w in 1..request.repeatWeeks) extraShifts += first.copy(id = "new-${++shiftCounter}", date = Dates.addDays(request.date, 7 * w))
        return ok(first)
    }

    private val clocks = mutableMapOf<String, Pair<String?, String?>>() // shift id -> (in, out)
    override suspend fun clockShift(id: String, out: Boolean): Result<Shift> {
        val shift = extraShifts.firstOrNull { it.id == id }
            ?: getShifts(Dates.addDays(today(), -31), Dates.addDays(today(), 31)).getOrNull()?.firstOrNull { it.id == id }
            ?: return fail("404 Unknown shift")
        // Signed out (demo) there is no "me" to check against.
        val me = Session.user?.id
        if (me != null && shift.employeeId != me) return fail("409 not your shift, or already clocked in/out")
        val (inAt, outAt) = clocks[id] ?: (null to null)
        val next = when {
            !out && inAt == null -> now() to null
            out && inAt != null && outAt == null -> inAt to now()
            else -> return fail("409 Already clocked in/out")
        }
        clocks[id] = next
        return ok(shift.copy(clockedInAt = next.first, clockedOutAt = next.second))
    }

    override suspend fun updateShift(id: String, request: NewShiftRequest): Result<Shift> {
        val made = createShift(request.copy(repeatWeeks = 0), self = id).getOrElse { return Result.failure(it) }
        deleteShift(id)
        extraShifts.removeAll { it.id == made.id }
        val (inAt, outAt) = clocks[id] ?: (null to null) // the server keeps the clock times
        return ok(made.copy(id = id, clockedInAt = inAt, clockedOutAt = outAt).also { extraShifts += it })
    }

    override suspend fun deleteShift(id: String): Result<Unit> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        deletedShifts += id
        extraShifts.removeAll { it.id == id }
        return ok(Unit)
    }

    override suspend fun getPendingOrders() = ok(orders.filter { it.isPending })

    override suspend fun getLowStock() = ok(
        catalog.mapNotNull { product(it.id) }.filter { it.needsReorder }
            .sortedWith(compareBy<Product> { it.stock.toDouble() / maxOf(it.minStock, 1) }.thenBy { it.name })
            .map { it.copy(suggestedQuantity = suggestedReorder(it.stock, it.minStock)) }
    )

    override suspend fun getDashboard(): Result<Dashboard> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        val today = today()
        val week = (6 downTo 0).map { Dates.addDays(today, -it) }
        val taskDays = week.map { d -> DayValue(d, runs.keys.count { it.second == d }) }
        val used = orders.filter { it.status != "REJECTED" }
        val usedToday = used.sumOf { it.totalQuantity }
        val low = getLowStock().getOrThrow()
        val top = used.flatMap { orderLines[it.id].orEmpty().entries }.groupBy({ it.key }, { it.value })
            .map { (id, q) -> NamedQuantity(product(id)?.name ?: id, q.sum()) }.sortedByDescending { it.quantity }.take(5)
        return ok(Dashboard(
            generatedAt = now(),
            tasks = TaskStats(
                taskDays.last().value, tasks.size, taskDays.sumOf { it.value }, taskDays,
                areas = MockData.areas.map { a ->
                    val mine = tasks.filter { it.second == a.id }
                    AreaProgress(a.id, a.name, mine.count { (it.first to today) in runs }, mine.size)
                }.sortedBy { it.done.toDouble() / maxOf(it.total, 1) },
                people = runs.filterKeys { it.second in week }.values.groupingBy { it.by }.eachCount()
                    .map { (who, n) -> NamedQuantity(who, n) }.sortedByDescending { it.quantity },
            ),
            supplies = SupplyStats(usedToday, 0, week.map { DayValue(it, if (it == today) usedToday else 0) }, top),
            keys = KeyStats(keys.size, keys.values.count { it.checkedOutBy != null }, keys.values.count { it.overdue }),
            stock = StockStats(low.count { it.stock > 0 }, low.count { it.stock <= 0 }, low.take(5)),
            pendingOrders = orders.count { it.isPending },
        ))
    }

    override suspend fun setMinStock(productId: String, minStock: Int): Result<Product> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        if (minStock !in 0..100_000) return fail("400 minStock must be between 0 and 100000")
        if (product(productId) == null) return fail("404 Unknown product")
        this.minStock[productId] = minStock
        return ok(product(productId)!!)
    }

    override suspend fun receiveRestock(items: Map<String, Int>): Result<Restock> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        if (items.isEmpty() || items.values.any { it !in 1..100_000 }) return fail("400 Quantities must be between 1 and 100000")
        if (items.keys.any { product(it) == null }) return fail("404 Unknown product")
        items.forEach { (id, q) -> stock[id] = (stock[id] ?: 0) + q }
        return ok(Restock("RST-${++restockCounter}", now(), items.values.sum()))
    }

    override suspend fun approveOrder(id: String) = decide(id, approve = true)
    override suspend fun rejectOrder(id: String) = decide(id, approve = false)

    private suspend fun decide(id: String, approve: Boolean): Result<OrderSummary> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        val i = orders.indexOfFirst { it.id == id }
        if (i < 0) return fail("404 Unknown order")
        if (!orders[i].isPending) return fail("409 This order is already ${orders[i].status}")
        if (!approve) orderLines[id].orEmpty().forEach { (p, q) -> stock[p] = (stock[p] ?: 0) + q }
        val decided = orders[i].copy(status = if (approve) "APPROVED" else "REJECTED")
        orders[i] = decided
        notify("order_decided", "Order ${if (approve) "approved" else "rejected"}", "Your order ${decided.id} was ${decided.status.lowercase()}.")
        return ok(decided)
    }

    // Products
    override suspend fun searchProducts(query: String, status: StockStatus?) =
        ok(catalog.mapNotNull { product(it.id) }.filter { it.matches(query, status) })

    override suspend fun findProductByBarcode(barcode: String): Result<Product?> {
        val code = Barcodes.normalize(barcode)
        val p = catalog.firstOrNull { Barcodes.same(it.barcode, code) || it.id.equals(code, ignoreCase = true) }
        return ok(p?.let { product(it.id) })
    }

    override suspend fun createProduct(request: NewProductRequest): Result<Product> {
        val barcode = Barcodes.normalize(request.barcode)
        val name = request.name.trim()
        if (name.isEmpty() || barcode.isEmpty() || request.stock < 0) return fail("400 Name, barcode and stock are required")
        if (catalog.any { Barcodes.same(it.barcode, barcode) }) return fail("409 Barcode already exists")
        val created = Product("PRD-${++productCounter}", barcode, name, request.description.trim(), request.stock)
        catalog += created
        stock[created.id] = created.stock
        return ok(created)
    }

    // Cart
    override suspend fun getCart() = ok(cartSnapshot())

    override suspend fun addToCart(productId: String, quantity: Int): Result<Cart> =
        setCartQuantity(productId, (cart[productId] ?: 0) + quantity)

    override suspend fun setCartQuantity(productId: String, quantity: Int): Result<Cart> {
        val p = product(productId) ?: return fail("404 Unknown product")
        if (quantity > p.stock) return fail("409 Only ${p.stock} in stock")
        if (quantity <= 0) cart.remove(productId) else cart[productId] = quantity
        return ok(cartSnapshot())
    }

    override suspend fun removeFromCart(productId: String): Result<Cart> {
        cart.remove(productId)
        return ok(cartSnapshot())
    }

    override suspend fun clearCart(): Result<Cart> {
        cart.clear()
        return ok(cartSnapshot())
    }

    private val ordersByClientId = mutableMapOf<String, OrderSummary>()
    private val keyClientIds = mutableSetOf<String>()

    override suspend fun checkout(clientId: String?): Result<OrderSummary> {
        clientId?.let { id -> ordersByClientId[id]?.let { return ok(it) } }
        if (cart.isEmpty()) return fail("400 Cart is empty")
        if (cart.any { (id, qty) -> qty > (stock[id] ?: 0) }) return fail("409 Not enough stock")
        cart.forEach { (id, qty) -> stock[id] = (stock[id] ?: 0) - qty }
        val status = if (Permissions.forRole(role).ordersNeedApproval) "PENDING" else "APPROVED"
        val order = OrderSummary("ORD-${++orderCounter}", status, now(), cart.values.sum(), Session.user?.name ?: "You")
        orders.add(0, order)
        orderLines[order.id] = cart.toMap()
        if (order.isPending) notify("order_pending", "Order to approve", "${order.userName} ordered ${order.totalQuantity} item(s) (${order.id})")
        cart.clear()
        clientId?.let { ordersByClientId[it] = order }
        return ok(order)
    }

    override suspend fun getOrders() = ok(orders.toList())

    // Areas
    override suspend fun getAreas() = ok(MockData.areas)
    override suspend fun getAreaStats() = ok(MockData.areaStats)
    override suspend fun logAudit(areaId: String, note: String?) =
        ok(AuditResponse("AUD-${++auditCounter}", areaId, now()))

    /** Verified only when the key ring is present and the tag matches. */
    override suspend fun verifyKeyRing(keyRingId: String, nfcTag: String?): Result<KeyVerifyResponse> {
        val ring = MockData.areas.flatMap { it.keyRings }.firstOrNull { it.id == keyRingId }
            ?: return fail("404 Unknown key ring")
        val verified = ring.present && (ring.nfcTag == null || ring.nfcTag == nfcTag)
        return ok(KeyVerifyResponse(keyRingId, verified))
    }

    // Notifications: demo data adds one when an order is placed or decided.
    private val inbox = mutableListOf<AppNotification>()
    val devices = mutableSetOf<String>()
    private fun notify(kind: String, title: String, body: String) {
        inbox += AppNotification("${inbox.size + 1}", kind, title, body, createdAt = now())
    }

    override suspend fun registerDevice(token: String, platform: String): Result<Unit> { devices += token; return ok(Unit) }
    override suspend fun unregisterDevice(token: String): Result<Unit> { devices -= token; return ok(Unit) }
    override suspend fun getNotifications(after: String?): Result<List<AppNotification>> {
        val from = after?.toLongOrNull() ?: 0
        return ok(inbox.filter { it.idNumber > from }.takeLast(50))
    }
    override suspend fun markNotificationsRead(upTo: String): Result<Unit> {
        val n = upTo.toLongOrNull() ?: return fail("400 upTo")
        for (i in inbox.indices) if (inbox[i].idNumber <= n) inbox[i] = inbox[i].copy(read = true)
        return ok(Unit)
    }

    // Task checklists: each demo area gets the standard checklist.
    private data class Run(val by: String, val at: String, val note: String?, val photoId: String?)
    private val tasks = MockData.areas.flatMap { a ->
        MockData.checklist.mapIndexed { i, title -> Triple("${a.id}-t${i + 1}", a.id, title) }
    }.toMutableList()
    private val runs = mutableMapOf<Pair<String, String>, Run>() // (taskId, date) -> run
    private val photos = mutableMapOf<String, ByteArray>()
    private var taskCounter = 100
    private fun today() = now().take(10).let { MockData.today ?: it }

    private fun checklist(areaId: String, date: String): Checklist {
        val me = Session.user?.name ?: "You"
        val list = tasks.filter { it.second == areaId }.map { (id, _, title) ->
            val r = runs[id to date]
            val who = people.firstOrNull { it.id == assignees[id] }
            AreaTask(id, title, r != null, r?.by, r?.at, r?.note, r?.photoId, mine = r?.by == me, assignedToId = who?.id, assignedToName = who?.name)
        }
        val done = list.count { it.done }
        return Checklist(areaId, date, list, done, list.size, if (list.isEmpty()) 0 else done * 100 / list.size)
    }

    override suspend fun getChecklist(areaId: String, date: String?): Result<Checklist> {
        if (MockData.areas.none { it.id == areaId }) return fail("404 Unknown area")
        return ok(checklist(areaId, date ?: today()))
    }

    override suspend fun addAreaTask(areaId: String, title: String): Result<Checklist> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        if (title.isBlank()) return fail("400 Title is required")
        tasks += Triple("t${++taskCounter}", areaId, title.trim())
        return ok(checklist(areaId, today()))
    }

    private val assignees = mutableMapOf<String, String>()
    override suspend fun assignTask(taskId: String, userId: String?): Result<Checklist> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        val task = tasks.firstOrNull { it.first == taskId } ?: return fail("404 Unknown task")
        if (userId == null) assignees.remove(taskId)
        else if (people.none { it.id == userId }) return fail("400 unknown user")
        else assignees[taskId] = userId
        return ok(checklist(task.second, today()))
    }

    override suspend fun removeAreaTask(taskId: String): Result<Unit> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        if (!tasks.removeAll { it.first == taskId }) return fail("404 Unknown task")
        return ok(Unit)
    }

    override suspend fun editAreaTask(taskId: String, title: String?, move: String?): Result<Checklist> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        val i = tasks.indexOfFirst { it.first == taskId }
        if (i < 0) return fail("404 Unknown task")
        if (title != null) tasks[i] = tasks[i].copy(third = title.trim().ifEmpty { return fail("400 title must be 1–200 characters") })
        val area = tasks[i].second
        val inArea = tasks.indices.filter { tasks[it].second == area }
        val j = inArea.getOrNull(inArea.indexOf(i) + if (move == "up") -1 else 1)
        if (move != null && j != null) tasks[i] = tasks[j].also { tasks[j] = tasks[i] }
        return ok(checklist(area, today()))
    }

    override suspend fun tickTask(taskId: String, date: String, note: String?, photoId: String?): Result<Checklist> {
        val task = tasks.firstOrNull { it.first == taskId } ?: return fail("404 Unknown task")
        val key = taskId to date
        val old = runs[key]
        runs[key] = old?.copy(note = note ?: old.note, photoId = photoId ?: old.photoId)
            ?: Run(Session.user?.name ?: "You", now(), note, photoId)
        return ok(checklist(task.second, date))
    }

    override suspend fun untickTask(taskId: String, date: String): Result<Checklist> {
        val task = tasks.firstOrNull { it.first == taskId } ?: return fail("404 Unknown task")
        val r = runs[taskId to date]
        if (r != null && r.by != (Session.user?.name ?: "You") && role == Role.Worker) return fail("403 Only the person who did it or a manager")
        runs.remove(taskId to date)
        return ok(checklist(task.second, date))
    }

    override suspend fun uploadTaskPhoto(jpeg: ByteArray): Result<String> {
        val id = "p${photos.size + 1}"
        photos[id] = jpeg
        return ok(id)
    }

    override suspend fun downloadTaskPhoto(photoId: String) = photos[photoId]?.let { ok(it) } ?: fail("404 Unknown photo")

    private val reports = mutableListOf<ProblemReport>()
    override suspend fun getReports(areaId: String) =
        ok(reports.filter { it.areaId == areaId }.sortedWith(compareBy<ProblemReport> { it.resolved }.thenByDescending { it.createdAt }))
    override suspend fun createReport(areaId: String, description: String, photoId: String?): Result<ProblemReport> {
        val text = description.trim().take(1000)
        if (text.isEmpty() || MockData.areas.none { it.id == areaId }) return fail("400 Describe the problem")
        return ok(ProblemReport("r${reports.size + 1}", areaId, text, photoId, Session.user?.name ?: "You", now()).also { reports += it })
    }
    override suspend fun resolveReport(id: String): Result<ProblemReport> {
        if (role == Role.Worker) return fail("403 Your role can't do this")
        val i = reports.indexOfFirst { it.id == id && !it.resolved }
        if (i < 0) return fail("404 Unknown or already resolved report")
        reports[i] = reports[i].copy(resolved = true, resolvedBy = Session.user?.name ?: "You")
        return ok(reports[i])
    }

    // Keys
    override suspend fun getKeys() = ok(keys.values.toList())

    /** keyId → check-outs, newest first. Keys that start out checked out get an entry (key1 overdue). */
    private val keyHistory = keys.values.filter { it.checkedOutBy != null }.associate { k ->
        k.id to mutableListOf(KeyHistoryEntry("h-${k.id}", k.checkedOutBy!!, k.checkedOutAt ?: "2026-01-01T06:00:00Z",
            overdue = k.overdue, minutes = if (k.overdue) 13 * 60 else 60))
    }.toMutableMap()
    private var historyCounter = 0

    override suspend fun getKeyHistory(keyId: String): Result<List<KeyHistoryEntry>> {
        if (keyId !in keys) return fail("404 Unknown key")
        return ok(keyHistory[keyId].orEmpty().toList())
    }

    override suspend fun checkoutKey(keyId: String, clientId: String?): Result<KeyItem> {
        val key = keys[keyId] ?: return fail("404 Unknown key")
        if (clientId != null && !keyClientIds.add(clientId)) return ok(key) // a retry
        if (key.checkedOutBy != null) return fail("409 Already checked out by ${key.checkedOutBy}")
        val at = now()
        val updated = key.copy(checkedOutBy = Session.user?.name ?: "You", checkedOutAt = at, overdue = false)
        keys[keyId] = updated
        keyHistory.getOrPut(keyId) { mutableListOf() }.add(0, KeyHistoryEntry("h${++historyCounter}", updated.checkedOutBy!!, at))
        return ok(updated)
    }

    override suspend fun returnKey(keyId: String): Result<KeyItem> {
        val key = keys[keyId] ?: return fail("404 Unknown key")
        val updated = key.copy(checkedOutBy = null, checkedOutAt = null, overdue = false)
        keys[keyId] = updated
        keyHistory[keyId]?.let { list ->
            val i = list.indexOfFirst { it.returnedAt == null }
            if (i >= 0) {
                val me = Session.user?.name ?: "You"
                list[i] = list[i].copy(returnedAt = now(), late = list[i].overdue, overdue = false,
                    returnedBy = me.takeIf { it != list[i].userName })
            }
        }
        return ok(updated)
    }

    override suspend fun findKeyByTag(uid: String): Result<KeyItem?> =
        ok(keys.values.firstOrNull { NfcTag.normalize(it.tag.removePrefix("#")) == NfcTag.normalize(uid) })

    override suspend fun registerKeyTag(keyId: String, uid: String): Result<KeyItem> {
        val key = keys[keyId] ?: return fail("404 Unknown key")
        if (!NfcTag.isUid(uid)) return fail("400 Not a tag UID")
        if (keys.values.any { it.id != keyId && it.tag == uid }) return fail("409 Tag already registered to another key set")
        val updated = key.copy(tag = uid)
        keys[keyId] = updated
        return ok(updated)
    }
}

object ServiceLocator {
    val repository: WeCleanRepository by lazy {
        if (ApiConfig.useMockData) MockRepository(latencyMs = 400)
        // Offline mode: cached reads + queued writes on top of the server.
        else fi.metropolia.facilitymanagement.data.offline.OfflineRepository(BackendRepository(server = createRemoteRepository()))
    }
}
