package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.MessageStatus
import fi.metropolia.facilitymanagement.data.repository.ChatRepository
import fi.metropolia.facilitymanagement.data.repository.DemoChatRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatViewModelTest {
    private var now = 1_800_000_000_000L
    private lateinit var repo: DemoChatRepository
    private lateinit var bus: MessageBus
    private lateinit var vm: ChatViewModel
    private val state get() = vm.uiState.value

    @BeforeTest
    fun setUp() {
        TestMain.set()
        repo = DemoChatRepository(clock = { now }, replyDelayMs = 2_000)
        bus = MessageBus()
        vm = ChatViewModel(repo, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
    }

    @AfterTest
    fun tearDown() = TestMain.reset()

    @Test
    fun loadsConversationsNewestFirstWithUnread() {
        assertEquals("Tanvir Nibir", state.me?.name)
        assertEquals(listOf("c-marcus", "c-david", "c-sarah"), state.conversations.map { it.id })
        assertEquals(3, state.totalUnread) // Marcus 1 + David 2
    }

    @Test
    fun openingConversationLoadsMessagesAndClearsUnread() {
        vm.openConversation("c-david")
        assertEquals(2, state.openMessages.size)
        assertEquals(0, state.openConversation?.unreadCount)
        assertTrue(state.openMessages.all { it.status == MessageStatus.Read })
        vm.closeConversation()
        assertNull(state.openConversationId)
        assertEquals(1, state.totalUnread) // only Marcus left, confirmed by the server reload
    }

    @Test
    fun sendIsOptimisticThenConfirmedAndMovesChatToTop() {
        vm.openConversation("c-sarah")
        vm.onDraftChange("  Please restock gloves  ")
        vm.send()
        val mine = state.openMessages.last()
        assertEquals("Please restock gloves", mine.text)
        assertEquals(MessageStatus.Sent, mine.status) // mock answers immediately
        assertTrue(!mine.id.startsWith("local-")) // optimistic copy replaced by the server copy
        assertEquals("", state.draft)
        assertEquals("c-sarah", state.conversations.first().id)
        assertEquals(1, state.openMessages.count { it.text == "Please restock gloves" })
    }

    @Test
    fun replyArrivesOnNextSyncAndMyMessageBecomesRead() {
        vm.openConversation("c-sarah")
        vm.onDraftChange("Are you on site?")
        vm.send()
        val before = state.openMessages.size
        now += 2_500
        vm.openConversation("c-sarah") // re-sync (what the poller does)
        assertEquals(before + 1, state.openMessages.size)
        assertEquals("u-sarah", state.openMessages.last().senderId)
        assertEquals(MessageStatus.Read, state.openMessages.first { it.text == "Are you on site?" }.status)
    }

    @Test
    fun emptyDraftIsNotSent() {
        vm.openConversation("c-sarah")
        val before = state.openMessages.size
        vm.onDraftChange("   ")
        vm.send()
        assertEquals(before, state.openMessages.size)
    }

    @Test
    fun draftsAreKeptPerConversation() {
        vm.openConversation("c-sarah")
        vm.onDraftChange("half written")
        vm.closeConversation()
        vm.openConversation("c-david")
        assertEquals("", state.draft)
        vm.openConversation("c-sarah")
        assertEquals("half written", state.draft)
    }

    @Test
    fun startChatWithNewContactCreatesAndOpensConversation() {
        vm.showContacts(true)
        assertTrue(state.showContacts)
        assertEquals("Aino Virtanen", state.contacts.first().name) // Supervisor sorted before Workers
        val juho = state.contacts.first { it.id == "u-juho" }
        vm.startChat(juho)
        assertEquals("c-u-juho", state.openConversationId)
        assertTrue(!state.showContacts)
        assertEquals(juho, state.openConversation?.participant)
    }

    @Test
    fun searchFiltersByNameRoleAndLastMessage() {
        vm.onChatQueryChange("viroguard")
        assertEquals(listOf("c-marcus"), state.visibleConversations.map { it.id })
        vm.onChatQueryChange("sarah")
        assertEquals(listOf("c-sarah"), state.visibleConversations.map { it.id })
    }

    @Test
    fun chatSearchAlsoFindsPeopleWithoutAChat() {
        vm.onChatQueryChange("juho")
        assertTrue(state.visibleConversations.isEmpty())
        assertEquals(listOf("u-juho"), state.searchContacts.map { it.id })
        vm.onChatQueryChange("marcus") // already has a chat → only in Chats, not Contacts
        assertEquals(listOf("c-marcus"), state.visibleConversations.map { it.id })
        assertTrue(state.searchContacts.isEmpty())
        vm.startChat(state.contacts.first { it.id == "u-aino" })
        assertEquals("", state.chatQuery) // starting a chat clears the search
    }

    @Test
    fun filterChips() {
        vm.setFilter(ChatFilter.Unread)
        assertEquals(setOf("c-marcus", "c-david"), state.visibleConversations.map { it.id }.toSet())
        vm.setFilter(ChatFilter.Supervisors)
        assertTrue(state.visibleConversations.isEmpty())
        vm.setFilter(ChatFilter.Workers)
        assertEquals(3, state.visibleConversations.size)
        vm.onChatQueryChange("sarah")
        assertEquals(listOf("c-sarah"), state.visibleConversations.map { it.id }) // filter + search combine
    }

    @Test
    fun chatSearchAndContactSearchAreIndependent() {
        vm.onChatQueryChange("david")
        vm.showContacts(true)
        vm.onContactQueryChange("night")
        assertEquals(listOf("u-aino"), state.visibleContacts.map { it.id }) // matches subtitle
        vm.showContacts(false)
        assertEquals("david", state.chatQuery)
        assertEquals("", state.contactQuery)
    }

    @Test
    fun demoRepositoryCanTurnOffAutoReplies() {
        val quiet = ChatViewModel(DemoChatRepository(clock = { now }, autoReply = false), bus, 0, 0, clock = { now })
        quiet.openConversation("c-sarah")
        quiet.onDraftChange("ping")
        quiet.send()
        val size = quiet.uiState.value.openMessages.size
        now += 10_000
        quiet.openConversation("c-sarah")
        assertEquals(size, quiet.uiState.value.openMessages.size)
    }

    @Test
    fun pollingCanBeStartedAndStoppedSafely() {
        vm.setPolling(listVisible = true, threadId = null)
        vm.setPolling(listVisible = false, threadId = "c-sarah")
        vm.setPolling(listVisible = false, threadId = null)
        assertEquals(now, state.now)
    }

    @Test
    fun failedSendIsMarkedAndRetrySucceeds() {
        val flaky = FlakyChatRepository(DemoChatRepository(clock = { now }))
        val v = ChatViewModel(flaky, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
        v.openConversation("c-sarah")
        flaky.failSends = true
        v.onDraftChange("hello")
        v.send()
        val failed = v.uiState.value.openMessages.last()
        assertEquals(MessageStatus.Failed, failed.status)
        assertNotNull(bus.last)
        flaky.failSends = false
        v.retry(failed)
        val sent = v.uiState.value.openMessages.last()
        assertEquals(MessageStatus.Sent, sent.status)
        assertEquals(1, v.uiState.value.openMessages.count { it.text == "hello" })
    }
}

private class FlakyChatRepository(private val inner: ChatRepository) : ChatRepository by inner {
    var failSends = false
    override suspend fun sendMessage(conversationId: String, text: String, clientId: String): Result<ChatMessage> =
        if (failSends) Result.failure(IllegalStateException("offline")) else inner.sendMessage(conversationId, text, clientId)
}
