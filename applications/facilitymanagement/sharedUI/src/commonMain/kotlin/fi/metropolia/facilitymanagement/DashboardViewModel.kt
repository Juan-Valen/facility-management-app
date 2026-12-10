package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Dashboard
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val dashboard: Dashboard? = null,
    val isLoading: Boolean = false,
    val error: UiText? = null,
    val permissions: Permissions = Permissions.Cleaner,
    /** Charts shown as tables (accessibility / exact numbers). */
    val showTables: Boolean = false,
) {
    val canSee: Boolean get() = permissions.seeDashboard
    /** 0–100, for the "tasks today" tile. */
    val tasksPercent: Int
        get() = dashboard?.tasks?.let { if (it.totalToday == 0) 0 else (it.doneToday * 100 / it.totalToday).coerceAtMost(100) } ?: 0
}

/** Manager dashboard (part 11): tasks, supply usage, keys and stock in one call. */
class DashboardViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    permissions: StateFlow<Permissions> = AppGraph.user.permissions,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DashboardUiState(permissions = permissions.value))
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { permissions.collect { p -> _uiState.update { it.copy(permissions = p) } } }
    }

    fun load() {
        if (!_uiState.value.canSee || _uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            repository.getDashboard()
                .onSuccess { d -> _uiState.update { it.copy(dashboard = d, isLoading = false) } }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.messageOr(text(Res.string.couldn_t_load_the_dashboard))) } }
        }
    }

    fun toggleTables() = _uiState.update { it.copy(showTables = !it.showTables) }
}
