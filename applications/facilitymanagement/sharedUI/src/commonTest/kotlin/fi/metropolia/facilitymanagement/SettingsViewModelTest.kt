package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.Me
import fi.metropolia.facilitymanagement.data.Permissions
import fi.metropolia.facilitymanagement.data.Role
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.settings.AppSettings
import fi.metropolia.facilitymanagement.data.settings.InMemoryStore
import fi.metropolia.facilitymanagement.data.settings.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.pow
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsViewModelTest {
    private val store = InMemoryStore()

    @BeforeTest
    fun setUp() = TestMain.set()

    @AfterTest
    fun tearDown() {
        TestMain.reset()
        ApiConfig.allowLocalHttp = false
    }

    private fun vm() = SettingsViewModel(MockRepository(), AppSettings(store), version = "1.0 (1)")

    @Test
    fun themeChoiceIsPersistedAcrossRestarts() {
        vm().setThemeMode(ThemeMode.Dark)
        val again = vm()
        assertEquals(ThemeMode.Dark, again.uiState.value.themeMode)
        assertEquals(ThemeMode.Dark, AppSettings(store).themeMode.value)
    }

    @Test
    fun showsServerStatusAndVersion() {
        val s = vm().uiState.value
        assertEquals(ServerStatus.Online, s.serverStatus) // demo data is always reachable
        assertEquals("1.0 (1)", s.appVersion)
    }

    @Test
    fun developerOptionsOnlyInDebug() {
        val release = vm()
        assertFalse(release.uiState.value.developerOptions)
        release.onServerUrlDraftChange("192.168.1.20:8080")
        release.saveServerUrl()
        assertNull(AppSettings(store).serverUrl)

        ApiConfig.allowLocalHttp = true
        val debug = vm()
        debug.onServerUrlDraftChange("192.168.1.20:8080")
        debug.saveServerUrl()
        assertEquals("http://192.168.1.20:8080/api/", AppSettings(store).serverUrl)
        assertTrue(debug.uiState.value.restartNeeded)
        debug.setDemoData(true)
        assertTrue(AppSettings(store).demoData)
    }

    @Test
    fun savingUntouchedDefaultKeepsItAutomatic() {
        ApiConfig.allowLocalHttp = true
        val vm = vm()
        vm.onServerUrlDraftChange(ApiConfig.baseUrl)
        vm.saveServerUrl()
        assertNull(AppSettings(store).serverUrl)
    }

    @Test
    fun badServerAddressShowsError() {
        ApiConfig.allowLocalHttp = true
        val vm = vm()
        vm.onServerUrlDraftChange("not a url")
        vm.saveServerUrl()
        assertNotNull(vm.uiState.value.serverUrlError)
    }

    @Test
    fun paletteFollowsMode() {
        assertEquals(DarkPalette, paletteFor(ThemeMode.Dark, systemDark = false))
        assertEquals(LightPalette, paletteFor(ThemeMode.Light, systemDark = true))
        assertEquals(DarkPalette, paletteFor(ThemeMode.System, systemDark = true))
    }

    @Test
    fun darkPaletteTextContrastIsReadable() {
        // WCAG relative luminance contrast: text colours need at least 4.5:1 on cards and background.
        for (bg in listOf(DarkPalette.surface, DarkPalette.canvas)) {
            for (fg in listOf(DarkPalette.ink, DarkPalette.muted, DarkPalette.navy, DarkPalette.greenFg, DarkPalette.redFg)) {
                assertTrue(contrast(fg, bg) >= 4.5, "contrast ${contrast(fg, bg)} for $fg on $bg")
            }
        }
        for (bg in listOf(LightPalette.surface, LightPalette.canvas)) {
            for (fg in listOf(LightPalette.ink, LightPalette.muted, LightPalette.navy, LightPalette.greenFg, LightPalette.redFg)) {
                assertTrue(contrast(fg, bg) >= 4.5, "contrast ${contrast(fg, bg)} for $fg on $bg")
            }
        }
        assertTrue(contrast(WeColors.OnAccent, DarkPalette.accent) >= 4.5)
        assertTrue(contrast(WeColors.OnAccent, LightPalette.accent) >= 4.5)
    }

    @Test
    fun onlyManagersGetTheTeamLink() {
        val boss = MutableStateFlow<Me?>(Me("u3", "Juho", role = "Supervisor", permissions = Permissions.forRole(Role.Supervisor)))
        assertTrue(SettingsViewModel(MockRepository(), AppSettings(store), version = "1", user = boss).uiState.value.canManageTeam)
        val cleaner = MutableStateFlow<Me?>(Me("u1", "Aino", role = "Worker", permissions = Permissions.forRole(Role.Worker)))
        assertFalse(SettingsViewModel(MockRepository(role = Role.Worker), AppSettings(store), version = "1", user = cleaner).uiState.value.canManageTeam)
        // Same phone, manager signs out and a worker signs in: the link goes away.
        val session = MutableStateFlow<Me?>(Me("u3", "Juho", role = "Manager", permissions = Permissions.forRole(Role.Manager)))
        val vm = SettingsViewModel(MockRepository(), AppSettings(store), version = "1", user = session)
        assertTrue(vm.uiState.value.canManageTeam)
        session.value = null
        assertFalse(vm.uiState.value.canManageTeam)
        session.value = Me("u1", "Aino", role = "Worker", permissions = Permissions.forRole(Role.Worker))
        assertFalse(vm.uiState.value.canManageTeam)
    }
}

private fun channel(c: Float): Double = if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
private fun lum(c: androidx.compose.ui.graphics.Color) = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
private fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Double {
    val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
    return (hi + 0.05) / (lo + 0.05)
}
