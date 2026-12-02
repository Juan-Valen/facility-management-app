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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.ChatMessage
import fi.metropolia.facilitymanagement.data.Conversation
import fi.metropolia.facilitymanagement.data.MessageStatus

private sealed interface ThreadRow { val key: String }
private data class DayRow(val label: String, override val key: String) : ThreadRow
private data class MessageRow(val message: ChatMessage, val mine: Boolean, val tail: Boolean) : ThreadRow {
    // clientId keeps the key stable when the optimistic copy is replaced by the server copy.
    override val key: String get() = message.clientId ?: message.id
}

/** Chronological rows with day chips, reversed for a bottom-anchored (reverseLayout) list. */
private fun buildRows(messages: List<ChatMessage>, myId: String, now: Long): List<ThreadRow> {
    val rows = ArrayList<ThreadRow>(messages.size + 4)
    messages.forEachIndexed { i, msg ->
        val prev = messages.getOrNull(i - 1)
        val newDay = prev == null || !ChatTime.sameDay(prev.sentAt, msg.sentAt)
        if (newDay) rows += DayRow(ChatTime.dayLabel(msg.sentAt, now), "day-${msg.sentAt}")
        // "tail" = first bubble of a run from one sender on one day (gets the pointed corner)
        rows += MessageRow(msg, msg.senderId == myId, tail = newDay || prev?.senderId != msg.senderId)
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
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onRetry: (ChatMessage) -> Unit,
    onBack: () -> Unit,
) {
    val rows = remember(messages, myId, now) { buildRows(messages, myId, now) }
    val listState = rememberLazyListState()

    // Stay pinned to the newest message when one arrives, unless the user scrolled up to read.
    LaunchedEffect(messages.size) {
        if (listState.firstVisibleItemIndex <= 2) listState.animateScrollToItem(0)
    }

    Column(Modifier.fillMaxSize().background(WeColors.ChatWallpaper)) {
        ThreadTopBar(conversation, onBack)
        LazyColumn(
            state = listState,
            reverseLayout = true,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (rows.isEmpty()) {
                item(key = "empty", contentType = "empty") { EmptyThreadHint(conversation.participant.name) }
            }
            items(rows, key = { it.key }, contentType = { if (it is DayRow) "day" else "message" }) { row ->
                when (row) {
                    is DayRow -> DayChip(row.label)
                    is MessageRow -> MessageBubble(row, onRetry = { onRetry(row.message) })
                }
            }
        }
        InputBar(draft = draft, onDraftChange = onDraftChange, onSend = onSend)
    }
}

@Composable
private fun ThreadTopBar(conversation: Conversation, onBack: () -> Unit) {
    val p = conversation.participant
    Surface(color = WeColors.Navy, shadowElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to chats", tint = Color.White)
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
            "Say hi to ${name.substringBefore(" ")} 👋", color = WeColors.ChatMeta, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.8f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun DayChip(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(
            label, color = WeColors.ChatMeta, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.9f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MessageBubble(row: MessageRow, onRetry: () -> Unit) {
    val msg = row.message
    val failed = msg.status == MessageStatus.Failed
    val corner = 12.dp
    val shape = when {
        !row.tail -> RoundedCornerShape(corner)
        row.mine -> RoundedCornerShape(topStart = corner, topEnd = 2.dp, bottomEnd = corner, bottomStart = corner)
        else -> RoundedCornerShape(topStart = 2.dp, topEnd = corner, bottomEnd = corner, bottomStart = corner)
    }
    Row(
        Modifier.fillMaxWidth().padding(top = if (row.tail) 6.dp else 0.dp),
        horizontalArrangement = if (row.mine) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            color = if (row.mine) WeColors.ChatBubbleMine else WeColors.ChatBubbleTheirs,
            shape = shape,
            shadowElevation = 1.dp,
            modifier = Modifier.widthIn(max = 300.dp).then(
                if (failed) Modifier.clickable(onClickLabel = "Retry sending", role = Role.Button, onClick = onRetry) else Modifier
            ),
        ) {
            Column(Modifier.padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 4.dp)) {
                Text(msg.text, color = WeColors.Ink, fontSize = 15.sp, lineHeight = 20.sp)
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    if (failed) {
                        Text("Not sent · Tap to retry", color = WeColors.RedFg, fontSize = 11.sp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(ChatTime.clock(msg.sentAt), color = WeColors.ChatMeta, fontSize = 11.sp)
                    if (row.mine) {
                        Spacer(Modifier.width(3.dp))
                        StatusTick(msg.status, Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun InputBar(draft: String, onDraftChange: (String) -> Unit, onSend: () -> Unit) {
    val canSend = draft.isNotBlank()
    Row(
        Modifier.fillMaxWidth().imePadding().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Surface(color = Color.White, shape = RoundedCornerShape(24.dp), shadowElevation = 1.dp, modifier = Modifier.weight(1f)) {
            Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text("Message", color = WeColors.ChatMeta, fontSize = 16.sp)
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    textStyle = TextStyle(color = WeColors.Ink, fontSize = 16.sp),
                    cursorBrush = SolidColor(WeColors.Teal),
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        IconButton(
            onClick = onSend,
            enabled = canSend,
            modifier = Modifier.size(48.dp).clip(CircleShape).background(if (canSend) WeColors.Navy else WeColors.Muted),
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
        }
    }
}
