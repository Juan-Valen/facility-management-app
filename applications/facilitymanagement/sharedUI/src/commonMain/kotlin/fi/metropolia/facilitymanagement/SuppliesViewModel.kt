package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.CartItem
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Immutable
data class SuppliesUiState(
    val query: String = "",
    val stockFilter: StockStatus? = null,
    /** Server search result for [query] + [stockFilter]. */
    val products: List<Product> = emptyList(),
    val isLoading: Boolean = false,
    /** Barcode scan result shown alone at the top of the list. */
    val scannedProduct: Product? = null,
    val detailsProduct: Product? = null,
    val cart: Cart = Cart(),
    val cartBusy: Boolean = false,
    val orders: List<OrderSummary> = emptyList(),
) {
    val visibleProducts: List<Product> get() = scannedProduct?.let { listOf(it) } ?: products
    val cartCount: Int get() = cart.totalQuantity
    fun inCart(productId: String): Int = cart.quantityOf(productId)
}

class SuppliesViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    private val searchDebounceMs: Long = 300,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SuppliesUiState())
    val uiState: StateFlow<SuppliesUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    /** Serializes cart requests so server responses apply in tap order. */
    private val cartMutex = Mutex()

    init {
        search(debounce = false)
        loadCart()
        loadOrders()
    }

    // Search
    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query, scannedProduct = null) }
        search(debounce = true)
    }

    fun setStockFilter(status: StockStatus?) {
        _uiState.update { it.copy(stockFilter = status, scannedProduct = null) }
        search(debounce = false)
    }

    fun refresh() {
        search(debounce = false)
        loadCart()
        loadOrders()
    }

    /** Cancels the previous request so only the latest query wins. */
    private fun search(debounce: Boolean) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounce && searchDebounceMs > 0) delay(searchDebounceMs)
            val s = _uiState.value
            _uiState.update { it.copy(isLoading = true) }
            repository.searchProducts(s.query, s.stockFilter)
                .onSuccess { list -> _uiState.update { it.copy(products = list) } }
                .onFailure { messages.show("Couldn't load supplies") }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    // Barcode
    /** Called with the decoded value from a barcode scanner (or manual entry). */
    fun onBarcodeScanned(code: String) {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.findProductByBarcode(trimmed)
                .onSuccess { p -> _uiState.update { it.copy(scannedProduct = p) } }
                .onFailure {
                    _uiState.update { it.copy(scannedProduct = null) }
                    messages.show("No product found for $trimmed")
                }
        }
    }

    fun clearScan() = _uiState.update { it.copy(scannedProduct = null) }

    fun showDetails(product: Product?) = _uiState.update { it.copy(detailsProduct = product) }

    // Cart
    fun addToCart(product: Product) {
        val current = _uiState.value.inCart(product.id)
        if (current >= product.stock) {
            messages.show(if (product.stock == 0) "${product.name} is out of stock" else "Only ${product.stock} in stock")
            return
        }
        mutateCart(optimistic = withQuantity(product, current + 1)) { repository.addToCart(product.id, 1) }
    }

    fun setQuantity(product: Product, quantity: Int) {
        val q = quantity.coerceIn(0, product.stock)
        if (quantity > product.stock) messages.show("Only ${product.stock} in stock")
        if (q == _uiState.value.inCart(product.id)) return
        mutateCart(optimistic = withQuantity(product, q)) { repository.setCartQuantity(product.id, q) }
    }

    fun increment(product: Product) = setQuantity(product, _uiState.value.inCart(product.id) + 1)
    fun decrement(product: Product) = setQuantity(product, _uiState.value.inCart(product.id) - 1)

    fun removeFromCart(product: Product) =
        mutateCart(optimistic = withQuantity(product, 0)) { repository.removeFromCart(product.id) }

    fun clearCart() = mutateCart(optimistic = Cart()) { repository.clearCart() }

    fun checkout() {
        if (_uiState.value.cart.isEmpty || _uiState.value.cartBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(cartBusy = true) }
            repository.checkout()
                .onSuccess { order ->
                    _uiState.update { it.copy(cart = Cart(), orders = listOf(order) + it.orders) }
                    messages.show("Order ${order.id} placed (${order.totalQuantity} items)")
                    search(debounce = false) // stock changed
                }
                .onFailure {
                    messages.show("Checkout failed: ${it.message ?: "try again"}")
                    loadCart()
                }
            _uiState.update { it.copy(cartBusy = false) }
        }
    }

    private fun loadCart() {
        viewModelScope.launch {
            repository.getCart().onSuccess { cart -> _uiState.update { it.copy(cart = cart) } }
        }
    }

    private fun loadOrders() {
        viewModelScope.launch {
            repository.getOrders().onSuccess { list -> _uiState.update { it.copy(orders = list) } }
        }
    }

    /** Local cart with [product] set to [quantity] (0 removes). Keeps item order. */
    private fun withQuantity(product: Product, quantity: Int): Cart {
        val items = _uiState.value.cart.items
        val exists = items.any { it.product.id == product.id }
        val updated = when {
            quantity <= 0 -> items.filterNot { it.product.id == product.id }
            exists -> items.map { if (it.product.id == product.id) it.copy(quantity = quantity) else it }
            else -> items + CartItem(product, quantity)
        }
        return Cart(updated)
    }

    /** Optimistic update: show [optimistic] now, then apply the server cart or roll back. */
    private fun mutateCart(optimistic: Cart, call: suspend () -> Result<Cart>) {
        val previous = _uiState.value.cart
        _uiState.update { it.copy(cart = optimistic) }
        viewModelScope.launch {
            cartMutex.withLock {
                call()
                    .onSuccess { cart -> _uiState.update { it.copy(cart = cart) } }
                    .onFailure {
                        _uiState.update { it.copy(cart = previous) }
                        messages.show("Cart update failed: ${it.message ?: "try again"}")
                    }
            }
        }
    }
}
