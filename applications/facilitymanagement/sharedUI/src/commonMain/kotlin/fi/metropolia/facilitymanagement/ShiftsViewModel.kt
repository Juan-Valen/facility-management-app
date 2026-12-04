package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.data.remote.NewShiftRequest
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

/** "Plan shift" form (managers). Times are "HH:MM". */
@Immutable
data class PlanShiftForm(
    val date: String,
    val title: String = "",
    val employeeId: String? = null,
    val type: ShiftType = ShiftType.Normal,
    val startTime: String = "08:00",
    val endTime: String = "16:00",
    val areaId: String? = null,
    val notes: String = "",
    val saving: Boolean = false,
    val error: UiText? = null,
) {
    val timesValid: Boolean get() = TIME.matches(startTime) && TIME.matches(endTime) && endTime > startTime
    val canSave: Boolean get() = title.isNotBlank() && employeeId != null && timesValid && !saving

    private companion object {
        val TIME = Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$")
    }
}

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
    /** Managers plan and delete shifts (from the role). */
    val canPlan: Boolean = false,
    val planForm: PlanShiftForm? = null,
    /** People and areas for the plan form (loaded when it opens). */
    val staff: List<UserSummary> = emptyList(),
    val areas: List<Area> = emptyList(),
) {
    // Derived values are computed once per state instance (not on every read), so the calendar
    // gets stable inputs and only redraws when they actually change.
    val week: List<WeekDay> = Dates.weekOf(Dates.epochOf(selectedDate))
    val weekNumber: Int = Dates.isoWeek(Dates.epochOf(selectedDate))
    val monthTitle: String = Dates.monthTitle(displayedMonth)
    val monthCells: List<MonthCell?> = Dates.monthGrid(displayedMonth)
    val isSearching: Boolean = query.isNotBlank()

    /** Dates that have at least one shift (dots in the calendar). */
    val datesWithShifts: Set<String> = shiftsByDate.filterValues { it.isNotEmpty() }.keys

    fun hasShifts(date: String): Boolean = date in datesWithShifts

    /** Selected day, or the whole week when searching. Sorted by date/time. */
    val visibleShifts: List<Shift> = run {
        val source = if (isSearching) week.flatMap { shiftsByDate[it.date].orEmpty() }
        else shiftsByDate[selectedDate].orEmpty()
        val q = query.trim()
        source.filter {
            (filter == null || it.type == filter) &&
                (q.isEmpty() || it.title.contains(q, true) || it.employee.contains(q, true) || it.location.contains(q, true))
        }.sortedWith(compareBy({ it.date }, { it.time }))
    }
}

class ShiftsViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
    /** Source of "today" (epoch day). Re-read on resume so the calendar is right after midnight. */
    private val todayEpochDay: () -> Long = ::currentLocalEpochDay,
    permissions: StateFlow<Permissions> = AppGraph.user.permissions,
) : ViewModel() {

    private var today = Dates.isoOf(todayEpochDay())
    private val _uiState = MutableStateFlow(
        ShiftsUiState(today = today, selectedDate = today, displayedMonth = today, canPlan = permissions.value.planShifts)
    )
    val uiState: StateFlow<ShiftsUiState> = _uiState.asStateFlow()

    /** Ranges ("from..to") already fetched; avoids refetching on every tap. */
    private val loadedRanges = mutableSetOf<String>()
    private var pendingLoads = 0

    init {
        ensureWeekLoaded(today)
        viewModelScope.launch {
            permissions.collect { p ->
                _uiState.update { it.copy(canPlan = p.planShifts, planForm = if (p.planShifts) it.planForm else null) }
            }
        }
    }

    // Planning (managers)
    fun openPlanForm() {
        val s = _uiState.value
        if (!s.canPlan) return
        _uiState.update { it.copy(planForm = PlanShiftForm(date = maxOf(s.selectedDate, today))) }
        viewModelScope.launch {
            if (_uiState.value.staff.isEmpty()) repository.getUsers().onSuccess { list -> _uiState.update { it.copy(staff = list) } }
            if (_uiState.value.areas.isEmpty()) repository.getAreas().onSuccess { list -> _uiState.update { it.copy(areas = list) } }
        }
    }

    fun updatePlanForm(change: (PlanShiftForm) -> PlanShiftForm) =
        _uiState.update { s -> s.planForm?.let { s.copy(planForm = change(it).copy(error = null)) } ?: s }

    fun closePlanForm() = _uiState.update { it.copy(planForm = null) }

    fun savePlan() {
        val form = _uiState.value.planForm ?: return
        if (!_uiState.value.canPlan || !form.canSave) return
        _uiState.update { it.copy(planForm = form.copy(saving = true)) }
        viewModelScope.launch {
            repository.createShift(
                NewShiftRequest(form.date, form.title.trim(), form.employeeId!!, form.type.name, form.startTime, form.endTime,
                    form.areaId, form.notes.trim())
            ).onSuccess { shift ->
                _uiState.update { s ->
                    s.copy(planForm = null, shiftsByDate = s.shiftsByDate + (shift.date to (s.shiftsByDate[shift.date].orEmpty() + shift)))
                }
                messages.show(text(Res.string.shift_planned_for_x, shift.employee))
            }.onFailure { e ->
                _uiState.update { s -> s.copy(planForm = s.planForm?.copy(saving = false, error = e.messageOr(text(Res.string.couldn_t_save_the_shift)))) }
            }
        }
    }

    fun deleteShift(shift: Shift) {
        if (!_uiState.value.canPlan) return
        viewModelScope.launch {
            repository.deleteShift(shift.id)
                .onSuccess {
                    _uiState.update { s ->
                        s.copy(shiftsByDate = s.shiftsByDate + (shift.date to s.shiftsByDate[shift.date].orEmpty().filterNot { it.id == shift.id }))
                    }
                    messages.show(text(Res.string.shift_deleted))
                }
                .onFailure { messages.show(text(Res.string.couldn_t_delete_the_shift_x, reason(it))) }
        }
    }

    // Selection & navigation
    fun selectDate(date: String) {
        _uiState.update { it.copy(selectedDate = date, displayedMonth = date) }
        ensureWeekLoaded(date)
    }

    fun previousWeek() = selectDate(Dates.addDays(_uiState.value.selectedDate, -7))
    fun nextWeek() = selectDate(Dates.addDays(_uiState.value.selectedDate, 7))
    fun goToToday() = selectDate(today)

    /**
     * Called when the screen resumes. If the date changed (app left open past midnight),
     * "today" moves; if the user was looking at the old today, the selection follows.
     */
    fun refreshToday() {
        val newToday = Dates.isoOf(todayEpochDay())
        if (newToday == today) return
        val oldToday = today
        today = newToday
        _uiState.update { it.copy(today = newToday) }
        if (_uiState.value.selectedDate == oldToday) selectDate(newToday)
    }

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
                    messages.show(text(Res.string.couldn_t_load_shifts))
                }
            pendingLoads--
            _uiState.update { it.copy(isLoading = pendingLoads > 0) }
        }
    }
}
