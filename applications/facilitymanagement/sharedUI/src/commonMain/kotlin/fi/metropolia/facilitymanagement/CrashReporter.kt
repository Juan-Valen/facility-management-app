package fi.metropolia.facilitymanagement

import kotlin.coroutines.cancellation.CancellationException

/**
 * Crash and error reporting (part 13). Fatal crashes are caught by the platform reporter itself (Firebase
 * Crashlytics on Android when the app is built with google-services.json); this hook is for errors the app
 * survives, e.g. one round of a background loop failing. Default: no reporting.
 *
 * Never pass tokens, message text or other personal data: [log] gets short breadcrumbs only.
 */
interface CrashReporter {
    fun log(message: String)
    fun record(error: Throwable)

    object None : CrashReporter {
        override fun log(message: String) = Unit
        override fun record(error: Throwable) = Unit
    }
}

object Crash {
    /** Set once at start-up by the platform app (androidApp: CrashReporting.start). */
    var reporter: CrashReporter = CrashReporter.None

    /**
     * Runs [block]; an unexpected exception is reported and swallowed so a background loop keeps going.
     * Cancellation is passed on (the loop must still stop when its screen goes away).
     */
    suspend fun <T> guard(where: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        reporter.log("background error in $where")
        reporter.record(e)
        null
    }
}
