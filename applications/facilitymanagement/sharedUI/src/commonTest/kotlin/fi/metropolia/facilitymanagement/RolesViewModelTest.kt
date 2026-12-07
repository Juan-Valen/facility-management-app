package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Role
import fi.metropolia.facilitymanagement.data.ShiftType
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.UserDto
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Role gating lives in the shared ViewModels: a cleaner can't reach manager actions even if a button is shown. */
class RolesViewModelTest {
    private val todayEpoch = 20_800L // a Monday-independent fixed day

    @BeforeTest
    fun setUp() = TestMain.set()

    @AfterTest
    fun tearDown() {
        TestMain.reset()
        Session.clear()
    }

    @Test
    fun cleanerCannotPlanOrDeleteShifts() {
        val repo = MockRepository(role = Role.Worker)
        val vm = ShiftsViewModel(repo, MessageBus(), { todayEpoch }, MutableStateFlow(Permissions.Cleaner))
        assertFalse(vm.uiState.value.canPlan)
        vm.openPlanForm()
        assertNull(vm.uiState.value.planForm)
        val before = vm.uiState.value.visibleShifts
        before.firstOrNull()?.let { vm.deleteShift(it) }
        assertEquals(before, vm.uiState.value.visibleShifts)
    }

    @Test
    fun managerPlansAndDeletesAShift() {
        val bus = MessageBus()
        val vm = ShiftsViewModel(MockRepository(role = Role.Manager), bus, { todayEpoch }, MutableStateFlow(Permissions.Manager))
        vm.openPlanForm()
        val form = assertNotNull(vm.uiState.value.planForm)
        assertTrue(vm.uiState.value.staff.isNotEmpty())
        assertFalse(form.canSave)
        vm.updatePlanForm { it.copy(title = "Window round", employeeId = vm.uiState.value.staff.first().id, type = ShiftType.Training) }
        vm.updatePlanForm { it.copy(startTime = "12:00", endTime = "09:00") }
        assertFalse(vm.uiState.value.planForm!!.canSave)
        vm.updatePlanForm { it.copy(startTime = "09:00", endTime = "12:00") }
        vm.savePlan()
        assertNull(vm.uiState.value.planForm)
        val planned = vm.uiState.value.visibleShifts.first { it.title == "Window round" }
        assertEquals("09:00 – 12:00", planned.time)
        // Edit: the form opens filled in; saving replaces the shift in place (same id).
        vm.openPlanForm(planned)
        assertEquals("Window round", vm.uiState.value.planForm!!.title)
        vm.updatePlanForm { it.copy(endTime = "13:00") }
        vm.savePlan()
        val edited = vm.uiState.value.visibleShifts.single { it.title == "Window round" }
        assertEquals(planned.id to "09:00 – 13:00", edited.id to edited.time)
        vm.deleteShift(edited)
        assertTrue(vm.uiState.value.visibleShifts.none { it.id == edited.id })
    }

    @Test
    fun losingTheManagerRoleClosesThePlanForm() {
        val perms = MutableStateFlow(Permissions.Manager)
        val vm = ShiftsViewModel(MockRepository(), MessageBus(), { todayEpoch }, perms)
        vm.openPlanForm()
        perms.value = Permissions.Cleaner
        assertFalse(vm.uiState.value.canPlan)
        assertNull(vm.uiState.value.planForm)
    }

    @Test
    fun cleanerOrderWaitsForApprovalAndManagerApprovesIt() {
        val repo = MockRepository(role = Role.Worker)
        val bus = MessageBus()
        val cleaner = SuppliesViewModel(repo, bus, searchDebounceMs = 0, permissions = MutableStateFlow(Permissions.Cleaner))
        val p = cleaner.uiState.value.products.first { it.stock > 3 }
        cleaner.addToCart(p)
        cleaner.checkout()
        assertEquals("order_sent_for_approval_x_x", bus.lastKey)
        assertTrue(cleaner.uiState.value.orders.first().isPending)
        assertTrue(cleaner.uiState.value.pendingOrders.isEmpty()) // cleaners don't see the approval list
        cleaner.approveOrder(cleaner.uiState.value.orders.first().id)
        assertTrue(cleaner.uiState.value.orders.first().isPending) // and can't approve
    }

    @Test
    fun managerRejectsAndStockComesBack() {
        // One "server" (the mock), two people: the cleaner orders, then the manager decides.
        val repo = MockRepository(role = Role.Worker)
        val cleaner = SuppliesViewModel(repo, MessageBus(), searchDebounceMs = 0, permissions = MutableStateFlow(Permissions.Cleaner))
        val p = cleaner.uiState.value.products.first { it.stock > 3 }
        cleaner.addToCart(p)
        cleaner.addToCart(p)
        cleaner.checkout()

        repo.role = Role.Manager
        val bus = MessageBus()
        val manager = SuppliesViewModel(repo, bus, searchDebounceMs = 0, permissions = MutableStateFlow(Permissions.Manager))
        assertEquals(1, manager.uiState.value.pendingOrders.size)
        assertEquals(p.stock - 2, manager.uiState.value.products.first { it.id == p.id }.stock)
        manager.rejectOrder(manager.uiState.value.pendingOrders.first().id)
        assertTrue(manager.uiState.value.pendingOrders.isEmpty())
        assertEquals(p.stock, manager.uiState.value.products.first { it.id == p.id }.stock)
        assertEquals("order_x_rejected_stock_returned", bus.lastKey)
    }

    @Test
    fun theServerStillRefusesWhenTheAppThinksYouAreAManager() {
        val repo = MockRepository(role = Role.Worker)
        val cleaner = SuppliesViewModel(repo, MessageBus(), searchDebounceMs = 0, permissions = MutableStateFlow(Permissions.Cleaner))
        cleaner.addToCart(cleaner.uiState.value.products.first { it.stock > 3 })
        cleaner.checkout()
        val bus = MessageBus()
        val stale = SuppliesViewModel(repo, bus, searchDebounceMs = 0, permissions = MutableStateFlow(Permissions.Manager))
        stale.approveOrder(cleaner.uiState.value.orders.first().id)
        assertEquals("couldn_t_update_the_order_x", bus.lastKey)
    }

    @Test
    fun cleanerCannotAddProductsOrRegisterTags() {
        val supplies = SuppliesViewModel(MockRepository(), MessageBus(), searchDebounceMs = 0, permissions = MutableStateFlow(Permissions.Cleaner))
        supplies.onBarcodeScanned("4006381333931")
        assertNotNull(supplies.uiState.value.notFoundBarcode)
        supplies.createScannedProduct("New thing", "", 5)
        assertNotNull(supplies.uiState.value.notFoundBarcode) // nothing saved
        assertFalse(supplies.uiState.value.canAddProducts)

        val nfc = NfcViewModel(MockRepository(), MessageBus(), MutableStateFlow(Permissions.Cleaner))
        assertFalse(nfc.uiState.value.canRegister)
        nfc.setMode(NfcMode.Register)
        assertEquals(NfcMode.Scan, nfc.uiState.value.mode)
    }

    @Test
    fun userSessionDefaultsToCleanerAndLoadsTheRole() = runTest {
        val session = UserSession()
        assertEquals(Permissions.Cleaner, session.permissions.value)
        assertTrue(session.load(MockRepository(role = Role.Manager)))
        assertEquals(Permissions.Manager, session.permissions.value)
        session.set(Me("1", "Bob", role = "Worker"))
        assertFalse(session.permissions.value.registerTags)
        assertTrue(session.permissions.value.ordersNeedApproval)
    }

    @Test
    fun workerClocksInAndOutOfTheirShiftToday() {
        val bus = MessageBus()
        val repo = MockRepository(role = Role.Manager)
        val me = MutableStateFlow<Me?>(null)
        val vm = ShiftsViewModel(repo, bus, { todayEpoch }, MutableStateFlow(Permissions.Manager), me)
        vm.openPlanForm()
        val person = vm.uiState.value.staff.first()
        me.value = Me(person.id, person.name, role = "Worker", permissions = Permissions.Cleaner)
        // MockRepository only checks shift ownership for a signed-in user.
        Session.user = UserDto(person.id, person.name, "Worker")
        vm.updatePlanForm { it.copy(title = "Lobby", employeeId = person.id, startTime = "08:00", endTime = "12:00") }
        vm.savePlan()
        val shift = vm.uiState.value.visibleShifts.single { it.title == "Lobby" }
        assertTrue(vm.canClock(shift))
        vm.clock(shift)
        val inShift = vm.uiState.value.visibleShifts.single { it.title == "Lobby" }
        assertNotNull(inShift.clockedInAt)
        vm.clock(inShift)
        val done = vm.uiState.value.visibleShifts.single { it.title == "Lobby" }
        assertNotNull(done.clockedOutAt)
        assertFalse(vm.canClock(done))
        assertEquals("clocked_out", bus.lastKey)
    }
}
