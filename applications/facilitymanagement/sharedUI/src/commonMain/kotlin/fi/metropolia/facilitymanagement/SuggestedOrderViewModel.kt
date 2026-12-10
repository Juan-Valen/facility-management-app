package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import fi.metropolia.facilitymanagement.data.suggestedReorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One product to reorder; [quantity] 0 leaves it out of the delivery. */
data class ReorderLine(val product: Product, val quantity: Int)

data class SuggestedOrderUiState(
    val lines: List<ReorderLine> = emptyList(),
    val isLoading: Boolean = false,
    val loaded: Boolean = false,
    val receiving: Boolean = false,
    /** Product whose minimum is being edited. */
    val editingMinFor: String? = null,
    val error: UiText? = null,
    val permissions: Permissions = Permissions.Cleaner,
) {
    val canManage: Boolean get() = permissions.addProducts
    val totalQuantity: Int get() = lines.sumOf { it.quantity }
    val productCount: Int get() = lines.count { it.quantity > 0 }
    val editingMin: Product? get() = editingMinFor?.let { id -> lines.firstOrNull { it.product.id == id }?.product }
}

/**
 * "Suggested order" (part 9): products below their minimum, prefilled with the suggested reorder quantity
 * (refill to twice the minimum). Managers adjust it, order from the supplier and mark the delivery received,
 * which adds the quantities to stock.
 */
class SuggestedOrderViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    permissions: StateFlow<Permissions> = AppGraph.user.permissions,
) : ViewModel() {
    private val _uiState = MutableStateFlow(SuggestedOrderUiState(permissions = permissions.value))
    val uiState: StateFlow<SuggestedOrderUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { permissions.collect { p -> _uiState.update { it.copy(permissions = p) } } }
    }

    fun load() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            repository.getLowStock()
                .onSuccess { list ->
                    _uiState.update { s ->
                        // Keep quantities the manager already changed for products still on the list.
                        val edited = s.lines.associate { it.product.id to it.quantity }
                        s.copy(
                            lines = list.map { p -> ReorderLine(p, edited[p.id] ?: p.suggestedQuantity ?: suggestedReorder(p.stock, p.minStock)) },
                            isLoading = false, loaded = true,
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, loaded = true, error = e.messageOr(text(Res.string.couldn_t_load_low_stock))) } }
        }
    }

    fun setQuantity(productId: String, quantity: Int) = _uiState.update { s ->
        s.copy(lines = s.lines.map { if (it.product.id == productId) it.copy(quantity = quantity.coerceIn(0, MAX_QUANTITY)) else it })
    }

    fun increment(productId: String) = change(productId, +1)
    fun decrement(productId: String) = change(productId, -1)
    private fun change(productId: String, by: Int) {
        val q = _uiState.value.lines.firstOrNull { it.product.id == productId }?.quantity ?: return
        setQuantity(productId, q + by)
    }

    /** Back to the suggested quantities. */
    fun resetQuantities() = _uiState.update { s ->
        s.copy(lines = s.lines.map { it.copy(quantity = it.product.suggestedQuantity ?: suggestedReorder(it.product.stock, it.product.minStock)) })
    }

    /** Plain-text order list (to send to the supplier). */
    fun orderText(): String = buildString {
        appendLine("Order")
        _uiState.value.lines.filter { it.quantity > 0 }.forEach { appendLine("${it.quantity} × ${it.product.name} (${it.product.barcode.ifBlank { it.product.id }})") }
    }.trimEnd()

    /** The delivery arrived: add the quantities to stock. */
    fun receiveDelivery() {
        val s = _uiState.value
        if (!s.canManage || s.receiving || s.productCount == 0) return
        val items = s.lines.filter { it.quantity > 0 }.associate { it.product.id to it.quantity }
        _uiState.update { it.copy(receiving = true) }
        viewModelScope.launch {
            repository.receiveRestock(items)
                .onSuccess { r ->
                    messages.show(text(Res.string.delivery_received_x_items_added_to, r.totalQuantity))
                    _uiState.update { it.copy(receiving = false, lines = emptyList()) }
                    load()
                }
                .onFailure { e ->
                    messages.show(text(Res.string.couldn_t_save_the_delivery_x, reason(e)))
                    _uiState.update { it.copy(receiving = false) }
                }
        }
    }

    fun editMin(productId: String?) = _uiState.update { it.copy(editingMinFor = productId) }

    fun saveMin(productId: String, minStock: Int) {
        if (!_uiState.value.canManage) return
        _uiState.update { it.copy(editingMinFor = null) }
        viewModelScope.launch {
            repository.setMinStock(productId, minStock)
                .onSuccess { p ->
                    messages.show(text(Res.string.x_low_stock_below_x, p.name, p.minStock))
                    load()
                }
                .onFailure { e -> messages.show(text(Res.string.couldn_t_change_the_minimum_x, reason(e))) }
        }
    }

    companion object {
        const val MAX_QUANTITY = 100_000
    }
}
