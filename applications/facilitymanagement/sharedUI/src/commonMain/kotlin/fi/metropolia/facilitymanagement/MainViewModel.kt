package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class MainTab(val title: String) {
    Areas("Areas"), Supplies("Supplies"), Keys("Keys"), Shifts("Shifts"), Chats("Chats")
}

@Immutable
data class MainUiState(
    val selectedTab: MainTab = MainTab.Keys,
    /** Cart is a full screen opened from the header (Supplies). */
    val showCart: Boolean = false,
)

/** App-level navigation only; each tab owns its own ViewModel. */
class MainViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    fun selectTab(tab: MainTab) = _uiState.update { it.copy(selectedTab = tab, showCart = false) }
    fun openCart() = _uiState.update { it.copy(selectedTab = MainTab.Supplies, showCart = true) }
    fun closeCart() = _uiState.update { it.copy(showCart = false) }
}
