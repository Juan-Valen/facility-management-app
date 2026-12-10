package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Barcodes
import fi.metropolia.facilitymanagement.data.Cart
import fi.metropolia.facilitymanagement.data.CartItem
import fi.metropolia.facilitymanagement.data.OrderSummary
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.remote.NewProductRequest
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
    /** Barcode of the last scan; the list shows only that product while set. */
    val scannedBarcode: String? = null,
    /** Product whose details dialog is open (id only — data is read from [products]/[cart]). */
    val detailsProductId: String? = null,
    val cart: Cart = Cart(),
    val cartBusy: Boolean = false,
    val orders: List<OrderSummary> = emptyList(),
    /** A scanned barcode that matched no product; shows the "not found" sheet. */
    val notFoundBarcode: String? = null,
    val savingProduct: Boolean = false,
    /** From the role: managers approve orders and add products; cleaners' orders wait for approval. */
    val permissions: Permissions = Permissions.Cleaner,
    /** Managers: cleaners' orders waiting for approval. */
    val pendingOrders: List<OrderSummary> = emptyList(),
    /** Order ids with an approve/reject call running. */
    val deciding: Set<String> = emptySet(),
    /** Managers: products below their minimum (part 9), shown as a "Suggested order" card. */
    val lowStockCount: Int = 0,
) {
    val canApprove: Boolean get() = permissions.approveOrders
    val canAddProducts: Boolean get() = permissions.addProducts
    // Derived, never stored: always reflects the latest stock after refresh/checkout.
    val scannedProduct: Product? get() = scannedBarcode?.let { b -> products.firstOrNull { it.barcode == b } }
    val detailsProduct: Product?
        get() = detailsProductId?.let { id ->
            products.firstOrNull { it.id == id } ?: cart.items.firstOrNull { it.product.id == id }?.product
        }
    val visibleProducts: List<Product> get() = if (scannedBarcode != null) listOfNotNull(scannedProduct) else products
    val cartCount: Int get() = cart.totalQuantity
    fun inCart(productId: String): Int = cart.quantityOf(productId)
}

class SuppliesViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    private val searchDebounceMs: Long = 300,
    permissions: StateFlow<Permissions> = AppGraph.user.permissions,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SuppliesUiState(permissions = permissions.value))
    val uiState: StateFlow<SuppliesUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    /** Serializes cart requests so server responses apply in tap order. */
    private val cartMutex = Mutex()

    init {
        search(debounce = false)
        loadCart()
        loadOrders()
        viewModelScope.launch {
            permissions.collect { p ->
                _uiState.update { it.copy(permissions = p, pendingOrders = if (p.approveOrders) it.pendingOrders else emptyList()) }
                if (p.approveOrders) loadPendingOrders()
                if (p.addProducts) loadLowStock()
            }
        }
    }

    // Search
    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query, scannedBarcode = null) }
        search(debounce = true)
    }

    fun setStockFilter(status: StockStatus?) {
        _uiState.update { it.copy(stockFilter = status, scannedBarcode = null) }
        search(debounce = false)
    }

    fun refresh() {
        search(debounce = false)
        loadCart()
        loadOrders()
        if (_uiState.value.canApprove) loadPendingOrders()
        loadLowStock()
    }

    /** Managers: how many products need reordering. */
    fun loadLowStock() {
        if (!_uiState.value.canAddProducts) return
        viewModelScope.launch {
            repository.getLowStock().onSuccess { list -> _uiState.update { it.copy(lowStockCount = list.size) } }
        }
    }

    // Order approval (managers)
    private fun loadPendingOrders() {
        viewModelScope.launch {
            repository.getPendingOrders().onSuccess { list -> _uiState.update { it.copy(pendingOrders = list) } }
        }
    }

    fun approveOrder(id: String) = decide(id, approve = true)
    fun rejectOrder(id: String) = decide(id, approve = false)

    private fun decide(id: String, approve: Boolean) {
        val s = _uiState.value
        if (!s.canApprove || id in s.deciding) return
        _uiState.update { it.copy(deciding = it.deciding + id) }
        viewModelScope.launch {
            (if (approve) repository.approveOrder(id) else repository.rejectOrder(id))
                .onSuccess { order ->
                    _uiState.update { st ->
                        st.copy(
                            pendingOrders = st.pendingOrders.filterNot { it.id == id },
                            orders = st.orders.map { if (it.id == id) order else it },
                        )
                    }
                    messages.show(if (approve) text(Res.string.order_x_approved, order.id) else text(Res.string.order_x_rejected_stock_returned, order.id))
                    if (!approve) search(debounce = false)
                }
                .onFailure { messages.show(text(Res.string.couldn_t_update_the_order_x, reason(it))) }
            _uiState.update { it.copy(deciding = it.deciding - id) }
        }
    }

    /** Cancels the previous request so only the latest query wins. */
    private fun search(debounce: Boolean) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounce && searchDebounceMs > 0) delay(searchDebounceMs)
            val s = _uiState.value
            _uiState.update { it.copy(isLoading = true) }
            try {
                repository.searchProducts(s.query, s.stockFilter)
                    .onSuccess { list -> _uiState.update { it.copy(products = list) } }
                    .onFailure { messages.show(text(Res.string.couldn_t_load_supplies)) }
            } finally {
                // Also runs when a newer search cancels this one, so the loading bar never sticks.
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    // Barcode
    /**
     * Called with the decoded value from a barcode scanner. A match opens its details at once;
     * an unknown code opens the "not found" sheet (search by name / add product / scan again).
     */
    fun onBarcodeScanned(code: String) {
        val normalized = Barcodes.normalize(code)
        if (normalized.isEmpty()) return
        viewModelScope.launch {
            repository.findProductByBarcode(normalized)
                .onSuccess { p ->
                    if (p == null) {
                        _uiState.update { it.copy(scannedBarcode = null, notFoundBarcode = normalized) }
                    } else {
                        showScannedProduct(p)
                    }
                }
                .onFailure { messages.show(text(Res.string.couldn_t_look_up_the_barcode)) }
        }
    }

    /** The scanner couldn't read a code (no camera, no barcode in the photo, …). */
    fun onScannerProblem(message: String) = messages.show(message)

    fun clearScan() = _uiState.update { it.copy(scannedBarcode = null) }

    fun dismissNotFound() = _uiState.update { it.copy(notFoundBarcode = null) }

    /** "Search by name" from the not-found sheet: close it and show the full list to search in. */
    fun searchInsteadOfScan() {
        _uiState.update { it.copy(notFoundBarcode = null, scannedBarcode = null, query = "", stockFilter = null) }
        search(debounce = false)
    }

    /** Adds the not-found barcode as a new product, then shows it like a successful scan. */
    fun createScannedProduct(name: String, description: String, stock: Int) {
        val barcode = _uiState.value.notFoundBarcode ?: return
        if (!_uiState.value.canAddProducts || name.isBlank() || stock < 0 || _uiState.value.savingProduct) return
        _uiState.update { it.copy(savingProduct = true) }
        viewModelScope.launch {
            try {
                repository.createProduct(NewProductRequest(barcode, name.trim(), description.trim(), stock))
                    .onSuccess { p ->
                        _uiState.update { it.copy(notFoundBarcode = null) }
                        messages.show(text(Res.string.x_added, p.name))
                        showScannedProduct(p)
                    }
                    .onFailure { messages.show(text(Res.string.couldn_t_add_the_product)) }
            } finally {
                _uiState.update { it.copy(savingProduct = false) }
            }
        }
    }

    /** Filters the list to [p] and opens its details; then reloads so later stock changes apply. */
    private fun showScannedProduct(p: Product) {
        _uiState.update { s ->
            val others = s.products.filterNot { it.id == p.id }
            s.copy(
                scannedBarcode = p.barcode, detailsProductId = p.id, notFoundBarcode = null,
                query = "", stockFilter = null, products = others + p,
            )
        }
        search(debounce = false)
    }

    fun showDetails(product: Product?) = _uiState.update { it.copy(detailsProductId = product?.id) }

    // Cart
    fun addToCart(product: Product) {
        val current = _uiState.value.inCart(product.id)
        if (current >= product.stock) {
            messages.show(if (product.stock == 0) text(Res.string.x_is_out_of_stock, product.name) else text(Res.string.only_x_in_stock, product.stock))
            return
        }
        mutateCart(optimistic = withQuantity(product, current + 1)) { repository.addToCart(product.id, 1) }
    }

    fun setQuantity(product: Product, quantity: Int) {
        val q = quantity.coerceIn(0, product.stock)
        if (quantity > product.stock) messages.show(text(Res.string.only_x_in_stock, product.stock))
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
        _uiState.update { it.copy(cartBusy = true) }
        viewModelScope.launch {
            // Same lock as cart edits: checkout runs only after every pending +/− has reached the server.
            cartMutex.withLock {
                try {
                    repository.checkout()
                        .onSuccess { order ->
                            _uiState.update { it.copy(cart = Cart(), orders = listOf(order) + it.orders) }
                            messages.show(
                                if (order.isQueued) text(Res.string.order_queued_offline_x, order.totalQuantity)
                                else if (order.isPending) text(Res.string.order_sent_for_approval_x_x, order.id, order.totalQuantity)
                                else text(Res.string.order_placed_x_x, order.id, order.totalQuantity)
                            )
                            if (_uiState.value.canApprove) loadPendingOrders()
                            search(debounce = false) // stock changed
                            loadLowStock()
                        }
                        .onFailure {
                            messages.show(text(Res.string.checkout_failed_x, reason(it)))
                            loadCart()
                        }
                } finally {
                    _uiState.update { it.copy(cartBusy = false) }
                }
            }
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
                        messages.show(text(Res.string.cart_update_failed_x, reason(it)))
                    }
            }
        }
    }
}
