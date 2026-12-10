package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.ChatRole
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.MessageStatus
import fi.metropolia.facilitymanagement.data.repository.CHAT_PAGE_SIZE
import fi.metropolia.facilitymanagement.data.repository.ChatRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * In-memory stand-in for the Go chat server (same rules as server/chat.go): role rules,
 * clientId idempotency, Sent → Delivered on fetch → Read, updatedAt cursor. One shared
 * server, one [ChatRepository] view per signed-in user, so two ViewModels can chat.
 */
private class FakeChatServer(private val clock: () -> Long) {
    val users = listOf(
        ChatUser("1", "John Doe", ChatRole.Manager, "Facility manager"),
        ChatUser("3", "Bob Johnson", ChatRole.Worker, "Cleaner"),
        ChatUser("4", "Alice Williams", ChatRole.Worker, "Cleaner"),
    )
    private val members = mutableMapOf<String, Set<String>>()
    private val messages = mutableListOf<ChatMessage>()
    private var nextId = 1

    private fun fail(code: Int) = Result.failure<Nothing>(IllegalStateException("HTTP $code"))

    fun repoFor(userId: String): ChatRepository = object : ChatRepository {
        val me = users.first { it.id == userId }
        fun member(conv: String) = userId in members[conv].orEmpty()
        fun conversation(id: String): Conversation {
            val other = users.first { it.id in members.getValue(id) && it.id != userId }
            val list = messages.filter { it.conversationId == id }
            return Conversation(id, other, list.lastOrNull(), list.count { it.senderId != userId && it.status != MessageStatus.Read && !it.deleted },
                list.lastOrNull()?.sentAt ?: 0)
        }
        fun deliver(conv: String) {
            messages.update { if (it.conversationId == conv && it.senderId != userId && it.status == MessageStatus.Sent) it.copy(status = MessageStatus.Delivered, updatedAt = clock()) else it }
        }

        override suspend fun getMe() = Result.success(me)
        override suspend fun getContacts() = Result.success(users.filter { it.id != userId && !(me.role == ChatRole.Worker && it.role == ChatRole.Worker) })
        override suspend fun getConversations(): Result<List<Conversation>> {
            members.filterValues { userId in it }.keys.forEach(::deliver)
            return Result.success(members.filterValues { userId in it }.keys.map(::conversation).sortedByDescending { it.updatedAt })
        }
        override suspend fun startConversation(participantId: String): Result<Conversation> {
            val other = users.firstOrNull { it.id == participantId } ?: return fail(404)
            if (me.role == ChatRole.Worker && other.role == ChatRole.Worker) return fail(403)
            val id = members.entries.firstOrNull { it.value == setOf(userId, participantId) }?.key
                ?: "c${members.size + 1}".also { members[it] = setOf(userId, participantId) }
            return Result.success(conversation(id))
        }
        override suspend fun getMessages(conversationId: String, afterMillis: Long?): Result<List<ChatMessage>> {
            if (!member(conversationId)) return fail(403)
            deliver(conversationId)
            val list = messages.filter { it.conversationId == conversationId }
            return Result.success(if (afterMillis == null) list.takeLast(CHAT_PAGE_SIZE) else list.filter { it.updatedAt > afterMillis })
        }
        override suspend fun getOlderMessages(conversationId: String, beforeMillis: Long, limit: Int) =
            Result.success(messages.filter { it.conversationId == conversationId && it.sentAt < beforeMillis }.takeLast(limit))
        override suspend fun sendMessage(conversationId: String, text: String, clientId: String, replyToId: String?, imageId: String?): Result<ChatMessage> {
            if (!member(conversationId)) return fail(403)
            messages.firstOrNull { it.conversationId == conversationId && it.senderId == userId && it.clientId == clientId }?.let { return Result.success(it) }
            val t = text.trim()
            if (t.isEmpty() || t.length > 2000) return fail(400)
            val m = ChatMessage("m${nextId++}", conversationId, userId, t, clock(), MessageStatus.Sent, clientId, clock(), replyToId)
            messages += m
            return Result.success(m)
        }
        override suspend fun uploadImage(conversationId: String, jpeg: ByteArray) = Result.success("img")
        override suspend fun downloadImage(conversationId: String, imageId: String) = Result.success(ByteArray(0))
        override suspend fun deleteMessage(conversationId: String, messageId: String): Result<ChatMessage> {
            val i = messages.indexOfFirst { it.id == messageId }
            if (i < 0) return fail(404)
            if (messages[i].senderId != userId) return fail(403)
            messages[i] = messages[i].copy(text = "", deleted = true, updatedAt = clock())
            return Result.success(messages[i])
        }
        override suspend fun markRead(conversationId: String): Result<Unit> {
            messages.update { if (it.conversationId == conversationId && it.senderId != userId && it.status != MessageStatus.Read) it.copy(status = MessageStatus.Read, updatedAt = clock()) else it }
            return Result.success(Unit)
        }
    }
}

private inline fun <T> MutableList<T>.update(change: (T) -> T) {
    for (i in indices) this[i] = change(this[i])
}

class ChatServerViewModelTest {
    private var now = 1_800_000_000_000L
    private val clock = { now++ }

    @BeforeTest
    fun setUp() = TestMain.set()

    @AfterTest
    fun tearDown() = TestMain.reset()

    @Test
    fun managerAndWorkerChatWithTicks() {
        val server = FakeChatServer(clock)
        val john = ChatViewModel(server.repoFor("1"), MessageBus(), listPollMs = 0, threadPollMs = 0, clock = clock)
        val bob = ChatViewModel(server.repoFor("3"), MessageBus(), listPollMs = 0, threadPollMs = 0, clock = clock)

        john.startChat(server.users.first { it.id == "3" })
        val conv = john.uiState.value.openConversationId!!
        john.onDraftChange("Is the Market Hall done?")
        john.send()
        assertEquals(MessageStatus.Sent, john.uiState.value.openMessages.single().status)

        // Bob sees an unread chat, opens it (Delivered, then Read) and answers.
        bob.refreshConversations()
        assertEquals(1, bob.uiState.value.totalUnread)
        bob.openConversation(conv)
        assertEquals("Is the Market Hall done?", bob.uiState.value.openMessages.single().text)
        bob.onDraftChange("Yes, done at 14:30")
        bob.send()

        // John's next sync shows the reply and his message as Read.
        john.closeConversation()
        john.openConversation(conv)
        val msgs = john.uiState.value.openMessages
        assertEquals(listOf("Is the Market Hall done?", "Yes, done at 14:30"), msgs.map { it.text })
        assertEquals(MessageStatus.Read, msgs.first().status)
    }

    @Test
    fun workersOnlySeeManagersAndSupervisors() {
        val server = FakeChatServer(clock)
        val bob = ChatViewModel(server.repoFor("3"), MessageBus(), listPollMs = 0, threadPollMs = 0, clock = clock)
        bob.showContacts(true)
        assertEquals(listOf("John Doe"), bob.uiState.value.visibleContacts.map { it.name })
    }

    @Test
    fun retryWithSameClientIdDoesNotDuplicate() {
        val server = FakeChatServer(clock)
        val repo = server.repoFor("1")
        val vm = ChatViewModel(repo, MessageBus(), listPollMs = 0, threadPollMs = 0, clock = clock)
        vm.startChat(server.users.first { it.id == "4" })
        val conv = vm.uiState.value.openConversationId!!
        kotlinx.coroutines.test.runTest {
            repo.sendMessage(conv, "hi", "local-1")
            repo.sendMessage(conv, "hi", "local-1")
            assertEquals(1, repo.getMessages(conv).getOrThrow().size)
        }
        assertTrue(true)
    }
}
