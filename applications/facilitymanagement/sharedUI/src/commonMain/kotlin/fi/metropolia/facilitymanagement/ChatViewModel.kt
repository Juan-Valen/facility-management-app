package fi.metropolia.facilitymanagement

import org.jetbrains.compose.resources.StringResource
import fi.metropolia.facilitymanagement.resources.*
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.ChatRole
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.MessageStatus
import fi.metropolia.facilitymanagement.data.currentTimeMillis
import fi.metropolia.facilitymanagement.data.repository.CHAT_PAGE_SIZE
import fi.metropolia.facilitymanagement.data.repository.ChatRepository
import fi.metropolia.facilitymanagement.data.repository.MAX_IMAGE_BYTES
import fi.metropolia.facilitymanagement.data.repository.MAX_MESSAGE_LENGTH
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Quick filters above the chat list (WhatsApp-style chips). */
enum class ChatFilter(val label: StringResource) {
    All(Res.string.chat_filter_all), Unread(Res.string.chat_filter_unread), Managers(Res.string.chat_filter_managers),
    Supervisors(Res.string.chat_filter_supervisors), Workers(Res.string.chat_filter_workers);

    fun accepts(c: Conversation): Boolean = when (this) {
        All -> true
        Unread -> c.unreadCount > 0
        Managers -> c.participant.role == ChatRole.Manager
        Supervisors -> c.participant.role == ChatRole.Supervisor
        Workers -> c.participant.role == ChatRole.Worker
    }
}

/** One-tap answers above the input. Managers/supervisors and workers need different ones. */
fun quickRepliesFor(role: ChatRole?): List<StringResource> = when (role) {
    ChatRole.Worker -> listOf(Res.string.qr_on_my_way, Res.string.qr_area_done, Res.string.qr_need_supplies, Res.string.qr_running_late, Res.string.qr_thanks)
    else -> listOf(Res.string.qr_approved, Res.string.qr_on_it, Res.string.qr_send_photo, Res.string.qr_call_me, Res.string.qr_thanks)
}

/** Download state of a chat photo. */
sealed interface ImageLoad {
    data object Loading : ImageLoad
    data object Failed : ImageLoad
    /** Not a data class: ByteArray equality is by reference anyway. */
    class Ready(val jpeg: ByteArray) : ImageLoad
}

/** imageId of a photo that is still only on this device (not uploaded yet). */
internal const val LOCAL_IMAGE_PREFIX = "local-img-"
private const val IMAGE_CACHE_SIZE = 40

/** "N unread messages" divider shown above [messageId] when a chat is opened. */
@Immutable
data class UnreadMarker(val conversationId: String, val messageId: String, val count: Int)

private fun ChatUser.matches(q: String) =
    name.contains(q, true) || role.name.contains(q, true) || subtitle.contains(q, true)

@Immutable
data class ChatUiState(
    val me: ChatUser? = null,
    /** Epoch millis used for "Today"/"14:05" labels; ticks while chat is on screen. */
    val now: Long = 0,
    val conversations: List<Conversation> = emptyList(),
    val contacts: List<ChatUser> = emptyList(),
    val isLoading: Boolean = false,
    // Chat list
    val chatQuery: String = "",
    val filter: ChatFilter = ChatFilter.All,
    // Contact picker ("New chat")
    val showContacts: Boolean = false,
    val contactQuery: String = "",
    // Thread
    val openConversationId: String? = null,
    /** Loaded messages per conversation, oldest first. */
    val messages: Map<String, List<ChatMessage>> = emptyMap(),
    /** Unsent text per conversation (kept when you leave the thread). */
    val drafts: Map<String, String> = emptyMap(),
    /** Message being replied to, per conversation (shown above the input). */
    val replyingTo: Map<String, ChatMessage> = emptyMap(),
    val unreadMarker: UnreadMarker? = null,
    /** Conversations whose first message is already loaded (nothing older to fetch). */
    val historyComplete: Set<String> = emptySet(),
    val loadingOlder: Set<String> = emptySet(),
    /** Photo picked for the next message, per conversation (shown above the input until sent). */
    val pendingPhotos: Map<String, ByteArray> = emptyMap(),
) {
    val totalUnread: Int get() = conversations.sumOf { it.unreadCount }

    /** Chats after the filter chip and the search text. */
    val visibleConversations: List<Conversation>
        get() {
            val q = chatQuery.trim()
            return conversations.filter { c ->
                filter.accepts(c) &&
                    (q.isEmpty() || c.participant.matches(q) || c.lastMessage?.text?.contains(q, true) == true)
            }
        }

    /** While searching chats: people you have no chat with yet (WhatsApp "Contacts" section). */
    val searchContacts: List<ChatUser>
        get() {
            val q = chatQuery.trim()
            if (q.isEmpty()) return emptyList()
            val withChat = conversations.mapTo(HashSet()) { it.participant.id }
            return contacts.filter { it.id !in withChat && it.matches(q) }
        }

    val visibleContacts: List<ChatUser>
        get() {
            val q = contactQuery.trim()
            return if (q.isEmpty()) contacts else contacts.filter { it.matches(q) }
        }

    val openConversation: Conversation? get() = conversations.firstOrNull { it.id == openConversationId }
    val openMessages: List<ChatMessage> get() = openConversationId?.let { messages[it] }.orEmpty()
    val draft: String get() = openConversationId?.let { drafts[it] }.orEmpty()
    val replyTo: ChatMessage? get() = openConversationId?.let { replyingTo[it] }
    val pendingPhoto: ByteArray? get() = openConversationId?.let { pendingPhotos[it] }
    val openUnreadMarker: UnreadMarker? get() = unreadMarker?.takeIf { it.conversationId == openConversationId }
    val canLoadOlder: Boolean
        get() = openConversationId.let { it != null && it !in historyComplete && it !in loadingOlder && openMessages.isNotEmpty() }
    val isLoadingOlder: Boolean get() = openConversationId in loadingOlder
    val quickReplies: List<StringResource> get() = quickRepliesFor(me?.role)
}

/**
 * WhatsApp-style 1:1 chat between roles.
 * - Polling runs only while the chat UI is on screen and the app is in the foreground ([setPolling]):
 *   the list every [listPollMs], an open thread every [threadPollMs] with `?after=<cursor>`.
 * - Sending is optimistic: the bubble shows at once ("Sending"), then is replaced by the server copy
 *   (matched by clientId) or marked "Failed" with tap-to-retry (same clientId, so no duplicates).
 * Intervals of 0 disable polling (tests).
 */
class ChatViewModel(
    private val repository: ChatRepository = AppGraph.chatRepository,
    private val messagesBus: MessageBus = AppGraph.messages,
    private val listPollMs: Long = 10_000,
    private val threadPollMs: Long = 3_000,
    private val clock: () -> Long = ::currentTimeMillis,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState(now = clock()))
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    /** Downloaded / just-sent photos by imageId, newest last, at most [IMAGE_CACHE_SIZE]. */
    private val _images = MutableStateFlow<Map<String, ImageLoad>>(emptyMap())
    val images: StateFlow<Map<String, ImageLoad>> = _images.asStateFlow()

    /** Photos of unsent messages (by clientId), kept for retry; and their imageId once uploaded. */
    private val localPhotos = mutableMapOf<String, ByteArray>()
    private val uploadedImages = mutableMapOf<String, String>()

    private var pollJob: Job? = null
    private var localSeq = 0

    /** Latest server change seen per conversation (for `?after=`). */
    private val cursors = mutableMapOf<String, Long>()

    init {
        viewModelScope.launch {
            repository.getMe().onSuccess { me -> _uiState.update { it.copy(me = me) } }
        }
        refreshConversations()
        loadContacts()
    }

    // ---- Lifecycle-driven polling ------------------------------------------------------------

    /**
     * Called by the UI on resume/pause. [listVisible]: the chat list is on screen.
     * [threadId]: the open conversation, or null. Passing false/null stops all polling.
     */
    fun setPolling(listVisible: Boolean, threadId: String?) {
        pollJob?.cancel()
        pollJob = null
        if (!listVisible && threadId == null) return
        _uiState.update { it.copy(now = clock()) }
        val interval = if (threadId != null) threadPollMs else listPollMs
        if (interval <= 0) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(interval)
                _uiState.update { it.copy(now = clock()) }
                if (threadId != null) {
                    if (syncMessages(threadId, full = false)) repository.markRead(threadId)
                } else {
                    loadConversations(showSpinner = false)
                }
            }
        }
    }

    // ---- List ---------------------------------------------------------------------------------

    fun onChatQueryChange(query: String) = _uiState.update { it.copy(chatQuery = query) }

    fun setFilter(filter: ChatFilter) = _uiState.update { it.copy(filter = filter) }

    fun refreshConversations() {
        viewModelScope.launch { loadConversations(showSpinner = true) }
    }

    private suspend fun loadConversations(showSpinner: Boolean) {
        if (showSpinner) _uiState.update { it.copy(isLoading = true) }
        repository.getConversations()
            .onSuccess { list ->
                _uiState.update { s ->
                    // The open thread is being read, so it has no unread messages locally.
                    s.copy(conversations = list.map { c -> if (c.id == s.openConversationId) c.copy(unreadCount = 0) else c })
                }
            }
            .onFailure { if (showSpinner) messagesBus.show(text(Res.string.couldn_t_load_chats)) }
        if (showSpinner) _uiState.update { it.copy(isLoading = false) }
    }

    // ---- Contacts / new chat ------------------------------------------------------------------

    private fun loadContacts() {
        viewModelScope.launch {
            repository.getContacts().onSuccess { list -> _uiState.update { it.copy(contacts = list) } }
        }
    }

    fun showContacts(show: Boolean) {
        _uiState.update { it.copy(showContacts = show, contactQuery = "") }
        if (show && _uiState.value.contacts.isEmpty()) {
            viewModelScope.launch {
                repository.getContacts()
                    .onSuccess { list -> _uiState.update { it.copy(contacts = list) } }
                    .onFailure { messagesBus.show(text(Res.string.couldn_t_load_contacts)) }
            }
        }
    }

    fun onContactQueryChange(query: String) = _uiState.update { it.copy(contactQuery = query) }

    /** Opens the existing chat with [contact] or creates one (from "New chat" or from search). */
    fun startChat(contact: ChatUser) {
        viewModelScope.launch {
            repository.startConversation(contact.id)
                .onSuccess { conv ->
                    _uiState.update { s ->
                        val others = s.conversations.filterNot { it.id == conv.id }
                        s.copy(conversations = listOf(conv) + others, showContacts = false, contactQuery = "", chatQuery = "")
                    }
                    openConversation(conv.id)
                }
                .onFailure { messagesBus.show(text(Res.string.couldn_t_start_chat_with_x, contact.name)) }
        }
    }

    // ---- Thread -------------------------------------------------------------------------------

    fun openConversation(id: String) {
        _uiState.update { s ->
            s.copy(
                openConversationId = id,
                now = clock(),
                conversations = s.conversations.map { if (it.id == id) it.copy(unreadCount = 0) else it },
            )
        }
        viewModelScope.launch {
            syncMessages(id, full = id !in cursors, markUnread = true)
            repository.markRead(id)
        }
    }

    fun closeConversation() {
        _uiState.update { it.copy(openConversationId = null, unreadMarker = null) }
        viewModelScope.launch { loadConversations(showSpinner = false) }
    }

    fun onDraftChange(text: String) {
        val id = _uiState.value.openConversationId ?: return
        _uiState.update { it.copy(drafts = it.drafts + (id to text.take(MAX_MESSAGE_LENGTH))) }
    }

    /** Sends the draft (and the picked photo and reply quote, if any). */
    fun send() {
        val s = _uiState.value
        if (post(s.draft, s.pendingPhoto)) {
            val id = s.openConversationId ?: return
            _uiState.update { it.copy(drafts = it.drafts - id, pendingPhotos = it.pendingPhotos - id) }
        }
    }

    /** A JPEG from the camera or gallery; it waits above the input so a caption can be added. */
    fun onPhotoPicked(jpeg: ByteArray) {
        val id = _uiState.value.openConversationId ?: return
        if (jpeg.isEmpty() || jpeg.size > MAX_IMAGE_BYTES) {
            messagesBus.show(text(Res.string.this_photo_is_too_large_to))
            return
        }
        _uiState.update { it.copy(pendingPhotos = it.pendingPhotos + (id to jpeg)) }
    }

    fun clearPendingPhoto() {
        val id = _uiState.value.openConversationId ?: return
        _uiState.update { it.copy(pendingPhotos = it.pendingPhotos - id) }
    }

    fun onPhotoError(message: String) = messagesBus.show(message)

    /** Starts downloading a photo the first time its bubble is shown (or again after a failure). */
    fun loadImage(conversationId: String, imageId: String) {
        val current = _images.value[imageId]
        if (current is ImageLoad.Ready || current == ImageLoad.Loading || imageId.startsWith(LOCAL_IMAGE_PREFIX)) return
        putImage(imageId, ImageLoad.Loading)
        viewModelScope.launch {
            repository.downloadImage(conversationId, imageId)
                .onSuccess { putImage(imageId, ImageLoad.Ready(it)) }
                .onFailure { putImage(imageId, ImageLoad.Failed) }
        }
    }

    /** Sends a quick reply at once; the typed draft is kept. */
    fun sendQuickReply(text: String) {
        post(text)
    }

    fun onMessageCopied() = messagesBus.show(text(Res.string.message_copied))

    /** Only messages the server has stored can be quoted (their id is final). */
    fun startReply(message: ChatMessage) {
        if (message.deleted || message.status == MessageStatus.Sending || message.status == MessageStatus.Failed) return
        _uiState.update { it.copy(replyingTo = it.replyingTo + (message.conversationId to message)) }
    }

    fun cancelReply() {
        val id = _uiState.value.openConversationId ?: return
        _uiState.update { it.copy(replyingTo = it.replyingTo - id) }
    }

    /**
     * Failed messages are only on this device, so they are just removed. Sent messages are
     * deleted for everyone: the bubble changes at once and is restored if the server refuses.
     */
    fun deleteMessage(message: ChatMessage) {
        val myId = _uiState.value.me?.id ?: "me"
        if (message.senderId != myId || message.deleted || message.status == MessageStatus.Sending) return
        val conversationId = message.conversationId
        if (message.status == MessageStatus.Failed) {
            forgetLocalPhoto(message)
            _uiState.update { s -> s.copy(messages = s.messages + (conversationId to s.messages[conversationId].orEmpty().filterNot { it.id == message.id })) }
            return
        }
        replaceMessage(conversationId, message.id, message.copy(text = "", deleted = true, imageId = null))
        clearReplyTo(message)
        viewModelScope.launch {
            repository.deleteMessage(conversationId, message.id)
                .onSuccess { tombstone -> replaceMessage(conversationId, message.id, tombstone); touchConversation(conversationId, tombstone, force = true) }
                .onFailure {
                    replaceMessage(conversationId, message.id, message)
                    messagesBus.show(text(Res.string.couldn_t_delete_the_message))
                }
        }
    }

    /** Loads one page of older messages when the user scrolls to the top of the thread. */
    fun loadOlder() {
        val s = _uiState.value
        val id = s.openConversationId ?: return
        if (!s.canLoadOlder) return
        val oldest = s.openMessages.first().sentAt
        _uiState.update { it.copy(loadingOlder = it.loadingOlder + id) }
        viewModelScope.launch {
            repository.getOlderMessages(id, oldest, CHAT_PAGE_SIZE)
                .onSuccess { older ->
                    if (older.isNotEmpty()) merge(id, older)
                    if (older.size < CHAT_PAGE_SIZE) _uiState.update { it.copy(historyComplete = it.historyComplete + id) }
                }
                .onFailure { messagesBus.show(text(Res.string.couldn_t_load_older_messages)) }
            _uiState.update { it.copy(loadingOlder = it.loadingOlder - id) }
        }
    }

    /** Adds an optimistic bubble and sends it. Returns false if there was nothing to send. */
    private fun post(rawText: String, photo: ByteArray? = null): Boolean {
        val s = _uiState.value
        val id = s.openConversationId ?: return false
        val text = rawText.trim().take(MAX_MESSAGE_LENGTH)
        if (text.isEmpty() && photo == null) return false
        val now = clock()
        val clientId = "local-$now-${++localSeq}"
        val localImageId = photo?.let {
            localPhotos[clientId] = it
            "$LOCAL_IMAGE_PREFIX$clientId".also { key -> putImage(key, ImageLoad.Ready(it)) }
        }
        val local = ChatMessage(
            id = clientId, conversationId = id, senderId = s.me?.id ?: "me", text = text,
            sentAt = now, status = MessageStatus.Sending, clientId = clientId, replyToId = s.replyTo?.id,
            imageId = localImageId,
        )
        _uiState.update {
            it.copy(
                now = now,
                replyingTo = it.replyingTo - id,
                unreadMarker = null, // like WhatsApp: answering means you've read them
                messages = it.messages + (id to (it.messages[id].orEmpty() + local)),
            )
        }
        touchConversation(id, local)
        deliver(id, local)
        return true
    }

    private fun clearReplyTo(message: ChatMessage) = _uiState.update { s ->
        if (s.replyingTo[message.conversationId]?.id == message.id) s.copy(replyingTo = s.replyingTo - message.conversationId) else s
    }

    /** Re-sends a message that failed; same clientId, so the server won't duplicate it. */
    fun retry(message: ChatMessage) {
        if (message.status != MessageStatus.Failed) return
        val sending = message.copy(status = MessageStatus.Sending)
        replaceMessage(message.conversationId, message.id, sending)
        deliver(message.conversationId, sending)
    }

    private fun deliver(conversationId: String, local: ChatMessage) {
        viewModelScope.launch {
            val imageId = uploadPhotoIfNeeded(conversationId, local).getOrElse {
                markFailed(conversationId, local)
                return@launch
            }
            repository.sendMessage(conversationId, local.text, local.clientId ?: local.id, local.replyToId, imageId)
                .onSuccess { server ->
                    forgetLocalPhoto(local)
                    replaceMessage(conversationId, local.id, server)
                    touchConversation(conversationId, server)
                }
                .onFailure { markFailed(conversationId, local) }
        }
    }

    private fun markFailed(conversationId: String, local: ChatMessage) {
        replaceMessage(conversationId, local.id, local.copy(status = MessageStatus.Failed))
        messagesBus.show(text(Res.string.message_not_sent_tap_it_to))
    }

    /** Uploads the photo of an unsent message once (a retry reuses the imageId). Returns the server imageId or null. */
    private suspend fun uploadPhotoIfNeeded(conversationId: String, local: ChatMessage): Result<String?> {
        val imageId = local.imageId ?: return Result.success(null)
        if (!imageId.startsWith(LOCAL_IMAGE_PREFIX)) return Result.success(imageId)
        val clientId = local.clientId ?: local.id
        uploadedImages[clientId]?.let { return Result.success(it) }
        val jpeg = localPhotos[clientId] ?: return Result.failure(IllegalStateException("The photo is no longer available"))
        return repository.uploadImage(conversationId, jpeg).onSuccess { serverId ->
            uploadedImages[clientId] = serverId
            putImage(serverId, ImageLoad.Ready(jpeg)) // no need to download what we just sent
        }
    }

    private fun forgetLocalPhoto(message: ChatMessage) {
        val clientId = message.clientId ?: message.id
        localPhotos.remove(clientId)
        uploadedImages.remove(clientId)
        _images.update { it - "$LOCAL_IMAGE_PREFIX$clientId" }
    }

    /** Adds or refreshes a cache entry; drops the oldest finished downloads beyond [IMAGE_CACHE_SIZE]. */
    private fun putImage(imageId: String, load: ImageLoad) = _images.update { current ->
        val next = LinkedHashMap(current)
        next.remove(imageId)
        next[imageId] = load
        val evictable = next.keys.filter { !it.startsWith(LOCAL_IMAGE_PREFIX) && next[it] != ImageLoad.Loading }
        evictable.take((next.size - IMAGE_CACHE_SIZE).coerceAtLeast(0)).forEach(next::remove)
        next
    }

    /**
     * Fetches new/changed messages and merges them. Returns true if a message from the
     * other participant arrived (so the caller can mark it read). With [markUnread], the
     * first unread message gets the "N unread messages" divider.
     */
    private suspend fun syncMessages(conversationId: String, full: Boolean, markUnread: Boolean = false): Boolean {
        val after = if (full) null else cursors[conversationId]
        val incoming = repository.getMessages(conversationId, after).getOrNull() ?: run {
            if (full) messagesBus.show(text(Res.string.couldn_t_load_messages))
            return false
        }
        // A first page shorter than a full page means the whole history is loaded.
        if (full && incoming.size < CHAT_PAGE_SIZE) _uiState.update { it.copy(historyComplete = it.historyComplete + conversationId) }
        if (incoming.isEmpty()) return false
        cursors[conversationId] = maxOf(cursors[conversationId] ?: 0, incoming.maxOf { it.cursor })
        val myId = _uiState.value.me?.id ?: "me"
        val unread = if (markUnread) incoming.filter { it.senderId != myId && it.status != MessageStatus.Read && !it.deleted } else emptyList()
        val marker = unread.firstOrNull()?.let { UnreadMarker(conversationId, it.id, unread.size) }
        val newFromOther = merge(conversationId, incoming, marker)
        _uiState.value.messages[conversationId]?.lastOrNull()?.let { touchConversation(conversationId, it) }
        return newFromOther
    }

    /** Merges server messages into the loaded list (replacing optimistic copies). Returns true if new ones came from the other person. */
    private fun merge(conversationId: String, incoming: List<ChatMessage>, marker: UnreadMarker? = null): Boolean {
        val myId = _uiState.value.me?.id ?: "me"
        var newFromOther = false
        _uiState.update { s ->
            val byId = LinkedHashMap<String, ChatMessage>()
            s.messages[conversationId].orEmpty().forEach { byId[it.id] = it }
            incoming.forEach { msg ->
                msg.clientId?.let { cid -> byId.remove(cid) } // replace the optimistic copy
                if (msg.senderId != myId && msg.id !in byId) newFromOther = true
                byId[msg.id] = if (msg.senderId != myId && conversationId == s.openConversationId) {
                    msg.copy(status = MessageStatus.Read)
                } else msg
            }
            val merged = byId.values.sortedWith(compareBy({ it.sentAt }, { it.id }))
            s.copy(messages = s.messages + (conversationId to merged), unreadMarker = marker ?: s.unreadMarker)
        }
        return newFromOther
    }

    private fun replaceMessage(conversationId: String, oldId: String, new: ChatMessage) {
        _uiState.update { s ->
            val list = s.messages[conversationId].orEmpty()
            val replaced = if (list.any { it.id == new.id && it.id != oldId }) list.filterNot { it.id == oldId }
            else list.map { if (it.id == oldId) new else it }
            s.copy(messages = s.messages + (conversationId to replaced))
        }
    }

    /**
     * Updates the list preview and moves the conversation to the top. [force] also updates
     * an older message that is the current preview (e.g. it was just deleted).
     */
    private fun touchConversation(conversationId: String, last: ChatMessage, force: Boolean = false) {
        _uiState.update { s ->
            val conv = s.conversations.firstOrNull { it.id == conversationId } ?: return@update s
            if (force) {
                return@update if (conv.lastMessage?.id == last.id) {
                    s.copy(conversations = s.conversations.map { if (it.id == conversationId) it.copy(lastMessage = last) else it })
                } else s
            }
            if ((conv.lastMessage?.sentAt ?: 0) > last.sentAt) return@update s
            val updated = conv.copy(lastMessage = last, updatedAt = last.sentAt)
            s.copy(conversations = listOf(updated) + s.conversations.filterNot { it.id == conversationId })
        }
    }
}
