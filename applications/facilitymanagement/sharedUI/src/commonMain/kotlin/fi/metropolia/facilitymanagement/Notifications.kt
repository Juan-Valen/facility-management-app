package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable
import fi.metropolia.facilitymanagement.data.AppNotification
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import fi.metropolia.facilitymanagement.data.settings.KeyValueStore
import fi.metropolia.facilitymanagement.data.settings.platformKeyValueStore

/** Shows a system notification now (Android notification channel / iOS UNUserNotificationCenter). */
internal expect fun showLocalNotification(id: Int, title: String, body: String)

/** Returns a function that asks for permission to show notifications (once; no-op where not needed). */
@Composable
internal expect fun rememberNotificationPermission(): () -> Unit

/**
 * Polls the server inbox while the app is open and shows new notifications as local notifications.
 * This is how iOS gets notifications without APNs (no paid Apple account) and how Android gets them
 * without Firebase. When FCM push is active ([pushActive]) the system shows them, so polling only
 * moves the cursor. The cursor is saved per user, so restarts don't repeat old notifications.
 */
class NotificationCenter(
    private val repository: () -> WeCleanRepository = { AppGraph.repository },
    private val store: KeyValueStore = platformKeyValueStore(),
    private val show: (AppNotification) -> Unit = { showLocalNotification(it.idNumber.toInt(), it.title, it.body) },
) {
    /** Android with Firebase configured: push delivers notifications itself. */
    var pushActive: Boolean = false

    /** e.g. don't notify about a chat that is open on screen. */
    var suppress: (AppNotification) -> Boolean = { false }

    /**
     * Fetches new notifications for [userId]. The first poll for a user only remembers where the inbox is
     * (no flood of old notifications on a new device). Returns what was shown.
     */
    suspend fun poll(userId: String): List<AppNotification> {
        val key = "notifications_seen_$userId"
        val seen = store.getString(key)
        val list = repository().getNotifications(seen).getOrElse { return emptyList() }
        if (list.isEmpty()) {
            if (seen == null) store.putString(key, "0") // empty inbox: everything from now on is new
            return emptyList()
        }
        store.putString(key, list.last().id)
        if (seen == null || pushActive) return emptyList()
        val shown = list.filterNot(suppress)
        shown.forEach(show)
        return shown
    }
}

