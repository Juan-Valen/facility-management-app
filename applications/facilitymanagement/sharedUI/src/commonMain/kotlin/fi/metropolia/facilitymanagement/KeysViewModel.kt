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
) {
    val visibleKeys: List<KeyItem>
        get() {
            val q = query.trim()
            return keys.filter { k ->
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

    // TODO: wire platform NFC (Android NfcAdapter / iOS CoreNFC) via expect/actual
    fun toggleNfcScan() = _uiState.update { it.copy(nfcScanning = !it.nfcScanning) }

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
