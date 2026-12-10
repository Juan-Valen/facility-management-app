package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.defaultBaseUrl
import fi.metropolia.facilitymanagement.data.settings.AppSettings
import fi.metropolia.facilitymanagement.data.settings.InMemoryStore
import fi.metropolia.facilitymanagement.data.settings.ThemeMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppSettingsTest {
    @AfterTest
    fun reset() {
        ApiConfig.allowLocalHttp = false
        ApiConfig.baseUrl = defaultBaseUrl()
        ApiConfig.useMockData = false
        ApiConfig.useMockChat = false
    }

    @Test
    fun themeIsPersisted() {
        val store = InMemoryStore()
        assertEquals(ThemeMode.System, AppSettings(store).themeMode.value)
        AppSettings(store).setThemeMode(ThemeMode.Dark)
        assertEquals(ThemeMode.Dark, AppSettings(store).themeMode.value)
    }

    @Test
    fun normalizesServerUrls() {
        assertEquals("http://192.168.1.20:8080/api/", AppSettings.normalizeServerUrl("192.168.1.20:8080"))
        assertEquals("http://mac.local:8080/api/", AppSettings.normalizeServerUrl(" http://mac.local:8080/api "))
        assertEquals("https://weclean.example.com/api/", AppSettings.normalizeServerUrl("https://weclean.example.com/"))
        assertNull(AppSettings.normalizeServerUrl("ftp://x"))
        assertNull(AppSettings.normalizeServerUrl("http://"))
        assertNull(AppSettings.normalizeServerUrl("my server"))
    }

    @Test
    fun savedServerOnlyAppliesInDebugBuilds() {
        val s = AppSettings(InMemoryStore()).apply { serverUrl = "192.168.1.20:8080"; demoData = true }
        s.applyToApiConfig()
        assertEquals(defaultBaseUrl(), ApiConfig.baseUrl)
        assertFalse(ApiConfig.useMockData)
        ApiConfig.allowLocalHttp = true
        s.applyToApiConfig()
        assertEquals("http://192.168.1.20:8080/api/", ApiConfig.baseUrl)
        assertTrue(ApiConfig.useMockData)
    }

    @Test
    fun savedEmulatorOnlyServerIsIgnored() {
        ApiConfig.allowLocalHttp = true
        for (saved in listOf("http://localhost:8080/api/", "127.0.0.1:8080", "http://10.0.2.2:8080/api/", "http://[::1]:8080/api/")) {
            ApiConfig.baseUrl = "http://192.168.0.102:8080/api/"
            AppSettings(InMemoryStore()).apply { serverUrl = saved }.applyToApiConfig()
            assertEquals("http://192.168.0.102:8080/api/", ApiConfig.baseUrl, saved)
        }
    }

    @Test
    fun lanHttpOnlyInDebug() {
        assertFalse(ApiConfig.isLocalDevServer("http", "192.168.1.20"))
        ApiConfig.allowLocalHttp = true
        assertTrue(ApiConfig.isLocalDevServer("http", "192.168.1.20"))
        assertTrue(ApiConfig.isLocalDevServer("http", "10.0.0.5"))
        assertTrue(ApiConfig.isLocalDevServer("http", "172.20.1.1"))
        assertTrue(ApiConfig.isLocalDevServer("http", "tanvirs-mac.local"))
        assertFalse(ApiConfig.isLocalDevServer("http", "8.8.8.8"))
        assertFalse(ApiConfig.isLocalDevServer("http", "172.32.0.1"))
        assertFalse(ApiConfig.isLocalDevServer("http", "example.com"))
        assertFalse(ApiConfig.isLocalDevServer("https", "192.168.1.20"))
    }
}

class RolesTest {
    @Test
    fun parsesRolesAndDefaultsToCleaner() {
        kotlin.test.assertEquals(fi.metropolia.facilitymanagement.data.Role.Manager, fi.metropolia.facilitymanagement.data.Role.parse("manager"))
        kotlin.test.assertEquals(fi.metropolia.facilitymanagement.data.Role.Worker, fi.metropolia.facilitymanagement.data.Role.parse("Guest"))
        kotlin.test.assertEquals(fi.metropolia.facilitymanagement.data.Role.Worker, fi.metropolia.facilitymanagement.data.Role.parse(null))
        val sup = fi.metropolia.facilitymanagement.data.Permissions.forRole(fi.metropolia.facilitymanagement.data.Role.Supervisor)
        assertTrue(sup.approveOrders && !sup.ordersNeedApproval)
    }

    @Test
    fun meJsonFromServerIsRead() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val me = json.decodeFromString<fi.metropolia.facilitymanagement.data.Me>(
            """{"id":"3","name":"Bob","email":"bob@x","role":"Worker","permissions":{"planShifts":false,"approveOrders":false,"seeDashboard":false,"registerTags":false,"addProducts":false,"ordersNeedApproval":true}}""")
        assertFalse(me.permissions.approveOrders)
        kotlin.test.assertEquals(fi.metropolia.facilitymanagement.data.Role.Worker, me.roleValue)
    }
}
