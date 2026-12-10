package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.remember
import androidx.compose.runtime.Immutable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.ChatRole
import fi.metropolia.facilitymanagement.data.ChatUser
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.MessageStatus
import fi.metropolia.facilitymanagement.data.localOffsetMillis

/** Chat time labels in the device's time zone. Pure: `now` is passed in, never read here. */
/** Chat words that are built outside composition (row lists, previews). English defaults keep tests simple. */
@Immutable
internal data class ChatLabels(
    val today: String = "Today",
    val yesterday: String = "Yesterday",
    val you: String = "You",
    val photo: String = "Photo",
    val deleted: String = "This message was deleted",
    val originalMessage: String = "Original message",
    val dates: DateLabels = DateLabels(),
)

@Composable
internal fun rememberChatLabels(): ChatLabels {
    val today = stringResource(Res.string.today)
    val yesterday = stringResource(Res.string.yesterday)
    val you = stringResource(Res.string.you)
    val photo = stringResource(Res.string.photo)
    val deleted = stringResource(Res.string.this_message_was_deleted)
    val original = stringResource(Res.string.original_message)
    val dates = rememberDateLabels()
    return remember(today, yesterday, you, photo, deleted, original, dates) { ChatLabels(today, yesterday, you, photo, deleted, original, dates) }
}

internal object ChatTime {
    private const val DAY = 86_400_000L
    private fun local(millis: Long) = millis + localOffsetMillis(millis)
    private fun day(millis: Long) = local(millis).floorDiv(DAY)
    private fun Int.pad() = toString().padStart(2, '0')

    /** "14:05" */
    fun clock(millis: Long): String {
        val minutes = local(millis).mod(DAY) / 60_000
        return "${(minutes / 60).toInt().pad()}:${(minutes % 60).toInt().pad()}"
    }

    /** Date chip in a thread: "Today", "Yesterday" or "Mon, Nov 24". */
    fun dayLabel(millis: Long, now: Long, labels: ChatLabels = ChatLabels()): String = when (day(now) - day(millis)) {
        0L -> labels.today
        1L -> labels.yesterday
        else -> labels.dates.shortLabel(Dates.isoOf(day(millis)))
    }

    /** Chat list: time today, "Yesterday", weekday this week, else 24.11.2026. */
    fun listLabel(millis: Long, now: Long, labels: ChatLabels = ChatLabels()): String {
        val diff = day(now) - day(millis)
        val d = Dates.fromEpochDay(day(millis))
        return when {
            diff == 0L -> clock(millis)
            diff == 1L -> labels.yesterday
            diff in 2L..6L -> labels.dates.weekday(d.iso)
            else -> "${d.day}.${d.month}.${d.year}"
        }
    }

    fun sameDay(a: Long, b: Long) = day(a) == day(b)
}

internal fun roleColor(role: ChatRole) = when (role) {
    ChatRole.Manager -> WeColors.Navy
    ChatRole.Supervisor -> WeColors.PurpleFg
    ChatRole.Worker -> WeColors.Teal
}

@Composable
internal fun Avatar(user: ChatUser, sizeDp: Int) {
    val initials = user.name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape).background(roleColor(user.role)),
        contentAlignment = Alignment.Center
    ) {
        Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (sizeDp * 0.36f).sp)
    }
}

@Composable
internal fun RoleChip(role: ChatRole) {
    val color = roleColor(role)
    Text(
        role.name, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
internal fun StatusTick(status: MessageStatus, modifier: Modifier = Modifier) {
    when (status) {
        MessageStatus.Sending -> Icon(Icons.Outlined.Schedule, contentDescription = stringResource(Res.string.sending), tint = WeColors.ChatMeta, modifier = modifier)
        MessageStatus.Sent -> Icon(Icons.Filled.Done, contentDescription = stringResource(Res.string.sent), tint = WeColors.ChatMeta, modifier = modifier)
        MessageStatus.Delivered -> Icon(Icons.Filled.DoneAll, contentDescription = stringResource(Res.string.delivered), tint = WeColors.ChatMeta, modifier = modifier)
        MessageStatus.Read -> Icon(Icons.Filled.DoneAll, contentDescription = stringResource(Res.string.read), tint = WeColors.ChatReadTick, modifier = modifier)
        MessageStatus.Failed -> Icon(Icons.Filled.ErrorOutline, contentDescription = stringResource(Res.string.not_sent), tint = WeColors.RedFg, modifier = modifier)
    }
}

/** One person in a list (New chat screen and the "Contacts" part of chat search). */
@Composable
internal fun ContactRow(user: ChatUser, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(WeColors.Surface)
            .clickable(onClickLabel = stringResource(Res.string.chat_with_x, user.name), role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(user, 44)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(user.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (user.subtitle.isNotBlank()) Text(user.subtitle, color = WeColors.ChatMeta, fontSize = 13.sp)
        }
        RoleChip(user.role)
    }
}

@Composable
internal fun ChatSectionHeader(text: String) {
    Text(
        text.uppercase(), color = WeColors.Teal, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp)
    )
}
