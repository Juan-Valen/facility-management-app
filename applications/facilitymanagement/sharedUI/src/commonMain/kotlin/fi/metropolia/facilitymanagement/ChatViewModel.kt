package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.ChatRole
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.MessageStatus
import fi.metropolia.facilitymanagement.data.currentTimeMillis
import fi.metropolia.facilitymanagement.data.repository.ChatRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Quick filters above the chat list (WhatsApp-style chips). */
enum class ChatFilter(val label: String) {
    All("All"), Unread("Unread"), Managers("Managers"), Supervisors("Supervisors"), Workers("Workers");

    fun accepts(c: Conversation): Boolean = when (this) {
        All -> true
        Unread -> c.unreadCount > 0
        Managers -> c.participant.role == ChatRole.Manager
        Supervisors -> c.participant.role == ChatRole.Supervisor
        Workers -> c.participant.role == ChatRole.Worker
    }
}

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
            .onFailure { if (showSpinner) messagesBus.show("Couldn't load chats") }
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
                    .onFailure { messagesBus.show("Couldn't load contacts") }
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
                .onFailure { messagesBus.show("Couldn't start chat with ${contact.name}") }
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
            syncMessages(id, full = id !in cursors)
            repository.markRead(id)
        }
    }

    fun closeConversation() {
        _uiState.update { it.copy(openConversationId = null) }
        viewModelScope.launch { loadConversations(showSpinner = false) }
    }

    fun onDraftChange(text: String) {
        val id = _uiState.value.openConversationId ?: return
        _uiState.update { it.copy(drafts = it.drafts + (id to text)) }
    }

    fun send() {
        val s = _uiState.value
        val id = s.openConversationId ?: return
        val text = s.draft.trim()
        if (text.isEmpty()) return
        val now = clock()
        val clientId = "local-$now-${++localSeq}"
        val local = ChatMessage(
            id = clientId, conversationId = id, senderId = s.me?.id ?: "me", text = text,
            sentAt = now, status = MessageStatus.Sending, clientId = clientId,
        )
        _uiState.update {
            it.copy(now = now, drafts = it.drafts - id, messages = it.messages + (id to (it.messages[id].orEmpty() + local)))
        }
        touchConversation(id, local)
        deliver(id, local)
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
            repository.sendMessage(conversationId, local.text, local.clientId ?: local.id)
                .onSuccess { server ->
                    replaceMessage(conversationId, local.id, server)
                    touchConversation(conversationId, server)
                }
                .onFailure {
                    replaceMessage(conversationId, local.id, local.copy(status = MessageStatus.Failed))
                    messagesBus.show("Message not sent. Tap it to retry.")
                }
        }
    }

    /**
     * Fetches new/changed messages and merges them. Returns true if a message from the
     * other participant arrived (so the caller can mark it read).
     */
    private suspend fun syncMessages(conversationId: String, full: Boolean): Boolean {
        val after = if (full) null else cursors[conversationId]
        val incoming = repository.getMessages(conversationId, after).getOrNull() ?: run {
            if (full) messagesBus.show("Couldn't load messages")
            return false
        }
        if (incoming.isEmpty()) return false
        cursors[conversationId] = maxOf(cursors[conversationId] ?: 0, incoming.maxOf { it.cursor })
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
            s.copy(messages = s.messages + (conversationId to merged))
        }
        _uiState.value.messages[conversationId]?.lastOrNull()?.let { touchConversation(conversationId, it) }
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

    /** Updates the list preview and moves the conversation to the top. */
    private fun touchConversation(conversationId: String, last: ChatMessage) {
        _uiState.update { s ->
            val conv = s.conversations.firstOrNull { it.id == conversationId } ?: return@update s
            if ((conv.lastMessage?.sentAt ?: 0) > last.sentAt) return@update s
            val updated = conv.copy(lastMessage = last, updatedAt = last.sentAt)
            s.copy(conversations = listOf(updated) + s.conversations.filterNot { it.id == conversationId })
        }
    }
}
