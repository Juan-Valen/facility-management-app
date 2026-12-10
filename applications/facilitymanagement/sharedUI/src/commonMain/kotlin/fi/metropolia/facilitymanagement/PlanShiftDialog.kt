package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.ShiftType

/** Managers: plan a shift on the selected day (who, what, when, where). */
@Composable
internal fun PlanShiftDialog(state: ShiftsUiState, form: PlanShiftForm, vm: ShiftsViewModel) {
    AlertDialog(
        onDismissRequest = { if (!form.saving) vm.closePlanForm() },
        title = { Text(stringResource(if (form.editingId == null) Res.string.plan_shift_x else Res.string.edit_shift_x, localShortLabel(form.date))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = form.title, onValueChange = { v -> vm.updatePlanForm { it.copy(title = v.take(100)) } },
                    label = { Text(stringResource(Res.string.title)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Picker(
                    label = stringResource(Res.string.employee),
                    selected = state.staff.firstOrNull { it.id == form.employeeId }?.name,
                    options = state.staff.map { it.id to "${it.name} (${it.role})" },
                    onPick = { id -> vm.updatePlanForm { it.copy(employeeId = id) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShiftType.entries.forEach { type ->
                        FilterChip(
                            selected = form.type == type, onClick = { vm.updatePlanForm { it.copy(type = type) } },
                            label = {
                                val name = when (type) {
                                    ShiftType.Normal -> Res.string.normal
                                    ShiftType.Training -> Res.string.training
                                    ShiftType.Hazardous -> Res.string.hazardous
                                }
                                Text(stringResource(name), fontSize = 13.sp)
                            }, modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = form.startTime, onValueChange = { v -> vm.updatePlanForm { it.copy(startTime = v.take(5)) } },
                        label = { Text(stringResource(Res.string.start)) }, placeholder = { Text("08:00") }, singleLine = true,
                        isError = !form.timesValid, modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = form.endTime, onValueChange = { v -> vm.updatePlanForm { it.copy(endTime = v.take(5)) } },
                        label = { Text(stringResource(Res.string.end)) }, placeholder = { Text("16:00") }, singleLine = true,
                        isError = !form.timesValid, modifier = Modifier.weight(1f),
                    )
                }
                if (!form.timesValid) Text(stringResource(Res.string.times_as_hh_mm_end_after), color = WeColors.RedFg, fontSize = 12.sp)
                Picker(
                    label = stringResource(Res.string.area_optional),
                    selected = state.areas.firstOrNull { it.id == form.areaId }?.name,
                    options = listOf<Pair<String?, String>>(null to stringResource(Res.string.no_area)) + state.areas.map { it.id to it.name },
                    onPick = { id -> vm.updatePlanForm { it.copy(areaId = id) } },
                )
                if (form.editingId == null) Picker(
                    label = stringResource(Res.string.repeat),
                    selected = if (form.repeatWeeks == 0) stringResource(Res.string.does_not_repeat) else pluralStringResource(Res.plurals.weekly_x_more_weeks, form.repeatWeeks, form.repeatWeeks),
                    options = (0..12).map { n -> n to if (n == 0) stringResource(Res.string.does_not_repeat) else pluralStringResource(Res.plurals.weekly_x_more_weeks, n, n) },
                    onPick = { n -> vm.updatePlanForm { it.copy(repeatWeeks = n) } },
                )
                OutlinedTextField(
                    value = form.notes, onValueChange = { v -> vm.updatePlanForm { it.copy(notes = v.take(1000)) } },
                    label = { Text(stringResource(Res.string.notes_optional)) }, modifier = Modifier.fillMaxWidth(),
                )
                form.error?.let { Text(it.asString(), color = WeColors.RedFg, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = vm::savePlan, enabled = form.canSave) { Text(if (form.saving) stringResource(Res.string.saving) else stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = vm::closePlanForm, enabled = !form.saving) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun <T> Picker(label: String, selected: String?, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val notChosen = stringResource(Res.string.not_chosen)
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "$label: ${selected ?: notChosen}" },
        ) {
            Text(selected ?: label, color = if (selected == null) WeColors.Muted else WeColors.Ink, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = WeColors.Muted)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (options.isEmpty()) DropdownMenuItem(text = { Text(stringResource(Res.string.loading)) }, onClick = { open = false }, enabled = false)
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onPick(value); open = false })
            }
        }
    }
}
