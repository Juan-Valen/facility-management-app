package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.MonthCell
import fi.metropolia.facilitymanagement.data.Shift
import fi.metropolia.facilitymanagement.data.ShiftType
import fi.metropolia.facilitymanagement.data.WeekDay
import fi.metropolia.facilitymanagement.data.currentLocalEpochDay
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ShiftsUiState(
    val today: String,
    val selectedDate: String,
    /** Any date inside the month shown in month view. */
    val displayedMonth: String,
    val monthView: Boolean = false,
    val query: String = "",
    val filter: ShiftType? = null,
    val expandedIds: Set<String> = emptySet(),
    /** All loaded shifts grouped by ISO date. */
    val shiftsByDate: Map<String, List<Shift>> = emptyMap(),
    val isLoading: Boolean = false,
) {
    val week: List<WeekDay> get() = Dates.weekOf(Dates.epochOf(selectedDate))
    val weekNumber: Int get() = Dates.isoWeek(Dates.epochOf(selectedDate))
    val monthTitle: String get() = Dates.monthTitle(displayedMonth)
    val monthCells: List<MonthCell?> get() = Dates.monthGrid(displayedMonth)
    val isSearching: Boolean get() = query.isNotBlank()

    fun hasShifts(date: String): Boolean = !shiftsByDate[date].isNullOrEmpty()

    /** Selected day, or the whole week when searching. Sorted by date/time. */
    val visibleShifts: List<Shift>
        get() {
            val source = if (isSearching) week.flatMap { shiftsByDate[it.date].orEmpty() }
            else shiftsByDate[selectedDate].orEmpty()
            val q = query.trim()
            return source.filter {
                (filter == null || it.type == filter) &&
                    (q.isEmpty() || it.title.contains(q, true) || it.employee.contains(q, true) || it.location.contains(q, true))
            }.sortedWith(compareBy({ it.date }, { it.time }))
        }
}

class ShiftsViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    todayEpochDay: Long = currentLocalEpochDay(),
) : ViewModel() {

    private val today = Dates.isoOf(todayEpochDay)
    private val _uiState = MutableStateFlow(ShiftsUiState(today = today, selectedDate = today, displayedMonth = today))
    val uiState: StateFlow<ShiftsUiState> = _uiState.asStateFlow()

    /** Ranges ("from..to") already fetched; avoids refetching on every tap. */
    private val loadedRanges = mutableSetOf<String>()
    private var pendingLoads = 0

    init {
        ensureWeekLoaded(today)
    }

    // Selection & navigation
    fun selectDate(date: String) {
        _uiState.update { it.copy(selectedDate = date, displayedMonth = date) }
        ensureWeekLoaded(date)
    }

    fun previousWeek() = selectDate(Dates.addDays(_uiState.value.selectedDate, -7))
    fun nextWeek() = selectDate(Dates.addDays(_uiState.value.selectedDate, 7))
    fun goToToday() = selectDate(today)

    fun toggleMonthView() {
        val show = !_uiState.value.monthView
        _uiState.update { it.copy(monthView = show, displayedMonth = it.selectedDate) }
        if (show) ensureMonthLoaded(_uiState.value.displayedMonth)
    }

    fun previousMonth() = changeMonth(-1)
    fun nextMonth() = changeMonth(1)

    private fun changeMonth(delta: Int) {
        val month = Dates.addMonths(_uiState.value.displayedMonth, delta)
        _uiState.update { it.copy(displayedMonth = month) }
        ensureMonthLoaded(month)
    }

    /** Tapping a day in month view selects it and returns to week view. */
    fun selectFromMonth(date: String) {
        _uiState.update { it.copy(monthView = false) }
        selectDate(date)
    }

    // Filters
    fun onQueryChange(query: String) = _uiState.update { it.copy(query = query) }
    fun setFilter(type: ShiftType?) = _uiState.update { it.copy(filter = type) }
    fun toggleExpanded(id: String) = _uiState.update {
        it.copy(expandedIds = if (id in it.expandedIds) it.expandedIds - id else it.expandedIds + id)
    }

    fun refresh() {
        loadedRanges.clear()
        _uiState.update { it.copy(shiftsByDate = emptyMap()) }
        val s = _uiState.value
        if (s.monthView) ensureMonthLoaded(s.displayedMonth) else ensureWeekLoaded(s.selectedDate)
    }

    // Loading
    private fun ensureWeekLoaded(date: String) {
        val week = Dates.weekOf(Dates.epochOf(date))
        load(week.first().date, week.last().date)
    }

    private fun ensureMonthLoaded(date: String) {
        val (from, to) = Dates.monthRange(date)
        load(from, to)
    }

    private fun load(from: String, to: String) {
        val key = "$from..$to"
        if (!loadedRanges.add(key)) return
        viewModelScope.launch {
            pendingLoads++
            _uiState.update { it.copy(isLoading = true) }
            repository.getShifts(from, to)
                .onSuccess { list ->
                    _uiState.update { s ->
                        // Replace the range, keep other loaded dates.
                        val kept = s.shiftsByDate.filterKeys { it < from || it > to }
                        s.copy(shiftsByDate = kept + list.groupBy { it.date })
                    }
                }
                .onFailure {
                    loadedRanges.remove(key)
                    messages.show("Couldn't load shifts")
                }
            pendingLoads--
            _uiState.update { it.copy(isLoading = pendingLoads > 0) }
        }
    }
}
