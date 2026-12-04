package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.AppNotification
import fi.metropolia.facilitymanagement.data.repository.MockRepository
import fi.metropolia.facilitymanagement.data.repository.WeCleanRepository
import fi.metropolia.facilitymanagement.data.settings.InMemoryStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotificationCenterTest {
    private class Inbox : WeCleanRepository by MockRepository() {
        val items = mutableListOf<AppNotification>()
        var failing = false
        fun add(kind: String, title: String, data: Map<String, String> = emptyMap()) {
            items += AppNotification("${items.size + 1}", kind, title, data = data)
        }
        override suspend fun getNotifications(after: String?): Result<List<AppNotification>> {
            if (failing) return Result.failure(Exception("offline"))
            val from = after?.toLongOrNull() ?: 0
            return Result.success(items.filter { it.idNumber > from })
        }
    }

    private val inbox = Inbox()
    private val store = InMemoryStore()
    private val shown = mutableListOf<String>()
    private fun center() = NotificationCenter({ inbox }, store) { shown += it.title }

    @Test
    fun firstPollOnADeviceDoesNotFloodOldNotifications() = runTest {
        inbox.add("chat", "Old 1"); inbox.add("chat", "Old 2")
        val c = center()
        assertTrue(c.poll("3").isEmpty())
        assertTrue(shown.isEmpty())
        inbox.add("order_decided", "Order approved")
        c.poll("3")
        assertEquals(listOf("Order approved"), shown)
        c.poll("3")
        assertEquals(1, shown.size) // not shown twice
    }

    @Test
    fun cursorSurvivesRestartAndIsPerUser() = runTest {
        center().poll("3")
        inbox.add("chat", "New")
        center().poll("3") // "restart": a new center with the same store
        assertEquals(listOf("New"), shown)
        center().poll("7") // another user signs in on this phone: just sets their cursor
        assertEquals(1, shown.size)
    }

    @Test
    fun pushActiveOnlyMovesTheCursor() = runTest {
        val c = center()
        c.poll("3")
        c.pushActive = true
        inbox.add("chat", "Pushed by FCM")
        c.poll("3")
        assertTrue(shown.isEmpty())
        c.pushActive = false
        c.poll("3")
        assertTrue(shown.isEmpty())
    }

    @Test
    fun openChatIsNotNotifiedAndErrorsAreQuiet() = runTest {
        val c = center()
        c.poll("3")
        c.suppress = { it.kind == "chat" && it.data["conversationId"] == "1" }
        inbox.add("chat", "In the open chat", mapOf("conversationId" to "1"))
        inbox.add("chat", "Other chat", mapOf("conversationId" to "2"))
        c.poll("3")
        assertEquals(listOf("Other chat"), shown)
        inbox.failing = true
        assertTrue(c.poll("3").isEmpty())
    }
}
