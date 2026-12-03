package fi.metropolia.facilitymanagement.data.repository

import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.ChatRole
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.MessageStatus
import fi.metropolia.facilitymanagement.data.currentTimeMillis
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.SendMessageRequest
import fi.metropolia.facilitymanagement.data.remote.StartChatRequest
import fi.metropolia.facilitymanagement.data.remote.WeCleanApi
import kotlin.coroutines.cancellation.CancellationException

/** Messages per page: the newest page when a chat opens, then one page per "load older". */
const val CHAT_PAGE_SIZE = 30

/**
 * In-app chat between roles (manager ↔ workers). One-to-one conversations.
 * Real-time is done by polling [getMessages] with `after`; a WebSocket can replace it later
 * without changing this interface.
 */
interface ChatRepository {
    suspend fun getMe(): Result<ChatUser>
    /** People the signed-in user is allowed to chat with (the server applies role rules). */
    suspend fun getContacts(): Result<List<ChatUser>>
    /** Newest activity first. */
    suspend fun getConversations(): Result<List<Conversation>>
    /** Returns the existing conversation with [participantId] or creates it. */
    suspend fun startConversation(participantId: String): Result<Conversation>
    /**
     * Messages oldest first. Without [afterMillis]: the newest page ([CHAT_PAGE_SIZE] on the server).
     * With [afterMillis]: only messages created or changed (updatedAt) after it.
     */
    suspend fun getMessages(conversationId: String, afterMillis: Long? = null): Result<List<ChatMessage>>
    /** Up to [limit] messages sent before [beforeMillis], oldest first. Fewer than [limit] = start of the chat. */
    suspend fun getOlderMessages(conversationId: String, beforeMillis: Long, limit: Int = CHAT_PAGE_SIZE): Result<List<ChatMessage>>
    /** [imageId] from [uploadImage]; with a photo, [text] is an optional caption. */
    suspend fun sendMessage(
        conversationId: String,
        text: String,
        clientId: String,
        replyToId: String? = null,
        imageId: String? = null,
    ): Result<ChatMessage>
    /** Uploads a JPEG (max [MAX_IMAGE_BYTES]) to the conversation and returns its imageId. */
    suspend fun uploadImage(conversationId: String, jpeg: ByteArray): Result<String>
    /** JPEG bytes of a photo in the conversation. */
    suspend fun downloadImage(conversationId: String, imageId: String): Result<ByteArray>
    /** Deletes one of your own messages for everyone; returns it with `deleted = true` and empty text. */
    suspend fun deleteMessage(conversationId: String, messageId: String): Result<ChatMessage>
    /** Marks every message from the other participant as read. */
    suspend fun markRead(conversationId: String): Result<Unit>
}

/** Ktor implementation (iOS). Android uses RetrofitChatRepository. */
class RemoteChatRepository(private val api: WeCleanApi = WeCleanApi()) : ChatRepository {
    override suspend fun getMe() = call { api.getChatMe() }
    override suspend fun getContacts() = call { api.getChatContacts() }
    override suspend fun getConversations() = call { api.getConversations() }
    override suspend fun startConversation(participantId: String) = call { api.startConversation(StartChatRequest(participantId)) }
    override suspend fun getMessages(conversationId: String, afterMillis: Long?) = call { api.getMessages(conversationId, afterMillis) }
    override suspend fun getOlderMessages(conversationId: String, beforeMillis: Long, limit: Int) =
        call { api.getOlderMessages(conversationId, beforeMillis, limit) }
    override suspend fun sendMessage(conversationId: String, text: String, clientId: String, replyToId: String?, imageId: String?) =
        call { api.sendMessage(conversationId, SendMessageRequest(text, clientId, replyToId, imageId)) }
    override suspend fun uploadImage(conversationId: String, jpeg: ByteArray) =
        call { api.uploadImage(conversationId, jpeg).imageId }
    override suspend fun downloadImage(conversationId: String, imageId: String) =
        call { api.downloadImage(conversationId, imageId) }
    override suspend fun deleteMessage(conversationId: String, messageId: String) =
        call { api.deleteMessage(conversationId, messageId) }
    override suspend fun markRead(conversationId: String) = call { api.markRead(conversationId) }

    private inline fun <T> call(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * DEMO ONLY — stands in for the backend while `ApiConfig.useMockChat = true`.
 *
 * Nobody real is on the other side: when [autoReply] is on, the "other person" answers
 * [replyDelayMs] after you send, with a canned line from [replies], and your ticks move
 * Sent → Delivered → Read. This lets the chat UI, polling and read receipts be tested
 * without a server. With the real backend (`useMockChat = false`) only real people reply.
 * [clock] is injectable for tests.
 */
class DemoChatRepository(
    private val clock: () -> Long = ::currentTimeMillis,
    private val replyDelayMs: Long = 2_000,
    private val autoReply: Boolean = true,
    private val pageSize: Int = CHAT_PAGE_SIZE,
) : ChatRepository {

    val me = ChatUser("me", "Tanvir Nibir", ChatRole.Manager, "Facility manager")

    private val people = listOf(
        ChatUser("u-marcus", "Marcus Vance", ChatRole.Worker, "Surgery Wing 3B"),
        ChatUser("u-sarah", "Sarah T.", ChatRole.Worker, "Patient Ward 2A · Trainee"),
        ChatUser("u-david", "David Kim", ChatRole.Worker, "Isolation Unit 1C"),
        ChatUser("u-aino", "Aino Virtanen", ChatRole.Supervisor, "Night shift supervisor"),
        ChatUser("u-juho", "Juho Lehtonen", ChatRole.Worker, "Main Corridor"),
    )

    private val replies = listOf(
        "Okay, on it 👍", "Got it, thanks!", "I'll check and get back to you.",
        "Done ✅", "Can you send me the details?", "Sure, no problem.",
    )

    private data class Pending(val conversationId: String, val dueAt: Long, val text: String)

    private val conversations = linkedMapOf<String, String>()          // conversationId -> participantId
    private val images = mutableMapOf<String, Pair<String, ByteArray>>() // imageId -> (conversationId, jpeg)
    private val messages = mutableMapOf<String, MutableList<ChatMessage>>()
    private val pending = mutableListOf<Pending>()
    private var seq = 0
    private var replyIndex = 0

    init {
        val now = clock()
        val min = 60_000L
        val hour = 60 * min
        val day = 24 * hour
        // Older history so "load older messages" has something to page through.
        val history = listOf(
            "u-marcus" to "Morning! Starting in Surgery Wing 3B.",
            "me" to "Great, remember the deep clean in OR 2.",
            "u-marcus" to "Will do.",
            "u-marcus" to "OR 2 done. Floor is drying.",
            "me" to "Thanks Marcus 👍",
        )
        val older = (1..9).flatMap { d ->
            history.mapIndexed { i, (who, text) -> Triple(who, text, now - (d + 1) * day + i * 20 * min) }
        }.sortedBy { it.third }
        seed("c-marcus", "u-marcus", older + listOf(
            Triple("me", "Hi Marcus, is Surgery Wing 3B done?", now - 26 * hour),
            Triple("u-marcus", "Yes, finished at 14:30. All bins emptied.", now - 25 * hour),
            Triple("u-marcus", "We are almost out of ViroGuard spray.", now - 20 * min),
        ), unreadFromThem = 1)
        seed("c-sarah", "u-sarah", listOf(
            Triple("u-sarah", "Good morning! Where do I pick up the keys for Ward 2A?", now - 3 * hour),
            Triple("me", "Key Ring #11, slot B1. Use NFC check when you take it.", now - 3 * hour + 4 * min),
            Triple("u-sarah", "Thank you!", now - 3 * hour + 6 * min),
        ), unreadFromThem = 0)
        seed("c-david", "u-david", listOf(
            Triple("u-david", "Isolation Unit 1C needs extra PPE today.", now - 50 * min),
            Triple("u-david", "Can you approve the order?", now - 45 * min),
        ), unreadFromThem = 2)
    }

    private fun seed(id: String, participantId: String, items: List<Triple<String, String, Long>>, unreadFromThem: Int) {
        conversations[id] = participantId
        val list = items.map { (sender, text, at) ->
            ChatMessage("m${++seq}", id, sender, text, at, MessageStatus.Read, updatedAt = at)
        }.toMutableList()
        // the last N messages from the participant are unread
        var left = unreadFromThem
        for (i in list.indices.reversed()) {
            if (left == 0) break
            if (list[i].senderId != me.id) { list[i] = list[i].copy(status = MessageStatus.Delivered); left-- }
        }
        messages[id] = list
    }

    /** Applies everything that "happened" up to now: due replies and status changes. */
    private fun advance() {
        val now = clock()
        val due = pending.filter { it.dueAt <= now }
        pending.removeAll(due)
        due.forEach { p ->
            val list = messages.getValue(p.conversationId)
            // the other person read everything before replying
            for (index in list.indices) {
                val message = list[index]
                if (message.senderId == me.id && message.status != MessageStatus.Read) {
                    list[index] = message.copy(status = MessageStatus.Read, updatedAt = now)
                }
            }
            list += ChatMessage(
                "m${++seq}", p.conversationId, conversations.getValue(p.conversationId), p.text, p.dueAt,
                MessageStatus.Delivered, updatedAt = now,
            )
        }
        messages.values.forEach { list ->
            for (index in list.indices) {
                val message = list[index]
                if (message.senderId == me.id && message.status == MessageStatus.Sent && now - message.sentAt >= 500) {
                    list[index] = message.copy(status = MessageStatus.Delivered, updatedAt = now)
                }
            }
        }
    }

    private fun conversation(id: String): Conversation {
        val list = messages[id].orEmpty()
        val participant = people.first { it.id == conversations.getValue(id) }
        val last = list.lastOrNull()
        return Conversation(
            id = id,
            participant = participant,
            lastMessage = last,
            unreadCount = list.count { it.senderId != me.id && it.status != MessageStatus.Read },
            updatedAt = last?.sentAt ?: 0,
        )
    }

    private fun <T> ok(value: T) = Result.success(value)
    private fun <T> fail(message: String) = Result.failure<T>(IllegalStateException(message))

    override suspend fun getMe() = ok(me)

    override suspend fun getContacts() = ok(people.sortedWith(compareBy({ it.role.ordinal }, { it.name })))

    override suspend fun getConversations(): Result<List<Conversation>> {
        advance()
        return ok(conversations.keys.map(::conversation).filter { it.lastMessage != null }.sortedByDescending { it.updatedAt })
    }

    override suspend fun startConversation(participantId: String): Result<Conversation> {
        if (people.none { it.id == participantId }) return fail("404 Unknown user")
        val id = conversations.entries.firstOrNull { it.value == participantId }?.key
            ?: "c-$participantId".also { conversations[it] = participantId; messages[it] = mutableListOf() }
        return ok(conversation(id))
    }

    override suspend fun getMessages(conversationId: String, afterMillis: Long?): Result<List<ChatMessage>> {
        if (conversationId !in conversations) return fail("404 Unknown conversation")
        advance()
        val list = messages.getValue(conversationId)
        return ok(if (afterMillis == null) list.takeLast(pageSize) else list.filter { it.cursor > afterMillis })
    }

    override suspend fun getOlderMessages(conversationId: String, beforeMillis: Long, limit: Int): Result<List<ChatMessage>> {
        val list = messages[conversationId] ?: return fail("404 Unknown conversation")
        return ok(list.filter { it.sentAt < beforeMillis }.takeLast(limit.coerceIn(1, 100)))
    }

    override suspend fun uploadImage(conversationId: String, jpeg: ByteArray): Result<String> {
        if (conversationId !in conversations) return fail("404 Unknown conversation")
        if (jpeg.isEmpty() || jpeg.size > MAX_IMAGE_BYTES) return fail("413 Image too large")
        val id = "img${++seq}"
        images[id] = conversationId to jpeg
        return ok(id)
    }

    override suspend fun downloadImage(conversationId: String, imageId: String): Result<ByteArray> {
        val (owner, jpeg) = images[imageId] ?: return fail("404 Unknown image")
        if (owner != conversationId) return fail("403 Image belongs to another conversation")
        return ok(jpeg)
    }

    override suspend fun sendMessage(
        conversationId: String,
        text: String,
        clientId: String,
        replyToId: String?,
        imageId: String?,
    ): Result<ChatMessage> {
        if (conversationId !in conversations) return fail("404 Unknown conversation")
        val trimmed = text.trim()
        if (imageId != null && images[imageId]?.first != conversationId) return fail("400 Unknown imageId")
        if (trimmed.isEmpty() && imageId == null) return fail("400 Empty message")
        if (trimmed.length > MAX_MESSAGE_LENGTH) return fail("400 Message too long")
        val list = messages.getValue(conversationId)
        if (replyToId != null && list.none { it.id == replyToId }) return fail("400 Unknown replyToId")
        // Idempotent: a retry with the same clientId returns the stored message.
        list.firstOrNull { it.clientId == clientId }?.let { return ok(it) }
        val now = clock()
        val msg = ChatMessage(
            "m${++seq}", conversationId, me.id, trimmed, now, MessageStatus.Sent, clientId,
            updatedAt = now, replyToId = replyToId, imageId = imageId,
        )
        list += msg
        if (autoReply) pending += Pending(conversationId, msg.sentAt + replyDelayMs, replies[replyIndex++ % replies.size])
        return ok(msg)
    }

    override suspend fun deleteMessage(conversationId: String, messageId: String): Result<ChatMessage> {
        val list = messages[conversationId] ?: return fail("404 Unknown conversation")
        val index = list.indexOfFirst { it.id == messageId }
        if (index < 0) return fail("404 Unknown message")
        val message = list[index]
        if (message.senderId != me.id) return fail("403 You can only delete your own messages")
        if (message.deleted) return ok(message)
        message.imageId?.let(images::remove)
        val tombstone = message.copy(text = "", deleted = true, imageId = null, updatedAt = clock())
        list[index] = tombstone
        return ok(tombstone)
    }

    override suspend fun markRead(conversationId: String): Result<Unit> {
        val list = messages[conversationId] ?: return fail("404 Unknown conversation")
        val now = clock()
        for (index in list.indices) {
            val message = list[index]
            if (message.senderId != me.id && message.status != MessageStatus.Read) {
                list[index] = message.copy(status = MessageStatus.Read, updatedAt = now)
            }
        }
        return ok(Unit)
    }
}

/** Longest message the app sends; the server must enforce the same limit. */
const val MAX_MESSAGE_LENGTH = 2_000

/** Largest photo upload. The app sends JPEGs of at most 1600 px (usually 200–500 KB). */
const val MAX_IMAGE_BYTES = 5 * 1024 * 1024

object ChatServiceLocator {
    val repository: ChatRepository by lazy {
        if (ApiConfig.useMockChat) DemoChatRepository() else createRemoteChatRepository()
    }
}
