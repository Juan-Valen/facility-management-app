package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import fi.metropolia.facilitymanagement.data.settings.AppSettings
import fi.metropolia.facilitymanagement.data.settings.Settings
import fi.metropolia.facilitymanagement.data.settings.ThemeMode
import fi.metropolia.facilitymanagement.data.settings.appVersion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ServerStatus { Checking, Online, Offline }

@Immutable
data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.System,
    /** "en" / "fi", or null = follow the system. */
    val language: String? = null,
    val userName: String = "",
    val userRole: String = "",
    val serverStatus: ServerStatus = ServerStatus.Checking,
    val serverUrl: String = "",
    val appVersion: String = "",
    /** Debug builds show the developer options (server address, demo data). */
    val developerOptions: Boolean = false,
    val serverUrlDraft: String = "",
    val demoData: Boolean = false,
    /** A developer option changed: it applies after the app restarts. */
    val restartNeeded: Boolean = false,
    val serverUrlError: UiText? = null,
    /** Managers and supervisors get the "Team & access" link. */
    val canManageTeam: Boolean = false,
)

class SettingsViewModel(
    private val repository: WeCleanRepository = AppGraph.repository,
    private val settings: AppSettings = Settings.app,
    private val version: String = appVersion(),
    user: StateFlow<Me?> = AppGraph.user.me,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            themeMode = settings.themeMode.value,
            language = settings.language.value,
            userName = Session.user?.name.orEmpty(),
            userRole = Session.user?.role.orEmpty(),
            serverUrl = ApiConfig.baseUrl,
            appVersion = version,
            developerOptions = ApiConfig.allowLocalHttp,
            serverUrlDraft = settings.serverUrl ?: ApiConfig.baseUrl,
            demoData = settings.demoData,
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        checkServer()
        viewModelScope.launch {
            user.collect { me ->
                // Signed out or not loaded yet: no team link (never keep the previous person's rights).
                _uiState.update { it.copy(canManageTeam = me?.permissions?.approveOrders == true) }
                if (me != null) setUser(me.name.ifBlank { me.email }, me.role)
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        settings.setThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setLanguage(tag: String?) {
        settings.setLanguage(tag)
        _uiState.update { it.copy(language = tag) }
    }

    /** Signed-in user and role, e.g. from GET me (part 5). */
    fun setUser(name: String, role: String) = _uiState.update { it.copy(userName = name, userRole = role) }

    fun checkServer() {
        _uiState.update { it.copy(serverStatus = ServerStatus.Checking) }
        viewModelScope.launch {
            val up = repository.isReachable()
            _uiState.update { it.copy(serverStatus = if (up) ServerStatus.Online else ServerStatus.Offline) }
        }
    }

    fun onServerUrlDraftChange(value: String) = _uiState.update { it.copy(serverUrlDraft = value.take(200), serverUrlError = null) }

    fun saveServerUrl() {
        if (!_uiState.value.developerOptions) return
        val url = AppSettings.normalizeServerUrl(_uiState.value.serverUrlDraft)
        if (url == null) {
            _uiState.update { it.copy(serverUrlError = text(Res.string.enter_an_address_like_192_168)) }
            return
        }
        // Saving the untouched default would pin it (and break when the Mac's IP changes): keep it automatic.
        if (url != ApiConfig.baseUrl || settings.serverUrl != null) settings.serverUrl = url
        _uiState.update { it.copy(serverUrlDraft = url, restartNeeded = true, serverUrlError = null) }
    }

    fun resetServerUrl() {
        if (!_uiState.value.developerOptions) return
        settings.serverUrl = null
        _uiState.update { it.copy(serverUrlDraft = "", restartNeeded = true, serverUrlError = null) }
    }

    fun setDemoData(on: Boolean) {
        if (!_uiState.value.developerOptions) return
        settings.demoData = on
        _uiState.update { it.copy(demoData = on, restartNeeded = true) }
    }
}
