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
) {
    val status: StockStatus
        get() = when {
            stock <= 0 -> StockStatus.OutOfStock
            stock < LOW_STOCK_THRESHOLD -> StockStatus.LowStock
            else -> StockStatus.InStock
        }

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
)

@Serializable
data class KeyItem(
    val id: String,
    val name: String,
    val tag: String,
    val area: String,
    val checkedOutBy: String? = null,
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

@Serializable
data class OrderSummary(
    val id: String,
    val status: String,
    val createdAt: String,
    val totalQuantity: Int,
)

/** Calendar cell for the Shifts week strip (UI only, not from the API). */
data class WeekDay(val label: String, val date: String, val dayOfMonth: Int)

/** Calendar cell for the Shifts month grid (UI only). */
data class MonthCell(val date: String, val dayOfMonth: Int)
