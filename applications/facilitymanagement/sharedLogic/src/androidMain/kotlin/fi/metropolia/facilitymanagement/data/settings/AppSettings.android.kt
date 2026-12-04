package fi.metropolia.facilitymanagement.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Build

/** Set by the app at start (MainActivity): Android needs a Context for SharedPreferences. */
object AndroidPlatform {
    internal var context: Context? = null

    fun init(context: Context) {
        this.context = context.applicationContext
    }

    /** The application context once [init] ran (for notifications etc. in other modules). */
    fun appContext(): Context? = context
}

private class PrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

actual fun platformKeyValueStore(): KeyValueStore =
    AndroidPlatform.context?.let { PrefsStore(it.getSharedPreferences("weclean_settings", Context.MODE_PRIVATE)) } ?: InMemoryStore()

actual fun appVersion(): String {
    val ctx = AndroidPlatform.context ?: return "dev"
    return try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        "${info.versionName} ($code)"
    } catch (e: Exception) {
        "dev"
    }
}
