package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.MockData
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SuppliesViewModelTest {
    private lateinit var vm: SuppliesViewModel
    private lateinit var bus: MessageBus
    private val state get() = vm.uiState.value
    private fun product(id: String) = state.products.first { it.id == id }

    @BeforeTest
    fun setUp() {
        TestMain.set()
        bus = MessageBus()
        vm = SuppliesViewModel(MockRepository(), bus, searchDebounceMs = 0)
    }

    @AfterTest
    fun tearDown() = TestMain.reset()

    @Test
    fun loadsAllProducts() = assertEquals(MockData.products.size, state.products.size)

    @Test
    fun searchByNameIdAndBarcode() {
        vm.onQueryChange("oxybright")
        assertEquals(listOf("PRD-3190"), state.products.map { it.id })
        vm.onQueryChange("prd-11")
        assertEquals(listOf("PRD-1105"), state.products.map { it.id })
        vm.onQueryChange("6430033334444")
        assertEquals(listOf("PRD-2240"), state.products.map { it.id })
        vm.onQueryChange("nothing-matches")
        assertTrue(state.products.isEmpty())
    }

    @Test
    fun stockFilterCombinesWithQuery() {
        vm.setStockFilter(StockStatus.LowStock)
        assertEquals(setOf("PRD-3190", "PRD-5021"), state.products.map { it.id }.toSet())
        vm.onQueryChange("bags")
        assertEquals(listOf("PRD-5021"), state.products.map { it.id })
    }

    @Test
    fun addToCartUpdatesBadgeAndCart() {
        vm.addToCart(product("PRD-7702"))
        vm.addToCart(product("PRD-7702"))
        vm.addToCart(product("PRD-1105"))
        assertEquals(3, state.cartCount)
        assertEquals(2, state.inCart("PRD-7702"))
        assertEquals(listOf("PRD-7702", "PRD-1105"), state.cart.items.map { it.product.id })
    }

    @Test
    fun cannotExceedStockOrAddOutOfStock() {
        val low = product("PRD-3190") // stock 6
        repeat(10) { vm.addToCart(low) }
        assertEquals(6, state.inCart(low.id))
        vm.addToCart(product("PRD-4410")) // stock 0
        assertEquals(0, state.inCart("PRD-4410"))
        assertNotNull(bus.last)
    }

    @Test
    fun stepperAndRemove() {
        val p = product("PRD-2240")
        vm.increment(p); vm.increment(p); vm.increment(p)
        vm.decrement(p)
        assertEquals(2, state.inCart(p.id))
        vm.setQuantity(p, 999)
        assertEquals(p.stock, state.inCart(p.id))
        vm.removeFromCart(p)
        assertEquals(0, state.cartCount)
    }

    @Test
    fun checkoutCreatesOrderReducesStockAndClearsCart() {
        val p = product("PRD-7702") // stock 18
        repeat(3) { vm.addToCart(p) }
        vm.checkout()
        assertTrue(state.cart.isEmpty)
        assertEquals(1, state.orders.size)
        assertEquals(3, state.orders.first().totalQuantity)
        assertEquals(15, product("PRD-7702").stock)
    }

    @Test
    fun detailsAndScanShowFreshStockAfterCheckout() {
        val p = product("PRD-7702") // stock 18
        vm.showDetails(p)
        vm.onBarcodeScanned(p.barcode)
        repeat(2) { vm.addToCart(p) }
        vm.checkout()
        assertEquals(16, state.detailsProduct?.stock)   // derived, not a stale copy
        assertEquals(16, state.scannedProduct?.stock)
        assertEquals(false, state.cartBusy)
    }

    @Test
    fun clearCart() {
        vm.addToCart(product("PRD-7702"))
        vm.clearCart()
        assertTrue(state.cart.isEmpty)
    }

    @Test
    fun barcodeScan() {
        vm.onBarcodeScanned("6430098765432")
        assertEquals(listOf("PRD-3190"), state.visibleProducts.map { it.id })
        vm.clearScan()
        assertEquals(MockData.products.size, state.visibleProducts.size)
        vm.onBarcodeScanned("000")
        assertNull(state.scannedProduct)
        assertEquals("No product found for 000", bus.last)
    }
}
