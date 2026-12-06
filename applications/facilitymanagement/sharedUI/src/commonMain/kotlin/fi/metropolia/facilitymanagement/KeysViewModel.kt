package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.KeyItem
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class KeyFilter(val label: String) { All("All keys"), Available("Available"), CheckedOut("Checked out") }

@Immutable
data class KeysUiState(
    val query: String = "",
    val filter: KeyFilter = KeyFilter.All,
    val keys: List<KeyItem> = emptyList(),
    val isLoading: Boolean = false,
    val busyIds: Set<String> = emptySet(),
    val nfcScanning: Boolean = false,
    val pendingTag: String? = null,
    val scanMessage: String? = null,
    val localRings: List<KeyItem> = emptyList(),
    val assignedTags: Map<String, String> = emptyMap(),
) {
    // Front-end assignments last for this KeysViewModel's lifetime.
    val allKeys: List<KeyItem> get() = (keys + localRings).map { key ->
        assignedTags[key.id]?.let { key.copy(tag = it) } ?: key
    }
    val visibleKeys: List<KeyItem>
        get() {
            val q = query.trim()
            return allKeys.filter { k ->
                (q.isEmpty() || k.name.contains(q, true) || k.tag.contains(q, true) || k.area.contains(q, true)) &&
                    when (filter) {
                        KeyFilter.All -> true
                        KeyFilter.Available -> k.checkedOutBy == null
                        KeyFilter.CheckedOut -> k.checkedOutBy != null
                    }
            }
        }
}

class KeysViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val messages: MessageBus = AppGraph.messages,
) : ViewModel() {

    private val _uiState = MutableStateFlow(KeysUiState())
    val uiState: StateFlow<KeysUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun onQueryChange(query: String) = _uiState.update { it.copy(query = query) }
    fun setFilter(filter: KeyFilter?) = _uiState.update { it.copy(filter = filter ?: KeyFilter.All) }

    fun toggleNfcScan() = _uiState.update {
        it.copy(nfcScanning = !it.nfcScanning, pendingTag = null, scanMessage = null)
    }

    fun finishScan(uid: String?, message: String?) = _uiState.update { state ->
        if (!state.nfcScanning) return@update state
        val match = state.allKeys.firstOrNull { it.tag.equals(uid, ignoreCase = true) }
        when {
            uid.isNullOrBlank() -> state.copy(nfcScanning = false, scanMessage = message)
            match != null -> state.copy(nfcScanning = false, query = match.tag, filter = KeyFilter.All,
                scanMessage = "Found ${match.name}")
            else -> state.copy(nfcScanning = false, pendingTag = uid, query = "", filter = KeyFilter.All)
        }
    }

    fun assignTag(keyId: String) = _uiState.update { state ->
        val tag = state.pendingTag ?: return@update state
        if (state.allKeys.none { it.id == keyId }) return@update state
        state.copy(assignedTags = state.assignedTags + (keyId to tag), pendingTag = null, query = tag)
    }

    fun createRing(name: String) = _uiState.update { state ->
        val tag = state.pendingTag ?: return@update state
        if (name.isBlank()) return@update state
        val id = generateSequence(1) { it + 1 }.map { "local-key-$it" }.first { candidate ->
            state.allKeys.none { it.id == candidate }
        }
        val ring = KeyItem(id, name.trim(), tag, "Local")
        state.copy(localRings = state.localRings + ring, pendingTag = null, query = tag)
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.getKeys()
                .onSuccess { list -> _uiState.update { it.copy(keys = list) } }
                .onFailure { messages.show("Couldn't load keys") }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun checkout(key: KeyItem) = mutate(key, "Checked out ${key.name}") { repository.checkoutKey(key.id) }
    fun returnKey(key: KeyItem) = mutate(key, "Returned ${key.name}") { repository.returnKey(key.id) }

    private fun mutate(key: KeyItem, success: String, call: suspend () -> Result<KeyItem>) {
        if (key.id in _uiState.value.busyIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(busyIds = it.busyIds + key.id) }
            call()
                .onSuccess { updated ->
                    _uiState.update { s -> s.copy(keys = s.keys.map { if (it.id == updated.id) updated else it }) }
                    messages.show(success)
                }
                .onFailure { messages.show(it.message ?: "Action failed") }
            _uiState.update { it.copy(busyIds = it.busyIds - key.id) }
        }
    }
}
