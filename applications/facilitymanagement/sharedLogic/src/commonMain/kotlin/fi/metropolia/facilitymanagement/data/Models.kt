package fi.metropolia.facilitymanagement.data

import kotlinx.serialization.Serializable

// Domain models. They double as API DTOs: the backend must return JSON with
// the same field names (see backlog/API_CONTRACT.md).

@Serializable
enum class ShiftType { Normal, Training, Hazardous }

@Serializable
data class Shift(
    val id: String,
    /** ISO date, e.g. "2026-11-16". */
    val date: String,
    val title: String,
    val employee: String,
    val type: ShiftType,
    val time: String,
    val location: String,
    val notes: String = "",
    val employeeId: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val areaId: String? = null,
    /** Actual hours (ISO instants): when the worker clocked in / out. */
    val clockedInAt: String? = null,
    val clockedOutAt: String? = null,
)

enum class StockStatus { InStock, LowStock, OutOfStock }

@Serializable
data class Product(
    val id: String,
    val barcode: String,
    val name: String,
    val description: String,
    val stock: Int,
    val details: String = "",
    val imageUrl: String? = null,
    /** Below this the product is low stock (per product; managers set it). */
    val minStock: Int = LOW_STOCK_THRESHOLD,
    /** Reorder quantity, only in the low-stock list. */
    val suggestedQuantity: Int? = null,
) {
    val status: StockStatus
        get() = when {
            stock <= 0 -> StockStatus.OutOfStock
            stock < minStock -> StockStatus.LowStock
            else -> StockStatus.InStock
        }

    /** Low or out: needs reordering. */
    val needsReorder: Boolean get() = stock < minStock || stock <= 0

    companion object { const val LOW_STOCK_THRESHOLD = 10 }
}

@Serializable
enum class KeyKind { NfcRing, VaultMaster }

@Serializable
data class KeyRing(
    val id: String,
    val name: String,
    val info: String,
    val kind: KeyKind,
    val nfcTag: String? = null,
    val present: Boolean = true,
)

@Serializable
data class AreaStats(val activeZones: Int, val chemicals: Int, val keysOut: Int)

@Serializable
data class Area(
    val id: String,
    val name: String,
    val zone: String,
    val category: String,
    val lastCleaned: String,
    val chemicals: List<String> = emptyList(),
    val keyRings: List<KeyRing> = emptyList(),
    /** Today's checklist progress. */
    val tasksDone: Int = 0,
    val tasksTotal: Int = 0,
)

/** A notification from the server inbox (chat, order, low stock, overdue key, shift soon). */
@Serializable
data class AppNotification(
    val id: String,
    val kind: String,
    val title: String,
    val body: String = "",
    val data: Map<String, String> = emptyMap(),
    val createdAt: String = "",
    val read: Boolean = false,
) {
    val idNumber: Long get() = id.toLongOrNull() ?: 0
}

/** One task on an area's checklist, and whether it was done on the checklist's day. */
@Serializable
data class AreaTask(
    val id: String,
    val title: String,
    val done: Boolean = false,
    val doneBy: String? = null,
    val doneAt: String? = null,
    val note: String? = null,
    val photoId: String? = null,
    /** The signed-in user ticked it (they can untick it). */
    val mine: Boolean = false,
    /** Who a manager assigned it to (null: anyone). */
    val assignedToId: String? = null,
    val assignedToName: String? = null,
)

@Serializable
data class Checklist(
    val areaId: String,
    val date: String,
    val tasks: List<AreaTask> = emptyList(),
    val done: Int = 0,
    val total: Int = 0,
    val percent: Int = 0,
)

@Serializable
data class KeyItem(
    val id: String,
    val name: String,
    val tag: String,
    val area: String,
    val checkedOutBy: String? = null,
    /** Part 10: when the open checkout started (ISO UTC) and whether it's overdue (shift ended / 12 h). */
    val checkedOutAt: String? = null,
    val overdue: Boolean = false,
)

/** One check-out of a key set (`GET keys/{id}/history`), newest first. */
@Serializable
data class KeyHistoryEntry(
    val id: String,
    val userName: String,
    val checkedOutAt: String,
    val returnedAt: String? = null,
    /** Someone else (a manager) returned it. */
    val returnedBy: String? = null,
    /** Still out past the deadline. */
    val overdue: Boolean = false,
    /** Returned after the deadline. */
    val late: Boolean = false,
    /** How long it was (or has been) out. */
    val minutes: Int = 0,
)

@Serializable
data class CartItem(val product: Product, val quantity: Int)

/** Server-side cart of the logged-in user. */
@Serializable
data class Cart(val items: List<CartItem> = emptyList()) {
    val totalQuantity: Int get() = items.sumOf { it.quantity }
    val isEmpty: Boolean get() = items.isEmpty()
    fun quantityOf(productId: String): Int = items.firstOrNull { it.product.id == productId }?.quantity ?: 0
}

/** Manager dashboard (`GET dashboard`, part 11). Week = the last 7 days, today included. */
@Serializable
data class Dashboard(
    val generatedAt: String = "",
    val tasks: TaskStats = TaskStats(),
    val supplies: SupplyStats = SupplyStats(),
    val keys: KeyStats = KeyStats(),
    val stock: StockStats = StockStats(),
    val pendingOrders: Int = 0,
)

@Serializable data class DayValue(val date: String, val value: Int)
@Serializable data class NamedQuantity(val name: String, val quantity: Int)
@Serializable data class AreaProgress(val areaId: String, val name: String, val done: Int, val total: Int)
/** areas: today's done/total per area, least finished first; people: tasks each person ticked this week. */
@Serializable data class TaskStats(
    val doneToday: Int = 0, val totalToday: Int = 0, val doneWeek: Int = 0, val days: List<DayValue> = emptyList(),
    val areas: List<AreaProgress> = emptyList(), val people: List<NamedQuantity> = emptyList(),
)
@Serializable data class SupplyStats(val usedWeek: Int = 0, val deliveredWeek: Int = 0, val days: List<DayValue> = emptyList(), val top: List<NamedQuantity> = emptyList())
@Serializable data class KeyStats(val total: Int = 0, val out: Int = 0, val overdue: Int = 0)
@Serializable data class StockStats(val low: Int = 0, val out: Int = 0, val items: List<Product> = emptyList())

/** A delivery a manager marked as received (`POST restocks`). */
@Serializable data class Restock(val id: String, val createdAt: String, val totalQuantity: Int)

/** Refill to twice the minimum (same rule as the server). */
fun suggestedReorder(stock: Int, minStock: Int): Int = maxOf(1, 2 * minStock - maxOf(stock, 0))

@Serializable
data class OrderSummary(
    val id: String,
    val status: String,
    val createdAt: String,
    val totalQuantity: Int,
    /** Who ordered it (manager approval list). */
    val userName: String = "",
) {
    val isPending: Boolean get() = status == "PENDING"
    /** Placed offline, not on the server yet. */
    val isQueued: Boolean get() = status == "QUEUED"
}

/** Roles from the server: Manager and Supervisor manage, Worker is a cleaner. */
enum class Role { Manager, Supervisor, Worker;
    companion object {
        fun parse(value: String?): Role = entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: Worker
    }
}

/**
 * What the signed-in user may do; the server sends it with `GET me` (and checks every call itself).
 * The default is the least: a cleaner, so nothing extra shows before the role is known.
 */
@Serializable
data class Permissions(
    val planShifts: Boolean = false,
    val approveOrders: Boolean = false,
    val seeDashboard: Boolean = false,
    val registerTags: Boolean = false,
    val addProducts: Boolean = false,
    val ordersNeedApproval: Boolean = true,
) {
    companion object {
        val Cleaner = Permissions()
        val Manager = Permissions(planShifts = true, approveOrders = true, seeDashboard = true, registerTags = true,
            addProducts = true, ordersNeedApproval = false)
        fun forRole(role: Role) = if (role == Role.Worker) Cleaner else Manager
    }
}

/** `GET me`: the signed-in user as the server knows them. */
@Serializable
data class Me(
    val id: String,
    val name: String,
    val email: String = "",
    val role: String = "Worker",
    val permissions: Permissions = Permissions.forRole(Role.parse(role)),
) {
    val roleValue: Role get() = Role.parse(role)
}

/** A user in the manager's lists (shift planning, roles). */
@Serializable
data class UserSummary(val id: String, val name: String, val email: String = "", val role: String = "Worker")

/** One line of the role audit log (GET users/role-changes, managers). */
@Serializable
data class RoleChange(
    val id: String,
    val userId: String,
    val userName: String,
    val changedBy: String,
    val oldRole: String,
    val newRole: String,
    val changedAt: String,
)

/** Calendar cell for the Shifts week strip (UI only, not from the API). */
data class WeekDay(val label: String, val date: String, val dayOfMonth: Int)

/** Calendar cell for the Shifts month grid (UI only). */
data class MonthCell(val date: String, val dayOfMonth: Int)

/** A problem someone reported in an area (`areas/{id}/reports`); open ones first. */
@Serializable
data class ProblemReport(
    val id: String,
    val areaId: String,
    val description: String,
    val photoId: String? = null,
    val reportedBy: String = "",
    val createdAt: String = "",
    val resolved: Boolean = false,
    val resolvedBy: String? = null,
)
