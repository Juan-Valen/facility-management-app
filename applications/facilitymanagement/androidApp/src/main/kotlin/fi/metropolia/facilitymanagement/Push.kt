package fi.metropolia.facilitymanagement

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * FCM push. Off unless the app was built with google-services.json (BuildConfig.FIREBASE_CONFIGURED);
 * then the device token is sent to the server (POST /api/devices) after sign-in. Without Firebase the app
 * still gets notifications by polling the server inbox while it is open (NotificationCenter).
 */
object Push {
    private const val TAG = "WeCleanPush"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start(context: Context) {
        if (!BuildConfig.FIREBASE_CONFIGURED || FirebaseApp.getApps(context).isEmpty()) {
            Log.i(TAG, "Firebase not configured: in-app notifications only")
            return
        }
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { register(it) }
            .addOnFailureListener { Log.w(TAG, "No FCM token: ${it.javaClass.simpleName}") }
    }

    internal fun register(token: String) {
        scope.launch {
            AppGraph.repository.registerDevice(token, "android")
                .onSuccess { AppGraph.notifications.pushActive = true }
                .onFailure { Log.w(TAG, "Couldn't register for push: ${it.message}") } // never log the token
        }
    }
}

class WeCleanMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = Push.register(token)

    /** Messages while the app is open (in the background the system shows them itself). */
    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: return
        val body = message.notification?.body ?: message.data["body"].orEmpty()
        showWeCleanNotification(applicationContext, (message.messageId ?: title).hashCode(), title, body)
    }
}
