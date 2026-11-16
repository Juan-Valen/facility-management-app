package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class AreasUiState(
    val query: String = "",
    val areas: List<Area> = emptyList(),
    val stats: AreaStats? = null,
    val isLoading: Boolean = false,
    val verifiedKeyRingIds: Set<String> = emptySet(),
    val busyIds: Set<String> = emptySet(),
    val auditedAreaIds: Set<String> = emptySet(),
) {
    val visibleAreas: List<Area>
        get() {
            val q = query.trim()
            if (q.isEmpty()) return areas
            return areas.filter { a ->
                a.name.contains(q, true) || a.zone.contains(q, true) || a.category.contains(q, true) ||
                    a.chemicals.any { it.contains(q, true) } || a.keyRings.any { it.name.contains(q, true) }
            }
        }
}

class AreasViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AreasUiState())
    val uiState: StateFlow<AreasUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun onQueryChange(query: String) = _uiState.update { it.copy(query = query) }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.getAreas()
                .onSuccess { list -> _uiState.update { it.copy(areas = list) } }
                .onFailure { messages.show("Couldn't load areas") }
            repository.getAreaStats()
                .onSuccess { stats -> _uiState.update { it.copy(stats = stats) } }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun verifyKeyRing(keyRingId: String) {
        val s = _uiState.value
        if (keyRingId in s.busyIds) return
        val tag = s.areas.flatMap { it.keyRings }.firstOrNull { it.id == keyRingId }?.nfcTag
        viewModelScope.launch {
            _uiState.update { it.copy(busyIds = it.busyIds + keyRingId) }
            repository.verifyKeyRing(keyRingId, tag)
                .onSuccess { res ->
                    if (res.verified) {
                        _uiState.update { it.copy(verifiedKeyRingIds = it.verifiedKeyRingIds + keyRingId) }
                        messages.show("Key ring verified")
                    } else {
                        messages.show("Key ring could not be verified")
                    }
                }
                .onFailure { messages.show("Verification failed") }
            _uiState.update { it.copy(busyIds = it.busyIds - keyRingId) }
        }
    }

    fun logAudit(areaId: String) {
        val s = _uiState.value
        if (areaId in s.busyIds || areaId in s.auditedAreaIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(busyIds = it.busyIds + areaId) }
            repository.logAudit(areaId)
                .onSuccess {
                    _uiState.update { it.copy(auditedAreaIds = it.auditedAreaIds + areaId) }
                    messages.show("Custodial audit logged")
                }
                .onFailure { messages.show("Audit failed, try again") }
            _uiState.update { it.copy(busyIds = it.busyIds - areaId) }
        }
    }
}
