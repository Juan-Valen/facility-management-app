package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Immutable
data class AreasUiState(
    val query: String = "",
    val areas: List<Area> = emptyList(),
    val stats: AreaStats? = null,
    val isLoading: Boolean = false,
    val verifiedKeyRingIds: Set<String> = emptySet(),
    /** Key rings with an NFC check in progress. */
    val verifyingRingIds: Set<String> = emptySet(),
    /** Areas with an audit request in progress (separate set: area and key-ring ids can collide). */
    val auditingAreaIds: Set<String> = emptySet(),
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
            // Both requests in parallel (no waterfall).
            val (areas, stats) = coroutineScope {
                val a = async { repository.getAreas() }
                val s = async { repository.getAreaStats() }
                a.await() to s.await()
            }
            areas.onSuccess { list -> _uiState.update { it.copy(areas = list) } }
                .onFailure { messages.show(text(Res.string.couldn_t_load_areas)) }
            stats.onSuccess { value -> _uiState.update { it.copy(stats = value) } }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun verifyKeyRing(keyRingId: String) {
        val s = _uiState.value
        if (keyRingId in s.verifyingRingIds) return
        val tag = s.areas.flatMap { it.keyRings }.firstOrNull { it.id == keyRingId }?.nfcTag
        viewModelScope.launch {
            _uiState.update { it.copy(verifyingRingIds = it.verifyingRingIds + keyRingId) }
            repository.verifyKeyRing(keyRingId, tag)
                .onSuccess { res ->
                    if (res.verified) {
                        _uiState.update { it.copy(verifiedKeyRingIds = it.verifiedKeyRingIds + keyRingId) }
                        messages.show(text(Res.string.key_ring_verified))
                    } else {
                        messages.show(text(Res.string.key_ring_could_not_be_verified))
                    }
                }
                .onFailure { messages.show(text(Res.string.verification_failed)) }
            _uiState.update { it.copy(verifyingRingIds = it.verifyingRingIds - keyRingId) }
        }
    }

    fun logAudit(areaId: String) {
        val s = _uiState.value
        if (areaId in s.auditingAreaIds || areaId in s.auditedAreaIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(auditingAreaIds = it.auditingAreaIds + areaId) }
            repository.logAudit(areaId)
                .onSuccess {
                    _uiState.update { it.copy(auditedAreaIds = it.auditedAreaIds + areaId) }
                    messages.show(text(Res.string.custodial_audit_logged))
                }
                .onFailure { messages.show(text(Res.string.audit_failed_try_again)) }
            _uiState.update { it.copy(auditingAreaIds = it.auditingAreaIds - areaId) }
        }
    }
}
