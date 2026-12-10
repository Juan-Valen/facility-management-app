package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.StringResource
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class MainTab(val title: StringResource) {
    Areas(Res.string.tab_areas), Supplies(Res.string.tab_supplies), Keys(Res.string.tab_keys), Shifts(Res.string.tab_shifts), Chats(Res.string.tab_chats)
}

@Immutable
data class MainUiState(
    val selectedTab: MainTab = MainTab.Keys,
    /** Cart is a full screen opened from the header (Supplies). */
    val showCart: Boolean = false,
    /** NFC key scan is a full screen opened from Keys (or by a weclean://nfc link). */
    val showNfc: Boolean = false,
    /** Settings: full screen from the header. */
    val showSettings: Boolean = false,
    /** Supplies → "Suggested order" (part 9). */
    val showSuggestedOrder: Boolean = false,
    /** Managers' dashboard (part 11). */
    val showDashboard: Boolean = false,
    /** Team & access (managers): from Settings or the dashboard. */
    val showTeam: Boolean = false,
    /** Checklist of this area: full screen from an area card. */
    val checklistAreaId: String? = null,
)

/** App-level navigation only; each tab owns its own ViewModel. */
class MainViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    fun selectTab(tab: MainTab) = _uiState.update {
        it.copy(selectedTab = tab, showCart = false, showNfc = false, showSettings = false, checklistAreaId = null, showSuggestedOrder = false, showDashboard = false, showTeam = false)
    }
    fun openChecklist(areaId: String) = _uiState.update { it.copy(selectedTab = MainTab.Areas, checklistAreaId = areaId) }
    fun closeChecklist() = _uiState.update { it.copy(checklistAreaId = null) }
    fun openSettings() = _uiState.update { it.copy(showSettings = true) }
    fun closeSettings() = _uiState.update { it.copy(showSettings = false) }
    fun openCart() = _uiState.update { it.copy(selectedTab = MainTab.Supplies, showCart = true, showNfc = false) }
    fun closeCart() = _uiState.update { it.copy(showCart = false) }
    fun openSuggestedOrder() = _uiState.update { it.copy(selectedTab = MainTab.Supplies, showSuggestedOrder = true, showCart = false) }
    fun closeSuggestedOrder() = _uiState.update { it.copy(showSuggestedOrder = false) }
    fun openDashboard() = _uiState.update { it.copy(showDashboard = true, showSettings = false) }
    fun closeDashboard() = _uiState.update { it.copy(showDashboard = false) }
    fun openTeam() = _uiState.update { it.copy(showTeam = true) }
    fun closeTeam() = _uiState.update { it.copy(showTeam = false) }
    fun openNfc() = _uiState.update { it.copy(selectedTab = MainTab.Keys, showNfc = true, showCart = false) }
    fun closeNfc() = _uiState.update { it.copy(showNfc = false) }
}
