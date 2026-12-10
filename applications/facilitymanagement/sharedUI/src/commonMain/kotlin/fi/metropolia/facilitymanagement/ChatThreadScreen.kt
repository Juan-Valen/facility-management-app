package fi.metropolia.facilitymanagement

import org.jetbrains.compose.resources.StringResource
import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.MessageStatus
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap


/** Everything the thread can ask the ViewModel to do. Create once per ViewModel (stable). */
@Immutable
internal class ThreadActions(
    val onDraftChange: (String) -> Unit,
    val onSend: () -> Unit,
    val onQuickReply: (String) -> Unit,
    val onRetry: (ChatMessage) -> Unit,
    val onReply: (ChatMessage) -> Unit,
    val onCancelReply: () -> Unit,
    val onDelete: (ChatMessage) -> Unit,
    val onCopied: () -> Unit,
    val onLoadOlder: () -> Unit,
    val onPhotoPicked: (ByteArray) -> Unit,
    val onPhotoError: (String) -> Unit,
    val onClearPhoto: () -> Unit,
    val onLoadImage: (conversationId: String, imageId: String) -> Unit,
    val onBack: () -> Unit,
)

/** Short text for a message in quotes and previews ("📷 Photo" for a photo without caption). */
internal fun ChatMessage.previewText(labels: ChatLabels = ChatLabels()): String = when {
    deleted -> labels.deleted
    imageId != null -> "📷 " + text.ifEmpty { labels.photo }
    else -> text
}

/** What a reply shows of the message it answers. */
@Immutable
private data class Quote(val messageId: String, val author: String, val text: String, val mine: Boolean)

private sealed interface ThreadRow { val key: String }
private data class DayRow(val label: String, override val key: String) : ThreadRow
private data class UnreadRow(val count: Int) : ThreadRow { override val key: String get() = "unread" }
private data class MessageRow(val message: ChatMessage, val mine: Boolean, val tail: Boolean, val quote: Quote?) : ThreadRow {
    // clientId keeps the key stable when the optimistic copy is replaced by the server copy.
    override val key: String get() = message.clientId ?: message.id
}

/** Chronological rows with day chips and the unread divider, reversed for a bottom-anchored (reverseLayout) list. */
private fun buildRows(
    messages: List<ChatMessage>,
    myId: String,
    now: Long,
    participantName: String,
    marker: UnreadMarker?,
    labels: ChatLabels = ChatLabels(),
): List<ThreadRow> {
    val byId = messages.associateBy { it.id }
    val rows = ArrayList<ThreadRow>(messages.size + 6)
    messages.forEachIndexed { i, msg ->
        val prev = messages.getOrNull(i - 1)
        val newDay = prev == null || !ChatTime.sameDay(prev.sentAt, msg.sentAt)
        if (newDay) rows += DayRow(ChatTime.dayLabel(msg.sentAt, now, labels), "day-${msg.sentAt}")
        if (marker != null && msg.id == marker.messageId) rows += UnreadRow(marker.count)
        val quote = msg.replyToId?.let { id ->
            val original = byId[id]
            when {
                original == null -> Quote(id, "", labels.originalMessage, mine = false)
                else -> Quote(
                    id,
                    author = if (original.senderId == myId) labels.you else participantName,
                    text = original.previewText(labels),
                    mine = original.senderId == myId,
                )
            }
        }
        // "tail" = first bubble of a run from one sender on one day (gets the pointed corner)
        rows += MessageRow(msg, msg.senderId == myId, tail = newDay || prev?.senderId != msg.senderId, quote = quote)
    }
    return rows.asReversed()
}

/** WhatsApp-style conversation: own top bar, bubbles on wallpaper, input pinned above the keyboard. */
@Composable
internal fun ChatThreadScreen(
    conversation: Conversation,
    messages: List<ChatMessage>,
    myId: String,
    now: Long,
    draft: String,
    replyTo: ChatMessage?,
    unreadMarker: UnreadMarker?,
    quickReplies: List<StringResource>,
    canLoadOlder: Boolean,
    isLoadingOlder: Boolean,
    pendingPhoto: ByteArray?,
    images: Map<String, ImageLoad>,
    actions: ThreadActions,
) {
    val participantName = conversation.participant.name
    val labels = rememberChatLabels()
    val rows = remember(messages, myId, now, participantName, unreadMarker, labels) {
        buildRows(messages, myId, now, participantName, unreadMarker, labels)
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf<ChatMessage?>(null) }
    var viewing by remember { mutableStateOf<ByteArray?>(null) }
    val pickPhoto = rememberPhotoPicker(onPhoto = actions.onPhotoPicked, onError = actions.onPhotoError)

    ThreadScrolling(listState, rows, messages, myId, unreadMarker, canLoadOlder, actions.onLoadOlder)
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 2 } }
    val unseen = rememberUnseenCount(messages, myId, atBottom)

    Column(Modifier.fillMaxSize().background(WeColors.ChatWallpaper)) {
        ThreadTopBar(conversation, actions.onBack)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (rows.isEmpty()) {
                    item(key = "empty", contentType = "empty") { EmptyThreadHint(participantName) }
                }
                items(rows, key = { it.key }, contentType = { it::class.simpleName }) { row ->
                    when (row) {
                        is DayRow -> CenterChip(row.label)
                        is UnreadRow -> UnreadDivider(row.count)
                        is MessageRow -> MessageBubble(
                            row = row,
                            image = row.message.imageId?.let { images[it] },
                            onImageNeeded = { id -> actions.onLoadImage(conversation.id, id) },
                            onOpenImage = { viewing = it },
                            actions = actions,
                            onDeleteRequest = { msg -> if (msg.status == MessageStatus.Failed) actions.onDelete(msg) else confirmDelete = msg },
                            onQuoteClick = { id ->
                                val index = rows.indexOfFirst { it is MessageRow && it.message.id == id }
                                if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                            },
                        )
                    }
                }
                if (isLoadingOlder) {
                    item(key = "loading-older", contentType = "loading") {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), color = WeColors.Teal, strokeWidth = 2.dp)
                        }
                    }
                }
            }
            if (!atBottom) {
                JumpToBottom(unseen, Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                    scope.launch { listState.animateScrollToItem(0) }
                }
            }
        }
        if (draft.isEmpty() && replyTo == null && pendingPhoto == null) QuickReplies(quickReplies.map { stringResource(it) }, actions.onQuickReply)
        if (replyTo != null) {
            ReplyPreview(
                author = if (replyTo.senderId == myId) stringResource(Res.string.you) else participantName,
                text = replyTo.previewText(labels),
                onCancel = actions.onCancelReply,
            )
        }
        if (pendingPhoto != null) PendingPhoto(pendingPhoto, onRemove = actions.onClearPhoto)
        InputBar(
            draft = draft,
            hasPhoto = pendingPhoto != null,
            onDraftChange = actions.onDraftChange,
            onSend = actions.onSend,
            onPickPhoto = pickPhoto,
        )
    }

    viewing?.let { jpeg -> PhotoViewer(jpeg, onClose = { viewing = null }) }

    confirmDelete?.let { msg ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(Res.string.delete_message)) },
            text = { Text(stringResource(Res.string.it_will_be_deleted_for_everyone)) },
            confirmButton = {
                TextButton(onClick = { actions.onDelete(msg); confirmDelete = null }) { Text(stringResource(Res.string.delete), color = WeColors.RedFg) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/**
 * Scroll behaviour of the thread:
 * - a new message (or your own) scrolls to the bottom if you were already there;
 * - opening a chat with unread messages scrolls so the "unread" divider is near the top;
 * - reaching the top loads the next page of older messages.
 */
@Composable
private fun ThreadScrolling(
    listState: LazyListState,
    rows: List<ThreadRow>,
    messages: List<ChatMessage>,
    myId: String,
    marker: UnreadMarker?,
    canLoadOlder: Boolean,
    onLoadOlder: () -> Unit,
) {
    val last = messages.lastOrNull()
    val lastKey = last?.let { it.clientId ?: it.id }
    var seenKey by remember { mutableStateOf(lastKey) }
    LaunchedEffect(lastKey) {
        val previous = seenKey
        seenKey = lastKey
        // previous == null: first load of this chat, the list already starts at the bottom.
        if (previous != null && lastKey != previous && (last?.senderId == myId || listState.firstVisibleItemIndex <= 2)) {
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(marker?.messageId) {
        val index = rows.indexOfFirst { it is UnreadRow }
        if (index > 0) {
            listState.scrollToItem(index)
            // reverseLayout: a negative delta moves the divider up, showing the unread messages under it.
            listState.scrollBy(-listState.layoutInfo.viewportSize.height * 0.7f)
        }
    }

    val nearTop by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearTop, canLoadOlder) {
        if (nearTop && canLoadOlder) onLoadOlder()
    }
}

/** Messages from the other person that arrived while you were scrolled up. */
@Composable
private fun rememberUnseenCount(messages: List<ChatMessage>, myId: String, atBottom: Boolean): Int {
    var unseen by remember { mutableIntStateOf(0) }
    val last = messages.lastOrNull()
    val lastKey = last?.let { it.clientId ?: it.id }
    var counted by remember { mutableStateOf(lastKey) }
    LaunchedEffect(lastKey, atBottom) {
        if (atBottom) unseen = 0
        else if (lastKey != counted && last?.senderId != myId) unseen++
        counted = lastKey
    }
    return unseen
}

@Composable
private fun ThreadTopBar(conversation: Conversation, onBack: () -> Unit) {
    val p = conversation.participant
    Surface(color = WeColors.Accent, shadowElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back_to_chats), tint = Color.White)
            }
            Avatar(p, 40)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(p.role.name, p.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                    color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyThreadHint(name: String) {
    Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
        Text(
            stringResource(Res.string.say_hi_to_x, name.substringBefore(" ")), color = WeColors.ChatMeta, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(WeColors.Surface.copy(alpha = 0.85f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun CenterChip(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(
            label, color = WeColors.ChatMeta, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(WeColors.Surface.copy(alpha = 0.9f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun UnreadDivider(count: Int) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).background(WeColors.Surface.copy(alpha = 0.6f)).padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            pluralStringResource(Res.plurals.unread_messages, count, count),
            color = WeColors.ChatUnread, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    row: MessageRow,
    image: ImageLoad?,
    onImageNeeded: (String) -> Unit,
    onOpenImage: (ByteArray) -> Unit,
    actions: ThreadActions,
    onDeleteRequest: (ChatMessage) -> Unit,
    onQuoteClick: (String) -> Unit,
) {
    val msg = row.message
    val failed = msg.status == MessageStatus.Failed
    var menuOpen by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION") // LocalClipboard needs a platform ClipEntry; plain text is enough here.
    val clipboard = LocalClipboardManager.current
    val corner = 12.dp
    val shape = when {
        !row.tail -> RoundedCornerShape(corner)
        row.mine -> RoundedCornerShape(topStart = corner, topEnd = 2.dp, bottomEnd = corner, bottomStart = corner)
        else -> RoundedCornerShape(topStart = 2.dp, topEnd = corner, bottomEnd = corner, bottomStart = corner)
    }
    val canReply = !msg.deleted && msg.status != MessageStatus.Sending && !failed
    val canDelete = row.mine && !msg.deleted && msg.status != MessageStatus.Sending
    Row(
        Modifier.fillMaxWidth().padding(top = if (row.tail) 6.dp else 0.dp),
        horizontalArrangement = if (row.mine) Arrangement.End else Arrangement.Start,
    ) {
        Box {
            Surface(
                color = if (row.mine) WeColors.ChatBubbleMine else WeColors.ChatBubbleTheirs,
                shape = shape,
                shadowElevation = 1.dp,
                modifier = Modifier.widthIn(max = 300.dp).clip(shape).combinedClickable(
                    role = Role.Button,
                    onClickLabel = if (failed) stringResource(Res.string.retry_sending) else null,
                    onClick = { if (failed) actions.onRetry(msg) },
                    onLongClickLabel = stringResource(Res.string.message_options),
                    onLongClick = { if (!msg.deleted) menuOpen = true },
                ),
            ) {
                Column(Modifier.width(IntrinsicSize.Max).padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 4.dp)) {
                    row.quote?.let { QuoteBlock(it, onClick = { onQuoteClick(it.messageId) }) }
                    val imageId = msg.imageId
                    if (imageId != null && !msg.deleted) {
                        LaunchedEffect(imageId) { onImageNeeded(imageId) }
                        ChatPhoto(image, onOpen = onOpenImage, onRetry = { onImageNeeded(imageId) }, onLongPress = { menuOpen = true })
                    }
                    if (msg.deleted) {
                        Text("🚫 " + stringResource(Res.string.this_message_was_deleted), color = WeColors.ChatMeta, fontSize = 14.sp, fontStyle = FontStyle.Italic)
                    } else if (msg.text.isNotEmpty()) {
                        Text(msg.text, color = WeColors.Ink, fontSize = 15.sp, lineHeight = 20.sp)
                    }
                    Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        if (failed) {
                            Text(stringResource(Res.string.not_sent_tap_to_retry), color = WeColors.RedFg, fontSize = 11.sp)
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(ChatTime.clock(msg.sentAt), color = WeColors.ChatMeta, fontSize = 11.sp)
                        if (row.mine && !msg.deleted) {
                            Spacer(Modifier.width(3.dp))
                            StatusTick(msg.status, Modifier.size(15.dp))
                        }
                    }
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (canReply) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.reply)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null) },
                        onClick = { menuOpen = false; actions.onReply(msg) },
                    )
                }
                if (!msg.deleted && msg.text.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.copy)) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = { menuOpen = false; clipboard.setText(AnnotatedString(msg.text)); actions.onCopied() },
                    )
                }
                if (canDelete) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.delete), color = WeColors.RedFg) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = WeColors.RedFg) },
                        onClick = { menuOpen = false; onDeleteRequest(msg) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuoteBlock(quote: Quote, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.05f))
            .clickable(onClickLabel = stringResource(Res.string.show_original_message), role = Role.Button, onClick = onClick)
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(if (quote.mine) WeColors.Teal else WeColors.Navy))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            if (quote.author.isNotEmpty()) {
                Text(quote.author, color = if (quote.mine) WeColors.Teal else WeColors.Navy, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(quote.text, color = WeColors.ChatMeta, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun JumpToBottom(unseen: Int, modifier: Modifier, onClick: () -> Unit) {
    BadgedBox(
        modifier = modifier,
        badge = { if (unseen > 0) Badge(containerColor = WeColors.ChatUnread) { Text(if (unseen > 99) "99+" else "$unseen") } },
    ) {
        SmallFloatingActionButton(onClick = onClick, containerColor = WeColors.Surface, contentColor = WeColors.Navy, shape = CircleShape) {
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(Res.string.scroll_to_newest_message))
        }
    }
}

@Composable
private fun QuickReplies(replies: List<String>, onPick: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    ) {
        items(replies, key = { it }) { text ->
            Text(
                text, color = WeColors.Navy, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(WeColors.Surface)
                    .border(1.dp, WeColors.Border, RoundedCornerShape(16.dp))
                    .clickable(onClickLabel = stringResource(Res.string.send_x, text), role = Role.Button) { onPick(text) }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun ReplyPreview(author: String, text: String, onCancel: () -> Unit) {
    Surface(color = WeColors.Surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp)) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(WeColors.Teal))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(stringResource(Res.string.replying_to_x, author), color = WeColors.Teal, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(text, color = WeColors.ChatMeta, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.cancel_reply), tint = WeColors.ChatMeta) }
        }
    }
}

@Composable
private fun InputBar(
    draft: String,
    hasPhoto: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onPickPhoto: (PhotoSource) -> Unit,
) {
    val canSend = draft.isNotBlank() || hasPhoto
    var attachOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().imePadding().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Surface(color = WeColors.Surface, shape = RoundedCornerShape(24.dp), shadowElevation = 1.dp, modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (draft.isEmpty()) Text(if (hasPhoto) stringResource(Res.string.add_a_caption) else stringResource(Res.string.message), color = WeColors.ChatMeta, fontSize = 16.sp)
                    BasicTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        textStyle = TextStyle(color = WeColors.Ink, fontSize = 16.sp),
                        cursorBrush = SolidColor(WeColors.Teal),
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box {
                    IconButton(onClick = { attachOpen = true }) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = stringResource(Res.string.send_a_photo), tint = WeColors.ChatMeta)
                    }
                    DropdownMenu(expanded = attachOpen, onDismissRequest = { attachOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.take_photo)) },
                            leadingIcon = { Icon(Icons.Filled.PhotoCamera, contentDescription = null) },
                            onClick = { attachOpen = false; onPickPhoto(PhotoSource.Camera) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.choose_from_gallery)) },
                            leadingIcon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null) },
                            onClick = { attachOpen = false; onPickPhoto(PhotoSource.Gallery) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        IconButton(
            onClick = onSend,
            enabled = canSend,
            modifier = Modifier.size(48.dp).clip(CircleShape).background(if (canSend) WeColors.Accent else WeColors.Muted),
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(Res.string.send), tint = Color.White)
        }
    }
}

/** Decodes JPEG bytes off the main thread. Null while decoding or if the bytes aren't an image. */
@OptIn(ExperimentalResourceApi::class)
@Composable
internal fun rememberDecodedImage(jpeg: ByteArray): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(null, jpeg) {
        value = withContext(Dispatchers.Default) { runCatching { jpeg.decodeToImageBitmap() }.getOrNull() }
    }
    return bitmap
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatPhoto(image: ImageLoad?, onOpen: (ByteArray) -> Unit, onRetry: () -> Unit, onLongPress: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val frame = Modifier.padding(bottom = 4.dp).width(240.dp).clip(shape)
    when (image) {
        is ImageLoad.Ready -> {
            val bitmap = rememberDecodedImage(image.jpeg)
            if (bitmap == null) {
                PhotoPlaceholder(frame) { CircularProgressIndicator(Modifier.size(24.dp), color = WeColors.Teal, strokeWidth = 2.dp) }
            } else {
                val ratio = (bitmap.width.toFloat() / bitmap.height).coerceIn(0.6f, 1.8f)
                Image(
                    bitmap = bitmap,
                    contentDescription = stringResource(Res.string.photo_tap_to_open),
                    contentScale = ContentScale.Crop,
                    modifier = frame.aspectRatio(ratio).combinedClickable(
                        role = Role.Button,
                        onClickLabel = stringResource(Res.string.open_photo),
                        onClick = { onOpen(image.jpeg) },
                        onLongClickLabel = stringResource(Res.string.message_options),
                        onLongClick = onLongPress,
                    ),
                )
            }
        }
        ImageLoad.Failed -> PhotoPlaceholder(frame.clickable(onClickLabel = stringResource(Res.string.load_photo_again), role = Role.Button, onClick = onRetry)) {
            Text(stringResource(Res.string.photo_didn_t_load_tap_to), color = WeColors.ChatMeta, fontSize = 13.sp)
        }
        else -> PhotoPlaceholder(frame) { CircularProgressIndicator(Modifier.size(24.dp), color = WeColors.Teal, strokeWidth = 2.dp) }
    }
}

@Composable
private fun PhotoPlaceholder(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.height(180.dp).background(Color.Black.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun PendingPhoto(jpeg: ByteArray, onRemove: () -> Unit) {
    val bitmap = rememberDecodedImage(jpeg)
    Surface(color = WeColors.Surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp)) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.06f))) {
                if (bitmap != null) Image(bitmap, contentDescription = stringResource(Res.string.photo_to_send), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(stringResource(Res.string.photo_ready_to_send), color = WeColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(Res.string.add_a_caption_or_tap_send), color = WeColors.ChatMeta, fontSize = 12.sp)
            }
            IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.remove_photo), tint = WeColors.ChatMeta) }
        }
    }
}

/** Full-screen photo; tap anywhere or the X to close. */
@Composable
private fun PhotoViewer(jpeg: ByteArray, onClose: () -> Unit) {
    val bitmap = rememberDecodedImage(jpeg)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = stringResource(Res.string.close_photo), onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(bitmap, contentDescription = stringResource(Res.string.photo), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                CircularProgressIndicator(color = Color.White)
            }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.close_photo), tint = Color.White)
            }
        }
    }
}
