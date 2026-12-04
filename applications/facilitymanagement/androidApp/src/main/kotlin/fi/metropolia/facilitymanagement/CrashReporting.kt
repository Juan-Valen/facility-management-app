package fi.metropolia.facilitymanagement

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Crashlytics (part 13). Only when the app was built with google-services.json (BuildConfig.FIREBASE_CONFIGURED)
 * and only in release builds: debug crashes stay on the developer's machine. Collection is off in the manifest
 * until this turns it on. No user id, tokens or message text are sent; breadcrumbs are fixed strings.
 */
object CrashReporting {
    private const val TAG = "WeCleanCrash"

    fun start(context: Context) {
        if (!BuildConfig.FIREBASE_CONFIGURED || FirebaseApp.getApps(context).isEmpty()) {
            Log.i(TAG, "Firebase not configured: crash reporting off")
            return
        }
        val crashlytics = FirebaseCrashlytics.getInstance()
        val enabled = !BuildConfig.DEBUG
        crashlytics.isCrashlyticsCollectionEnabled = enabled
        if (enabled) {
            Crash.reporter = object : CrashReporter {
                override fun log(message: String) = crashlytics.log(message)
                override fun record(error: Throwable) = crashlytics.recordException(error)
            }
        }
    }
}
