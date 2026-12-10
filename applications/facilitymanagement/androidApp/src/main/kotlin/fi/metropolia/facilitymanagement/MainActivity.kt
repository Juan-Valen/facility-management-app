package fi.metropolia.facilitymanagement

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.settings.AndroidPlatform
import fi.metropolia.facilitymanagement.data.settings.Settings

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Debug builds may use the local dev server: the building Mac's Wi-Fi IP (same Wi-Fi, no USB needed).
        val debug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        ApiConfig.allowLocalHttp = debug
        // Emulator keeps 10.0.2.2: it can't resolve the Mac's .local name.
        val emulator = Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"
        if (debug && !emulator && BuildConfig.DEV_SERVER_HOST.isNotEmpty()) ApiConfig.baseUrl = "http://${BuildConfig.DEV_SERVER_HOST}:8080/api/"
        AndroidPlatform.init(this)
        CrashReporting.start(applicationContext)
        Settings.app.applyToApiConfig() // debug: saved server address / demo data
        // Android 17+ blocks the local network (dev server) without this permission; release builds don't declare it.
        if (debug && Build.VERSION.SDK_INT >= 37 && checkSelfPermission(LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(LOCAL_NETWORK), 1)
        }

        if (savedInstanceState == null) handleLink(intent)

        setContent {
            LoginFlow { signOut ->
                androidx.compose.runtime.LaunchedEffect(Unit) { Push.start(applicationContext) }
                App(onSignOut = signOut)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    /** weclean://nfc?tag=<UID> → NFC screen with that tag. */
    private fun handleLink(intent: Intent?) {
        val url = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        DeepLinks.open(url)
    }
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}

