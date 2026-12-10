package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.ShiftType
import fi.metropolia.facilitymanagement.data.SimpleDate
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShiftsViewModelTest {
    // Thursday 2026-11-19, ISO week 47
    private val thursday = Dates.toEpochDay(SimpleDate(2026, 11, 19))
    private var todayEpoch = thursday
    private lateinit var vm: ShiftsViewModel
    private val state get() = vm.uiState.value

    @BeforeTest
    fun setUp() {
        TestMain.set()
        todayEpoch = thursday
        vm = ShiftsViewModel(MockRepository(), MessageBus(), todayEpochDay = { todayEpoch })
    }

    @AfterTest
    fun tearDown() = TestMain.reset()

    @Test
    fun startsOnTodayWithWeekLoaded() {
        assertEquals("2026-11-19", state.selectedDate)
        assertEquals("2026-11-16", state.week.first().date)
        assertEquals(47, state.weekNumber)
        assertEquals(3, state.visibleShifts.size)
        assertFalse(state.isLoading)
    }

    @Test
    fun weekNavigationLoadsNewWeek() {
        vm.nextWeek()
        assertEquals("2026-11-26", state.selectedDate)
        assertEquals(48, state.weekNumber)
        assertEquals(3, state.visibleShifts.size)
        vm.previousWeek(); vm.previousWeek()
        assertEquals("2026-11-12", state.selectedDate)
        vm.goToToday()
        assertEquals("2026-11-19", state.selectedDate)
    }

    @Test
    fun yearBoundaryWeek() {
        vm.selectDate("2026-12-31")
        assertEquals(53, state.weekNumber)
        vm.nextWeek()
        assertEquals("2027-01-07", state.selectedDate)
        assertEquals(1, state.weekNumber)
    }

    @Test
    fun monthViewLoadsWholeMonth() {
        vm.toggleMonthView()
        assertTrue(state.monthView)
        assertEquals("November 2026", state.monthTitle)
        assertEquals(42, state.monthCells.size) // Nov 2026 starts on Sunday: 6 blanks + 30 days, padded to 6 weeks
    }

    @Test
    fun monthNavigationAndSelect() {
        vm.toggleMonthView()
        vm.nextMonth()
        assertEquals("December 2026", state.monthTitle)
        assertTrue(state.hasShifts("2026-12-03")) // Thursday
        assertFalse(state.hasShifts("2026-12-06")) // Sunday
        vm.selectFromMonth("2026-12-03")
        assertFalse(state.monthView)
        assertEquals("2026-12-03", state.selectedDate)
        assertEquals(3, state.visibleShifts.size)
    }

    @Test
    fun sundayIsEmptyAndFilterWorks() {
        vm.selectDate("2026-11-22")
        assertTrue(state.visibleShifts.isEmpty())
        vm.selectDate("2026-11-19")
        vm.setFilter(ShiftType.Hazardous)
        assertEquals(listOf("Terminal Bio"), state.visibleShifts.map { it.title })
    }

    @Test
    fun searchCoversWholeWeekSortedByDate() {
        vm.onQueryChange("sarah")
        val dates = state.visibleShifts.map { it.date }
        assertTrue(dates.size >= 3)
        assertEquals(dates.sorted(), dates)
        assertTrue(state.visibleShifts.all { it.employee.contains("Sarah") })
    }

    @Test
    fun todayMovesAfterMidnightAndSelectionFollows() {
        todayEpoch = thursday + 1
        vm.refreshToday()
        assertEquals("2026-11-20", state.today)
        assertEquals("2026-11-20", state.selectedDate)
        vm.selectDate("2026-11-16")
        todayEpoch = thursday + 2
        vm.refreshToday()
        assertEquals("2026-11-21", state.today)
        assertEquals("2026-11-16", state.selectedDate) // user's own selection is kept
    }

    @Test
    fun datesWithShiftsDrivesCalendarDots() {
        assertTrue("2026-11-19" in state.datesWithShifts)
        assertFalse("2026-11-22" in state.datesWithShifts) // Sunday
    }

    @Test
    fun expandToggle() {
        val id = state.visibleShifts.first().id
        vm.toggleExpanded(id)
        assertTrue(id in state.expandedIds)
        vm.toggleExpanded(id)
        assertFalse(id in state.expandedIds)
    }
}
