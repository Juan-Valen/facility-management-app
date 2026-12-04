package fi.metropolia.facilitymanagement

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Conversation

/** Chats tab: list ⇄ new chat ⇄ thread. Polls only while visible and the app is resumed. */
@Composable
internal fun ChatsScreen(vm: ChatViewModel) {
    val state by vm.uiState.collectAsState()
    val images by vm.images.collectAsState()
    val open = state.openConversation

    val threadActions = remember(vm) {
        ThreadActions(
            onDraftChange = vm::onDraftChange,
            onSend = vm::send,
            onQuickReply = vm::sendQuickReply,
            onRetry = vm::retry,
            onReply = vm::startReply,
            onCancelReply = vm::cancelReply,
            onDelete = vm::deleteMessage,
            onCopied = vm::onMessageCopied,
            onLoadOlder = vm::loadOlder,
            onPhotoPicked = vm::onPhotoPicked,
            onPhotoError = vm::onPhotoError,
            onClearPhoto = vm::clearPendingPhoto,
            onLoadImage = vm::loadImage,
            onBack = vm::closeConversation,
        )
    }
    LifecycleResumeEffect(vm, open?.id, state.showContacts) {
        vm.setPolling(listVisible = open == null && !state.showContacts, threadId = open?.id)
        onPauseOrDispose { vm.setPolling(listVisible = false, threadId = null) }
    }
    // Android back closes the thread / picker instead of leaving the app.
    PlatformBackHandler(enabled = open != null) { vm.closeConversation() }
    PlatformBackHandler(enabled = open == null && state.showContacts) { vm.showContacts(false) }

    when {
        open != null -> key(open.id) {
            ChatThreadScreen(
                conversation = open,
                messages = state.openMessages,
                myId = state.me?.id ?: "me",
                now = state.now,
                draft = state.draft,
                replyTo = state.replyTo,
                unreadMarker = state.openUnreadMarker,
                quickReplies = state.quickReplies,
                canLoadOlder = state.canLoadOlder,
                isLoadingOlder = state.isLoadingOlder,
                pendingPhoto = state.pendingPhoto,
                images = images,
                actions = threadActions,
            )
        }
        state.showContacts -> ChatContactsScreen(
            contacts = state.visibleContacts,
            totalContacts = state.contacts.size,
            query = state.contactQuery,
            onQueryChange = vm::onContactQueryChange,
            onPick = vm::startChat,
            onBack = { vm.showContacts(false) },
        )
        else -> ChatListScreen(
            conversations = state.visibleConversations,
            searchContacts = state.searchContacts,
            myId = state.me?.id ?: "me",
            now = state.now,
            query = state.chatQuery,
            filter = state.filter,
            isLoading = state.isLoading,
            hasAnyChats = state.conversations.isNotEmpty(),
            onQueryChange = vm::onChatQueryChange,
            onFilterChange = vm::setFilter,
            onOpen = vm::openConversation,
            onStartChat = vm::startChat,
            onNewChat = { vm.showContacts(true) },
        )
    }
}

@Composable
private fun ChatListScreen(
    conversations: List<Conversation>,
    searchContacts: List<ChatUser>,
    myId: String,
    now: Long,
    query: String,
    filter: ChatFilter,
    isLoading: Boolean,
    hasAnyChats: Boolean,
    onQueryChange: (String) -> Unit,
    onFilterChange: (ChatFilter) -> Unit,
    onOpen: (String) -> Unit,
    onStartChat: (ChatUser) -> Unit,
    onNewChat: () -> Unit,
) {
    val searching = query.isNotBlank()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
            item(key = "search", contentType = "search") {
                Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
                    SearchBar<Nothing>(query = query, onQueryChange = onQueryChange, placeholder = "Search chats or people")
                }
            }
            item(key = "filters", contentType = "filters") { FilterChips(filter, onFilterChange) }

            if (searching && conversations.isNotEmpty()) item(key = "h-chats", contentType = "header") { ChatSectionHeader("Chats") }
            items(conversations, key = { it.id }, contentType = { "conversation" }) { conv ->
                ConversationRow(conv, myId, now, onClick = { onOpen(conv.id) })
            }

            if (searchContacts.isNotEmpty()) {
                item(key = "h-contacts", contentType = "header") { ChatSectionHeader("Contacts") }
                items(searchContacts, key = { "contact-${it.id}" }, contentType = { "contact" }) { user ->
                    ContactRow(user, onClick = { onStartChat(user) })
                }
            }

            if (conversations.isEmpty() && searchContacts.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    EmptyState(
                        when {
                            isLoading -> "Loading…"
                            searching -> "No chats or people match \"$query\""
                            filter != ChatFilter.All && hasAnyChats -> "No ${filter.label.lowercase()} chats"
                            else -> "No chats yet. Tap + to start one."
                        }
                    )
                }
            }
        }
        FloatingActionButton(
            onClick = onNewChat,
            containerColor = WeColors.Accent,
            contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = "New chat")
        }
    }
}

@Composable
private fun FilterChips(selected: ChatFilter, onSelect: (ChatFilter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(ChatFilter.entries, key = { it.name }) { f ->
            FilterChip(
                selected = f == selected,
                onClick = { onSelect(f) },
                label = { Text(f.label, fontSize = 13.sp) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = WeColors.SoftBlue,
                    selectedLabelColor = WeColors.Navy,
                ),
            )
        }
    }
}

@Composable
private fun ConversationRow(conv: Conversation, myId: String, now: Long, onClick: () -> Unit) {
    val last = conv.lastMessage
    Column(
        Modifier.fillMaxWidth().background(WeColors.Surface)
            .clickable(onClickLabel = "Open chat with ${conv.participant.name}", role = Role.Button, onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(conv.participant, 50)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        conv.participant.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    RoleChip(conv.participant.role)
                    Spacer(Modifier.weight(1f))
                    if (last != null) {
                        Text(
                            ChatTime.listLabel(last.sentAt, now), fontSize = 12.sp,
                            color = if (conv.unreadCount > 0) WeColors.ChatUnread else WeColors.ChatMeta,
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (last != null && last.senderId == myId && !last.deleted) {
                        StatusTick(last.status, Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(
                        when {
                            last == null -> "Tap to start chatting"
                            last.deleted -> "🚫 $DELETED_TEXT"
                            else -> last.previewText()
                        },
                        color = WeColors.ChatMeta, fontSize = 14.sp,
                        fontStyle = if (last?.deleted == true) FontStyle.Italic else FontStyle.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    if (conv.unreadCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        UnreadBadge(conv.unreadCount)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 78.dp), color = WeColors.Border)
    }
}

@Composable
private fun UnreadBadge(count: Int) {
    Box(
        Modifier.heightIn(min = 20.dp).widthIn(min = 20.dp).clip(CircleShape)
            .background(WeColors.ChatUnread).padding(horizontal = 6.dp)
            .semantics { contentDescription = "$count unread ${if (count == 1) "message" else "messages"}" },
        contentAlignment = Alignment.Center
    ) {
        Text(if (count > 99) "99+" else "$count", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
