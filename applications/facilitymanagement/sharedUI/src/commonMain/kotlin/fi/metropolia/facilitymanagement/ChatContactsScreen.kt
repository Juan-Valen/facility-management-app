package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.ChatRole
import fi.metropolia.facilitymanagement.data.ChatUser

/** "New chat": everyone the server lets you message, grouped by role, with its own search. */
@Composable
internal fun ChatContactsScreen(
    contacts: List<ChatUser>,
    totalContacts: Int,
    query: String,
    onQueryChange: (String) -> Unit,
    onPick: (ChatUser) -> Unit,
    onBack: () -> Unit,
) {
    val grouped = remember(contacts) { contacts.groupBy { it.role } }
    LazyColumn(Modifier.fillMaxSize().background(WeColors.Surface)) {
        item(key = "top", contentType = "top") {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back_to_chats), tint = WeColors.Ink)
                }
                Column {
                    Text(stringResource(Res.string.new_chat), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(stringResource(Res.string.x_contacts, totalContacts), color = WeColors.ChatMeta, fontSize = 12.sp)
                }
            }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                SearchBar<Nothing>(query = query, onQueryChange = onQueryChange, placeholder = stringResource(Res.string.search_name_role_or_area))
            }
        }
        if (contacts.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                EmptyState(if (query.isBlank()) stringResource(Res.string.no_contacts_available) else stringResource(Res.string.no_one_matches_x, query))
            }
        }
        ChatRole.entries.forEach { role ->
            val people = grouped[role].orEmpty()
            if (people.isNotEmpty()) {
                item(key = "h-${role.name}", contentType = "header") { ChatSectionHeader("${role.name}s") }
                items(people, key = { it.id }, contentType = { "contact" }) { user ->
                    ContactRow(user, onClick = { onPick(user) })
                }
            }
        }
    }
}
