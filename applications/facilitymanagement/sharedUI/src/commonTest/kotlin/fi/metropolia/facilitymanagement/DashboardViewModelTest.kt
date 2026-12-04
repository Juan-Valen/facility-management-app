package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Dashboard
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Role
import fi.metropolia.facilitymanagement.data.TaskStats
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DashboardViewModelTest {
    @BeforeTest
    fun setUp() = TestMain.set()

    @AfterTest
    fun tearDown() = TestMain.reset()

    @Test
    fun managerSeesAWeekOfNumbers() = runTest {
        val repo = MockRepository(role = Role.Manager)
        repo.addToCart("PRD-1105", 3)
        repo.checkout()
        val vm = DashboardViewModel(repo, MutableStateFlow(Permissions.Manager))
        vm.load()
        val d = assertNotNull(vm.uiState.value.dashboard)
        assertEquals(7, d.tasks.days.size)
        assertEquals(7, d.supplies.days.size)
        assertEquals(3, d.supplies.usedWeek)
        assertEquals("NitriSafe Nitrile Gloves (M)", d.supplies.top.first().name)
        assertEquals(1, d.keys.overdue) // demo key1
        assertTrue(d.stock.items.size <= 5)
        assertEquals(d.stock.low + d.stock.out, repo.getLowStock().getOrThrow().size)
    }

    @Test
    fun cleanersDontLoadIt() = runTest {
        var calls = 0
        val repo = object : WeCleanRepository by MockRepository(role = Role.Worker) {
            override suspend fun getDashboard(): Result<Dashboard> { calls++; return Result.success(Dashboard()) }
        }
        val vm = DashboardViewModel(repo, MutableStateFlow(Permissions.Cleaner))
        vm.load()
        assertEquals(0, calls)
        assertNull(vm.uiState.value.dashboard)
    }

    @Test
    fun percentAndErrors() = runTest {
        var fail = true
        val repo = object : WeCleanRepository by MockRepository() {
            override suspend fun getDashboard(): Result<Dashboard> =
                if (fail) Result.failure(Exception("boom")) else Result.success(Dashboard(tasks = TaskStats(doneToday = 3, totalToday = 8)))
        }
        val vm = DashboardViewModel(repo, MutableStateFlow(Permissions.Manager))
        vm.load()
        assertEquals(UiText.Raw("boom"), vm.uiState.value.error)
        fail = false
        vm.load()
        assertNull(vm.uiState.value.error)
        assertEquals(37, vm.uiState.value.tasksPercent)
        vm.toggleTables()
        assertTrue(vm.uiState.value.showTables)
    }

    @Test
    fun weekdayLabels() {
        assertEquals("Fri", Dates.weekdayShort("2026-12-04"))
        assertEquals("Mon", Dates.weekdayShort("2026-11-30"))
    }
}
