package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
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

    @Test
    fun replyQuotesTheOriginalAndIsSentWithItsId() {
        vm.openConversation("c-david")
        val original = state.openMessages.last()
        vm.startReply(original)
        assertEquals(original.id, state.replyTo?.id)
        vm.onDraftChange("Approved")
        vm.send()
        val sent = state.openMessages.last()
        assertEquals(original.id, sent.replyToId)
        assertNull(state.replyTo)
        vm.startReply(original)
        vm.cancelReply()
        assertNull(state.replyTo)
    }

    @Test
    fun cannotReplyToUnsentOrDeletedMessages() {
        val flaky = FlakyChatRepository(DemoChatRepository(clock = { now }))
        val v = ChatViewModel(flaky, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
        v.openConversation("c-sarah")
        flaky.failSends = true
        v.onDraftChange("hello")
        v.send()
        v.startReply(v.uiState.value.openMessages.last())
        assertNull(v.uiState.value.replyTo)
    }

    @Test
    fun quickReplySendsAtOnceAndKeepsTheDraft() {
        vm.openConversation("c-sarah")
        vm.onDraftChange("half typed")
        vm.sendQuickReply("Approved ✅")
        assertEquals("Approved ✅", state.openMessages.last().text)
        assertEquals("half typed", state.draft)
        assertEquals(Res.string.qr_approved, quickRepliesFor(state.me?.role).first()) // manager set
        assertEquals(Res.string.qr_on_my_way, quickRepliesFor(fi.metropolia.facilitymanagement.data.ChatRole.Worker).first())
    }

    @Test
    fun deleteOwnMessageForEveryone() {
        vm.openConversation("c-sarah")
        val mine = state.openMessages.first { it.senderId == "me" }
        vm.deleteMessage(mine)
        val deleted = state.openMessages.first { it.id == mine.id }
        assertTrue(deleted.deleted)
        assertEquals("", deleted.text)
        val theirs = state.openMessages.first { it.senderId != "me" }
        vm.deleteMessage(theirs) // not allowed
        assertTrue(!state.openMessages.first { it.id == theirs.id }.deleted)
    }

    @Test
    fun deletedLastMessageUpdatesTheListPreview() {
        vm.openConversation("c-sarah")
        vm.onDraftChange("oops")
        vm.send()
        val last = state.openMessages.last()
        vm.deleteMessage(last)
        assertTrue(state.conversations.first { it.id == "c-sarah" }.lastMessage?.deleted == true)
    }

    @Test
    fun failedDeleteIsRestored() {
        val flaky = FlakyChatRepository(DemoChatRepository(clock = { now }))
        val v = ChatViewModel(flaky, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
        v.openConversation("c-sarah")
        val mine = v.uiState.value.openMessages.first { it.senderId == "me" }
        flaky.failDeletes = true
        v.deleteMessage(mine)
        assertEquals(mine, v.uiState.value.openMessages.first { it.id == mine.id })
        assertNotNull(bus.last)
    }

    @Test
    fun failedMessageIsDeletedLocally() {
        val flaky = FlakyChatRepository(DemoChatRepository(clock = { now }))
        val v = ChatViewModel(flaky, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
        v.openConversation("c-sarah")
        flaky.failSends = true
        v.onDraftChange("lost")
        v.send()
        val failed = v.uiState.value.openMessages.last()
        v.deleteMessage(failed)
        assertTrue(v.uiState.value.openMessages.none { it.text == "lost" })
    }

    @Test
    fun olderMessagesLoadPageByPageUntilTheStart() {
        vm.openConversation("c-marcus")
        assertEquals(30, state.openMessages.size) // newest page only
        assertTrue(state.canLoadOlder)
        val firstLoaded = state.openMessages.first().sentAt
        vm.loadOlder()
        assertEquals(48, state.openMessages.size) // 45 history + 3 recent
        assertTrue(state.openMessages.first().sentAt < firstLoaded)
        assertTrue(!state.canLoadOlder) // short page = start of the chat
        assertEquals(state.openMessages.sortedBy { it.sentAt }, state.openMessages)
    }

    @Test
    fun shortChatsNeedNoOlderPage() {
        vm.openConversation("c-sarah")
        assertTrue(!state.canLoadOlder)
    }

    @Test
    fun unreadDividerMarksTheFirstUnreadMessageUntilYouAnswer() {
        vm.openConversation("c-david")
        val marker = assertNotNull(state.openUnreadMarker)
        assertEquals(2, marker.count)
        assertEquals(state.openMessages.first().id, marker.messageId)
        vm.onDraftChange("Looking now")
        vm.send()
        assertNull(state.openUnreadMarker)
        vm.closeConversation()
        vm.openConversation("c-sarah")
        assertNull(state.openUnreadMarker) // nothing unread there
    }

    @Test
    fun draftIsCappedAtTheMaximumLength() {
        vm.openConversation("c-sarah")
        vm.onDraftChange("x".repeat(5_000))
        assertEquals(2_000, state.draft.length)
    }

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)

    @Test
    fun photoWaitsForCaptionThenIsUploadedAndSent() {
        vm.openConversation("c-sarah")
        vm.onPhotoPicked(jpeg)
        assertNotNull(state.pendingPhoto)
        vm.onDraftChange("Ward 2A done")
        vm.send()
        val sent = state.openMessages.last()
        assertEquals("Ward 2A done", sent.text)
        val imageId = assertNotNull(sent.imageId)
        assertTrue(!imageId.startsWith(LOCAL_IMAGE_PREFIX)) // server id
        assertNull(state.pendingPhoto)
        assertEquals("", state.draft)
        assertTrue(vm.images.value[imageId] is ImageLoad.Ready) // no re-download of our own photo
        assertTrue(vm.images.value.keys.none { it.startsWith(LOCAL_IMAGE_PREFIX) })
        assertEquals("📷 Ward 2A done", state.conversations.first().lastMessage?.previewText())
    }

    @Test
    fun photoWithoutCaptionCanBeSent() {
        vm.openConversation("c-sarah")
        vm.onPhotoPicked(jpeg)
        vm.send()
        assertEquals("", state.openMessages.last().text)
        assertNotNull(state.openMessages.last().imageId)
        assertEquals("📷 Photo", state.openMessages.last().previewText())
    }

    @Test
    fun removingThePendingPhoto() {
        vm.openConversation("c-sarah")
        vm.onPhotoPicked(jpeg)
        vm.clearPendingPhoto()
        assertNull(state.pendingPhoto)
        vm.send() // nothing to send
        assertTrue(state.openMessages.none { it.imageId != null })
    }

    @Test
    fun tooLargePhotoIsRejected() {
        vm.openConversation("c-sarah")
        vm.onPhotoPicked(ByteArray(5 * 1024 * 1024 + 1))
        assertNull(state.pendingPhoto)
        assertNotNull(bus.last)
    }

    @Test
    fun failedPhotoUploadCanBeRetriedAndUploadsOnlyOnce() {
        val flaky = FlakyChatRepository(DemoChatRepository(clock = { now }))
        val v = ChatViewModel(flaky, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
        v.openConversation("c-sarah")
        flaky.failSends = true // upload works, message send fails
        v.onPhotoPicked(jpeg)
        v.send()
        val failed = v.uiState.value.openMessages.last()
        assertEquals(MessageStatus.Failed, failed.status)
        assertTrue(v.images.value[failed.imageId] is ImageLoad.Ready) // still shown from the device
        flaky.failSends = false
        v.retry(failed)
        assertEquals(MessageStatus.Sent, v.uiState.value.openMessages.last().status)
        assertEquals(1, flaky.uploads)
    }

    @Test
    fun failedUploadMarksTheMessageFailed() {
        val flaky = FlakyChatRepository(DemoChatRepository(clock = { now }))
        val v = ChatViewModel(flaky, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
        v.openConversation("c-sarah")
        flaky.failUploads = true
        v.onPhotoPicked(jpeg)
        v.send()
        assertEquals(MessageStatus.Failed, v.uiState.value.openMessages.last().status)
        v.deleteMessage(v.uiState.value.openMessages.last())
        assertTrue(v.uiState.value.openMessages.none { it.imageId != null })
        assertTrue(v.images.value.isEmpty())
    }

    @Test
    fun receivedPhotosAreDownloadedOnce() {
        val demo = DemoChatRepository(clock = { now })
        val v = ChatViewModel(demo, bus, listPollMs = 0, threadPollMs = 0, clock = { now })
        v.openConversation("c-sarah")
        v.onPhotoPicked(jpeg)
        v.send()
        val imageId = assertNotNull(v.uiState.value.openMessages.last().imageId)
        val fresh = ChatViewModel(demo, bus, listPollMs = 0, threadPollMs = 0, clock = { now }) // another device
        fresh.openConversation("c-sarah")
        assertNull(fresh.images.value[imageId])
        fresh.loadImage("c-sarah", imageId)
        val ready = fresh.images.value[imageId]
        assertTrue(ready is ImageLoad.Ready && ready.jpeg.contentEquals(jpeg))
        fresh.loadImage("c-sarah", "missing")
        assertEquals(ImageLoad.Failed, fresh.images.value["missing"])
    }

    @Test
    fun deletingAPhotoRemovesTheImage() {
        vm.openConversation("c-sarah")
        vm.onPhotoPicked(jpeg)
        vm.send()
        val sent = state.openMessages.last()
        vm.deleteMessage(sent)
        val deleted = state.openMessages.last()
        assertTrue(deleted.deleted)
        assertNull(deleted.imageId)
    }
}

private class FlakyChatRepository(private val inner: ChatRepository) : ChatRepository by inner {
    var failSends = false
    var failDeletes = false
    var failUploads = false
    var uploads = 0
    override suspend fun sendMessage(conversationId: String, text: String, clientId: String, replyToId: String?, imageId: String?): Result<ChatMessage> =
        if (failSends) Result.failure(IllegalStateException("offline")) else inner.sendMessage(conversationId, text, clientId, replyToId, imageId)
    override suspend fun uploadImage(conversationId: String, jpeg: ByteArray): Result<String> {
        uploads++
        return if (failUploads) Result.failure(IllegalStateException("offline")) else inner.uploadImage(conversationId, jpeg)
    }
    override suspend fun deleteMessage(conversationId: String, messageId: String): Result<ChatMessage> =
        if (failDeletes) Result.failure(IllegalStateException("offline")) else inner.deleteMessage(conversationId, messageId)
}
