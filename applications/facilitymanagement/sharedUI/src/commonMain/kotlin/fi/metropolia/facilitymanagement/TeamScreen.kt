package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.UserSummary

private fun roleTint(role: String): Color = when (role) {
    TeamRoles.Manager -> WeColors.Navy
    TeamRoles.Supervisor -> WeColors.PurpleFg
    TeamRoles.Worker -> WeColors.Teal
    else -> WeColors.Muted
}

@Composable
private fun roleDescription(role: String): String = when (role) {
    TeamRoles.Manager -> stringResource(Res.string.role_manager_desc)
    TeamRoles.Supervisor -> stringResource(Res.string.role_supervisor_desc)
    TeamRoles.Worker -> stringResource(Res.string.role_worker_desc)
    else -> stringResource(Res.string.deactivate_desc)
}

@Composable
private fun TeamFilter.label(): String = when (this) {
    TeamFilter.All -> stringResource(Res.string.team_filter_all)
    TeamFilter.Managers -> stringResource(Res.string.team_filter_managers)
    TeamFilter.Supervisors -> stringResource(Res.string.chat_filter_supervisors)
    TeamFilter.Workers -> stringResource(Res.string.chat_filter_workers)
    TeamFilter.Inactive -> stringResource(Res.string.team_filter_inactive)
}

@Composable
internal fun TeamScreen(vm: TeamViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsState()
    LaunchedEffect(Unit) { vm.load() }
    var editing by remember { mutableStateOf<UserSummary?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = ScreenSpacing) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back), tint = WeColors.Ink) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.team), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
                    Text(stringResource(Res.string.x_people_with_access, state.count(TeamFilter.All)), color = WeColors.Muted, fontSize = 13.sp)
                }
                if (state.isLoading) CircularProgressIndicator(color = WeColors.Teal, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            }
        }
        state.error?.let { err ->
            item(key = "error") { Text(err.asString(), color = WeColors.RedFg) }
        }
        if (state.requests.isNotEmpty()) item(key = "requests") {
            WeCard {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(Res.string.access_requests_x, state.requests.size), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        modifier = Modifier.semantics { heading() })
                    Text(stringResource(Res.string.access_requests_hint), color = WeColors.Muted, fontSize = 12.sp)
                    state.requests.forEach { person ->
                        Spacer(Modifier.size(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PersonAvatar(person.name, person.role)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(person.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text(person.email, color = WeColors.Muted, fontSize = 12.sp)
                            }
                        }
                        Row(Modifier.padding(start = 50.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.approve(person) }, enabled = state.savingId == null,
                                colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(Res.string.approve)) }
                            TextButton(onClick = { editing = person }, enabled = state.savingId == null, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(Res.string.choose_role))
                            }
                            TextButton(onClick = { vm.decline(person) }, enabled = state.savingId == null, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(Res.string.decline), color = WeColors.RedFg)
                            }
                        }
                    }
                }
            }
        }
        item(key = "search") {
            OutlinedTextField(
                value = state.query, onValueChange = vm::setQuery, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text(stringResource(Res.string.search_name_or_email)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                items(TeamFilter.entries, key = { it.name }) { f ->
                    FilterChip(
                        selected = state.filter == f, onClick = { vm.setFilter(f) },
                        label = { Text("${f.label()} ${state.count(f)}", fontSize = 13.sp) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = WeColors.SoftBlue, selectedLabelColor = WeColors.Navy),
                    )
                }
            }
        }
        if (state.shown.isEmpty() && !state.isLoading) item(key = "empty") {
            Text(stringResource(Res.string.no_one_matches), color = WeColors.Muted, modifier = Modifier.padding(8.dp))
        }
        items(state.shown, key = { "p" + it.id }) { person ->
            val me = person.id == state.myId
            val editable = state.canEdit(person)
            WeCard(onClick = if (editable) ({ editing = person }) else null) {
                Row(Modifier.fillMaxWidth().padding(14.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    PersonAvatar(person.name, person.role)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (me) "${person.name} (${stringResource(Res.string.you)})" else person.name,
                            color = if (person.role == TeamRoles.Inactive) WeColors.Muted else WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        if (person.email.isNotBlank()) Text(person.email, color = WeColors.Muted, fontSize = 12.sp)
                    }
                    if (state.savingId == person.id) CircularProgressIndicator(color = WeColors.Teal, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    else StatusChip(person.role, roleTint(person.role).copy(alpha = 0.12f), roleTint(person.role))
                }
            }
        }
        if (state.changes.isNotEmpty()) item(key = "audit") {
            WeCard {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(Res.string.recent_changes), color = WeColors.Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        modifier = Modifier.semantics { heading() })
                    state.changes.take(10).forEachIndexed { i, ch ->
                        if (i > 0) HorizontalDivider(color = WeColors.Border, modifier = Modifier.padding(vertical = 6.dp)) else Spacer(Modifier.size(6.dp))
                        Text(stringResource(Res.string.role_change_x, ch.userName, ch.oldRole, ch.newRole), color = WeColors.Ink, fontSize = 14.sp)
                        Text(stringResource(Res.string.by_x_x, ch.changedBy, Dates.localDateTime(ch.changedAt)), color = WeColors.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    editing?.let { person ->
        RoleDialog(person, state, onDismiss = { editing = null }, onSave = { role -> vm.setRole(person, role); editing = null })
    }
}

/** Pick a role with what it allows spelled out (GitHub-style); powerful changes ask for a second look. */
@Composable
private fun RoleDialog(person: UserSummary, state: TeamUiState, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var choice by remember(person.id) { mutableStateOf(if (person.role in TeamRoles.active) person.role else TeamRoles.Worker) }
    val options = TeamRoles.active + TeamRoles.Inactive
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.change_access_for_x, person.name)) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { role ->
                    val allowed = role == person.role || state.canChange(person, role)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .selectable(selected = choice == role, enabled = allowed, role = Role.RadioButton, onClick = { choice = role })
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == role, onClick = null, enabled = allowed)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            val name = if (role == TeamRoles.Inactive) stringResource(Res.string.deactivate) else role
                            Text(name, color = if (!allowed) WeColors.Muted else if (role == TeamRoles.Inactive) WeColors.RedFg else WeColors.Ink,
                                fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(if (allowed) roleDescription(role) else stringResource(Res.string.only_a_manager_can), color = WeColors.Muted, fontSize = 12.sp)
                        }
                    }
                }
                when {
                    choice == person.role -> {}
                    choice == TeamRoles.Manager -> Warning(stringResource(Res.string.manager_warning))
                    choice == TeamRoles.Inactive -> Warning(stringResource(Res.string.deactivate_warning_x, person.name))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(choice) }, enabled = choice != person.role) {
                Text(stringResource(Res.string.save), color = if (choice == TeamRoles.Inactive) WeColors.RedFg else WeColors.Primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun Warning(text: String) = Text(
    text, color = WeColors.RedFg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).background(WeColors.RedBg).padding(10.dp),
)

@Composable
private fun PersonAvatar(name: String, role: String) {
    val initials = name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    Box(Modifier.size(40.dp).clip(CircleShape).background(roleTint(role)), contentAlignment = Alignment.Center) {
        Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
