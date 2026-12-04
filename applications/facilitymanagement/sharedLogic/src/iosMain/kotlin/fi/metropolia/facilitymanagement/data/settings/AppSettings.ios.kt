package fi.metropolia.facilitymanagement.data.settings

import platform.Foundation.NSBundle
import platform.Foundation.NSUserDefaults

private class UserDefaultsStore : KeyValueStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    override fun getString(key: String): String? = defaults.stringForKey("weclean.$key")
    override fun putString(key: String, value: String?) {
        if (value == null) defaults.removeObjectForKey("weclean.$key") else defaults.setObject(value, "weclean.$key")
    }
}

actual fun platformKeyValueStore(): KeyValueStore = UserDefaultsStore()

actual fun appVersion(): String {
    val info = NSBundle.mainBundle.infoDictionary
    val version = info?.get("CFBundleShortVersionString") as? String ?: "dev"
    val build = info?.get("CFBundleVersion") as? String
    return if (build != null) "$version ($build)" else version
}
