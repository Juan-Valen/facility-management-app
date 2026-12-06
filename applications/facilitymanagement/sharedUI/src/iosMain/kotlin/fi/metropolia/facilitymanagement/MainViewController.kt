package fi.metropolia.facilitymanagement

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.window.ComposeUIViewController
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.UserDto
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.UIKit.UIViewController
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

fun backendScope(): String = ApiConfig.apiScope

interface IosAccountActions {
    fun acquire(scope: String, reply: IosTokenReply)
    fun signOut()
}

class IosTokenReply internal constructor(private val finish: (String?) -> Unit) {
    fun complete(token: String?) = finish(token)
}

/** Swift owns the MSAL account. Ktor asks for a fresh access token whenever it sends a request. */
fun startIosSession(id: String, name: String, actions: IosAccountActions) {
    Session.authenticate(UserDto(id, name, "")) {
        val scope = ApiConfig.apiScope
        check(scope.isNotBlank()) { "Configure the delegated WeClean API scope" }
        suspendCancellableCoroutine { continuation ->
            actions.acquire(scope, IosTokenReply { token ->
                if (continuation.isActive) {
                    if (token.isNullOrBlank()) continuation.resumeWithException(IllegalStateException("Sign in again"))
                    else continuation.resume(token)
                }
            })
        }
    }
}

fun endIosSession() = Session.clear()

@OptIn(ExperimentalNativeApi::class)
fun MainViewController(actions: IosAccountActions, scanner: IosBarcodeScanner, photos: IosPhotoPicker, nfc: IosNfcReader): UIViewController {
    // Debug builds may use the local dev server (http://localhost:8080) from the Simulator.
    ApiConfig.allowLocalHttp = Platform.isDebugBinary
    return ComposeUIViewController {
        CompositionLocalProvider(LocalBarcodeScanner provides scanner, LocalPhotoPicker provides photos, LocalNfcReader provides nfc) {
            App(onSignOut = actions::signOut)
        }
    }
}
