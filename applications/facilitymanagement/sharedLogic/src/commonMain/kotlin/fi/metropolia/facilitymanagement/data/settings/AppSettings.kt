package fi.metropolia.facilitymanagement.data.settings

import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small persistent key/value store: Android SharedPreferences, iOS NSUserDefaults. Never put tokens here. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

class InMemoryStore : KeyValueStore {
    private val map = mutableMapOf<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

/** The platform store (falls back to memory if the platform isn't initialised, e.g. in unit tests). */
expect fun platformKeyValueStore(): KeyValueStore

/** App version shown in Settings, e.g. "1.0 (1)". */
expect fun appVersion(): String

/**
 * The app's own language as the OS keeps it ("fi", "en"), or null to follow the system. Same setting as the
 * OS per-app language picker (Android 13+ LocaleManager, iOS AppleLanguages), so nothing is stored twice.
 */
expect fun appLanguage(): String?
expect fun setAppLanguage(tag: String?)

/** False where the OS has no per-app language (Android < 13): Settings hides the option. */
expect fun appLanguageSupported(): Boolean

enum class ThemeMode { System, Light, Dark }

/** User preferences. [themeMode] is observable so the whole app re-themes immediately. */
class AppSettings(private val store: KeyValueStore) {
    private val _themeMode = MutableStateFlow(
        store.getString(KEY_THEME)?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } } ?: ThemeMode.System
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        store.putString(KEY_THEME, mode.name)
        _themeMode.value = mode
    }

    private val _language = MutableStateFlow(appLanguage())
    /** Observable so the UI re-reads its strings at once (iOS); Android recreates the activity. */
    val language: StateFlow<String?> = _language.asStateFlow()

    fun setLanguage(tag: String?) {
        setAppLanguage(tag)
        _language.value = tag
    }

    /** Debug builds only: server base URL for a phone on the same Wi-Fi (e.g. http://192.168.1.20:8080/api/). */
    var serverUrl: String?
        get() = store.getString(KEY_SERVER)
        set(value) = store.putString(KEY_SERVER, value)

    /** Debug builds only: demo data instead of the server (for showing the app without a server). */
    var demoData: Boolean
        get() = store.getString(KEY_DEMO) == "true"
        set(value) = store.putString(KEY_DEMO, value.toString())

    /**
     * Applies the saved server settings to [ApiConfig]. Call once at start, after `ApiConfig.allowLocalHttp`
     * is set and before the first repository is created. Release builds ignore them.
     */
    fun applyToApiConfig() {
        if (!ApiConfig.allowLocalHttp) return
        serverUrl?.let { normalizeServerUrl(it) }?.takeUnless { isEmulatorOnly(it) }?.let { ApiConfig.baseUrl = it }
        if (demoData) {
            ApiConfig.useMockData = true
            ApiConfig.useMockChat = true
        }
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_SERVER = "dev_server_url"
        private const val KEY_DEMO = "dev_demo_data"

        /**
         * "192.168.1.20:8080" → "http://192.168.1.20:8080/api/". Returns null if it isn't an http(s) URL
         * with a host. The path defaults to /api/ and always ends with "/".
         */
        /** localhost / 10.0.2.2 reach this computer only from a simulator or emulator, where they are already the default; on a real phone a saved one would just break the built-in address. */
        internal fun isEmulatorOnly(url: String): Boolean =
            url.substringAfter("://").substringBefore('/').substringBeforeLast(':').removeSurrounding("[", "]").lowercase() in
                setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")

        fun normalizeServerUrl(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty() || s.any { it.isWhitespace() }) return null
            if (!s.contains("://")) s = "http://$s"
            val scheme = s.substringBefore("://").lowercase()
            if (scheme != "http" && scheme != "https") return null
            val rest = s.substringAfter("://")
            val host = rest.substringBefore('/').substringBefore('?')
            if (host.isEmpty() || host.startsWith(":")) return null
            var path = rest.substring(host.length).substringBefore('?')
            if (path.isEmpty() || path == "/") path = "/api/"
            if (!path.endsWith("/")) path += "/"
            return "$scheme://$host$path"
        }
    }
}

/** App-wide settings instance. */
object Settings {
    val app: AppSettings by lazy { AppSettings(platformKeyValueStore()) }
}
