package fi.metropolia.facilitymanagement

import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Box
import fi.metropolia.facilitymanagement.data.UserSummary
import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.AreaTask
import fi.metropolia.facilitymanagement.data.Dates

/** Today's checklist of one area: tick tasks, add photo proof; managers add/remove tasks. */
@Composable
internal fun ChecklistScreen(vm: ChecklistViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsState()
    var photoFor by remember { mutableStateOf<AreaTask?>(null) }
    // "Report a problem" dialog: open, its photo (optional).
    var reporting by remember { mutableStateOf(false) }
    var reportPhoto by remember { mutableStateOf<ByteArray?>(null) }
    var removing by remember { mutableStateOf<AreaTask?>(null) }
    var renaming by remember { mutableStateOf<AreaTask?>(null) }
    val pickPhoto = rememberPhotoPicker(
        onPhoto = { jpeg ->
            if (reporting) reportPhoto = jpeg else photoFor?.let { vm.attachPhoto(it, jpeg) }
            photoFor = null
        },
        onError = { AppGraph.messages.show(it); photoFor = null },
    )

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = ScreenSpacing) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back_to_areas), tint = WeColors.Ink) }
                Column(Modifier.weight(1f)) {
                    Text(state.areaName, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
                    if (state.date.isNotEmpty()) Text(stringResource(Res.string.checklist_x, localShortLabel(state.date)), color = WeColors.Muted, fontSize = 13.sp)
                }
            }
        }
        item(key = "progress") {
            WeCard {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(state.progressText?.asString() ?: stringResource(Res.string.loading), color = WeColors.Ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text("${state.percent} %", color = WeColors.Navy, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.percent / 100f }, color = WeColors.Teal, trackColor = WeColors.Border,
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                    )
                }
            }
        }
        state.error?.let { msg ->
            item(key = "error") {
                Column {
                    Text(msg.asString(), color = WeColors.RedFg)
                    TextButton(onClick = vm::refresh, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.try_again)) }
                }
            }
        }
        if (state.isLoading && state.checklist == null) item(key = "loading") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(color = WeColors.Teal) }
        }
        items(state.tasks, key = { it.id }) { task ->
            TaskRow(
                task = task,
                busy = task.id in state.busyTaskIds,
                canEdit = state.canEdit,
                staff = state.staff,
                onAssign = { vm.assign(task, it) },
                onToggle = { vm.toggle(task) },
                onPhoto = { photoFor = task; pickPhoto(PhotoSource.Camera) },
                onViewPhoto = { vm.viewPhoto(task) },
                onRemove = { removing = task },
                onRename = { renaming = task },
                onMove = { up -> vm.moveTask(task, up) },
            )
        }
        if (state.checklist != null) item(key = "problems") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.problems_x, state.openReports.size), color = WeColors.Ink, fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                state.openReports.forEach { r ->
                    WeCard {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.description, color = WeColors.Ink, fontSize = 14.sp)
                                Text("${r.reportedBy} • ${Dates.localTime(r.createdAt)}", color = WeColors.Muted, fontSize = 12.sp)
                            }
                            r.photoId?.let { id ->
                                IconButton(onClick = { vm.viewPhoto(id) }) {
                                    Icon(Icons.Outlined.Image, contentDescription = stringResource(Res.string.view_photo_of_x, r.description), tint = WeColors.Teal)
                                }
                            }
                            if (state.canEdit) TextButton(onClick = { vm.resolveReport(r) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(Res.string.resolve), color = WeColors.Primary)
                            }
                        }
                    }
                }
                OutlinedButton(onClick = { reporting = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(Res.string.report_a_problem))
                }
            }
        }
        if (state.canEdit && state.checklist != null) item(key = "add") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.newTaskTitle, onValueChange = vm::onNewTaskTitleChange, singleLine = true,
                    label = { Text(stringResource(Res.string.new_task)) }, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = vm::addTask, enabled = state.newTaskTitle.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.add)) }
            }
        }
    }

    if (reporting) {
        var description by remember { mutableStateOf("") }
        val close = { reporting = false; reportPhoto = null }
        AlertDialog(
            onDismissRequest = { if (!state.sendingReport) close() },
            title = { Text(stringResource(Res.string.report_a_problem)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = description, onValueChange = { description = it.take(1000) }, minLines = 3,
                        label = { Text(stringResource(Res.string.what_s_wrong)) }, modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { pickPhoto(PhotoSource.Camera) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (reportPhoto == null) Res.string.add_photo else Res.string.photo_added_retake), color = WeColors.Primary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.reportProblem(description, reportPhoto, onSent = close) }, enabled = description.isNotBlank() && !state.sendingReport) {
                    Text(stringResource(if (state.sendingReport) Res.string.saving else Res.string.send))
                }
            },
            dismissButton = { TextButton(onClick = close, enabled = !state.sendingReport) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    renaming?.let { task ->
        var title by remember(task.id) { mutableStateOf(task.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(Res.string.rename_task)) },
            text = { OutlinedTextField(value = title, onValueChange = { title = it.take(200) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = { vm.renameTask(task, title); renaming = null }, enabled = title.isNotBlank()) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    removing?.let { task ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(Res.string.remove_task)) },
            text = { Text(stringResource(Res.string.remove_task_message_x, task.title)) },
            confirmButton = { TextButton(onClick = { vm.removeTask(task); removing = null }) { Text(stringResource(Res.string.remove), color = WeColors.RedFg) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    state.viewingPhoto?.let { jpeg ->
        AlertDialog(
            onDismissRequest = vm::closePhoto,
            confirmButton = { TextButton(onClick = vm::closePhoto) { Text(stringResource(Res.string.close)) } },
            text = {
                val bitmap = rememberDecodedImage(jpeg)
                if (bitmap == null) CircularProgressIndicator(color = WeColors.Teal)
                else Image(bitmap, contentDescription = stringResource(Res.string.photo_proof), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
            },
        )
    }
}

@Composable
private fun TaskRow(
    task: AreaTask,
    busy: Boolean,
    canEdit: Boolean,
    staff: List<UserSummary>,
    onAssign: (UserSummary?) -> Unit,
    onToggle: () -> Unit,
    onPhoto: () -> Unit,
    onViewPhoto: () -> Unit,
    onRemove: () -> Unit,
    onRename: () -> Unit = {},
    onMove: (up: Boolean) -> Unit = {},
) {
    val doneState = when {
        !task.done -> stringResource(Res.string.state_not_done)
        task.doneBy != null -> stringResource(Res.string.state_done_by_x, task.doneBy.orEmpty())
        else -> stringResource(Res.string.state_done)
    }
    WeCard {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp)
                    .toggleable(value = task.done, enabled = !busy, role = Role.Checkbox, onValueChange = { onToggle() })
                    .semantics { stateDescription = doneState },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = task.done, onCheckedChange = null, enabled = !busy)
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(
                        task.title, color = if (task.done) WeColors.Muted else WeColors.Ink, fontSize = 15.sp,
                        textDecoration = if (task.done) TextDecoration.LineThrough else null,
                    )
                    if (task.done && task.doneBy != null) {
                        Text("${task.doneBy}${task.doneAt?.let { " • ${Dates.localTime(it)}" } ?: ""}", color = WeColors.Muted, fontSize = 12.sp)
                    }
                    task.note?.let { Text(it, color = WeColors.Muted, fontSize = 12.sp) }
                    task.assignedToName?.let { Text(stringResource(Res.string.assigned_to_x, it), color = WeColors.BlueFg, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
                }
            }
            if (canEdit) Box {
                var open by remember { mutableStateOf(false) }
                IconButton(onClick = { open = true }, enabled = !busy) {
                    Icon(Icons.Outlined.PersonAdd, contentDescription = stringResource(Res.string.assign_x, task.title), tint = WeColors.Muted)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text(stringResource(Res.string.nobody)) }, onClick = { open = false; onAssign(null) })
                    staff.filter { it.role in TeamRoles.active }.forEach { person ->
                        DropdownMenuItem(text = { Text("${person.name} · ${person.role}") }, onClick = { open = false; onAssign(person) })
                    }
                }
            }
            if (task.photoId != null) {
                IconButton(onClick = onViewPhoto) { Icon(Icons.Outlined.Image, contentDescription = stringResource(Res.string.view_photo_proof_for_x, task.title), tint = WeColors.Teal) }
            } else {
                IconButton(onClick = onPhoto, enabled = !busy) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = stringResource(Res.string.add_photo_proof_for_x, task.title), tint = WeColors.Muted)
                }
            }
            if (canEdit) Box {
                var open by remember { mutableStateOf(false) }
                IconButton(onClick = { open = true }, enabled = !busy) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(Res.string.more_for_x, task.title), tint = WeColors.Muted)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text(stringResource(Res.string.rename)) }, onClick = { open = false; onRename() })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.move_up)) }, onClick = { open = false; onMove(true) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.move_down)) }, onClick = { open = false; onMove(false) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.remove), color = WeColors.RedFg) }, onClick = { open = false; onRemove() })
                }
            }
        }
    }
}
