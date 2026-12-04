package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Product
import fi.metropolia.facilitymanagement.data.Role
import fi.metropolia.facilitymanagement.data.StockStatus
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.suggestedReorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SuggestedOrderViewModelTest {
    @BeforeTest
    fun setUp() = TestMain.set()

    @AfterTest
    fun tearDown() = TestMain.reset()

    private fun vm(repo: MockRepository = MockRepository(role = Role.Manager), bus: MessageBus = MessageBus(), p: Permissions = Permissions.Manager) =
        SuggestedOrderViewModel(repo, bus, MutableStateFlow(p))

    @Test
    fun lowStockUsesEachProductsMinimum() {
        val p = Product("P", "1", "Gloves", "", stock = 15, minStock = 20)
        assertEquals(StockStatus.LowStock, p.status)
        assertEquals(StockStatus.InStock, p.copy(minStock = 10).status)
        assertEquals(StockStatus.OutOfStock, p.copy(stock = 0, minStock = 0).status)
        assertEquals(25, suggestedReorder(15, 20))
        assertEquals(20, suggestedReorder(-2, 10))
        assertEquals(1, suggestedReorder(50, 10))
    }

    @Test
    fun prefillsSuggestedQuantitiesEmptiestFirst() = runTest {
        val vm = vm()
        vm.load()
        val lines = vm.uiState.value.lines
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.all { it.product.needsReorder })
        lines.forEach { assertEquals(suggestedReorder(it.product.stock, it.product.minStock), it.quantity) }
        val ratios = lines.map { it.product.stock.toDouble() / it.product.minStock }
        assertEquals(ratios.sorted(), ratios)
    }

    @Test
    fun editedQuantitiesAreKeptOnReloadAndResettable() = runTest {
        val vm = vm()
        vm.load()
        val id = vm.uiState.value.lines.first().product.id
        vm.setQuantity(id, 7)
        vm.increment(id)
        vm.load()
        assertEquals(8, vm.uiState.value.lines.first { it.product.id == id }.quantity)
        vm.setQuantity(id, -5)
        assertEquals(0, vm.uiState.value.lines.first { it.product.id == id }.quantity)
        assertEquals(vm.uiState.value.lines.size - 1, vm.uiState.value.productCount)
        vm.resetQuantities()
        assertTrue(vm.uiState.value.lines.all { it.quantity > 0 })
        assertTrue(vm.orderText().lines().size == vm.uiState.value.lines.size + 1)
    }

    @Test
    fun receivingTheDeliveryAddsStockAndClearsTheList() = runTest {
        val repo = MockRepository(role = Role.Manager)
        val bus = MessageBus()
        val vm = vm(repo, bus)
        vm.load()
        val total = vm.uiState.value.totalQuantity
        vm.receiveDelivery()
        assertEquals(text(Res.string.delivery_received_x_items_added_to, total), bus.last)
        assertTrue(repo.getLowStock().getOrThrow().isEmpty()) // everything refilled to 2× minimum
        assertTrue(vm.uiState.value.lines.isEmpty())
        assertFalse(vm.uiState.value.receiving)
    }

    @Test
    fun changingTheMinimumMovesAProductOntoTheList() = runTest {
        val repo = MockRepository(role = Role.Manager)
        val vm = vm(repo)
        vm.load()
        val before = vm.uiState.value.lines.size
        val healthy = repo.searchProducts("").getOrThrow().first { it.status == StockStatus.InStock }
        vm.saveMin(healthy.id, healthy.stock + 1)
        assertEquals(before + 1, vm.uiState.value.lines.size)
        assertEquals(healthy.stock + 1, vm.uiState.value.lines.first { it.product.id == healthy.id }.product.minStock)
    }

    @Test
    fun cleanersSeeTheListButCannotReceiveOrChangeMinimums() = runTest {
        val repo = MockRepository(role = Role.Worker)
        val vm = vm(repo, p = Permissions.Cleaner)
        vm.load()
        val stockBefore = repo.searchProducts("").getOrThrow().associate { it.id to it.stock }
        vm.receiveDelivery()
        vm.saveMin(vm.uiState.value.lines.first().product.id, 1000)
        assertEquals(stockBefore, repo.searchProducts("").getOrThrow().associate { it.id to it.stock })
        assertFalse(vm.uiState.value.canManage)
    }

    @Test
    fun suppliesShowsHowManyNeedReorderingForManagers() = runTest {
        val manager = SuppliesViewModel(MockRepository(role = Role.Manager), MessageBus(), 0, MutableStateFlow(Permissions.Manager))
        assertTrue(manager.uiState.value.lowStockCount > 0)
        val cleaner = SuppliesViewModel(MockRepository(role = Role.Worker), MessageBus(), 0, MutableStateFlow(Permissions.Cleaner))
        assertEquals(0, cleaner.uiState.value.lowStockCount)
    }
}
