package fi.metropolia.facilitymanagement.data.settings

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.LocaleList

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

actual fun appLanguageSupported(): Boolean = Build.VERSION.SDK_INT >= 33

actual fun appLanguage(): String? {
    if (Build.VERSION.SDK_INT < 33) return null
    return AndroidPlatform.context?.getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0)?.language
}

/** The system recreates the activity, so Compose resources load the new language. */
actual fun setAppLanguage(tag: String?) {
    if (Build.VERSION.SDK_INT < 33) return
    AndroidPlatform.context?.getSystemService(LocaleManager::class.java)?.applicationLocales =
        if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
}
