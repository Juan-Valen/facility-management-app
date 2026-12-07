package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.stringArrayResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.MonthCell
import fi.metropolia.facilitymanagement.data.Shift
import fi.metropolia.facilitymanagement.data.ShiftType
import fi.metropolia.facilitymanagement.data.WeekDay


/** Screen-reader label for a calendar day, e.g. "Thu, Nov 19, today, has shifts". */
@Composable
private fun dayDescription(date: String, isToday: Boolean, hasShifts: Boolean): String = listOfNotNull(
    localShortLabel(date),
    if (isToday) stringResource(Res.string.day_today) else null,
    stringResource(if (hasShifts) Res.string.day_has_shifts else Res.string.day_no_shifts),
).joinToString(", ")

@Composable
internal fun ShiftsScreen(vm: ShiftsViewModel) {
    val state by vm.uiState.collectAsState()
    val allShifts = stringResource(Res.string.all_shifts)
    val filterOptions = remember(allShifts) {
        listOf(FilterOption<ShiftType>(allShifts, null)) + ShiftType.entries.map { FilterOption(it.name, it) }
    }
    val shifts = state.visibleShifts
    var toDelete by remember { mutableStateOf<Shift?>(null) }

    // Keep "today" correct if the app stayed open past midnight.
    LifecycleResumeEffect(vm) {
        vm.refreshToday()
        onPauseOrDispose { }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = ScreenSpacing) {
        item(key = "search", contentType = "search") {
            SearchBar(
                query = state.query,
                onQueryChange = vm::onQueryChange,
                filterOptions = filterOptions,
                selectedFilter = state.filter,
                onFilterSelected = vm::setFilter,
                placeholder = stringResource(Res.string.search_shifts_this_week),
            )
        }
        item(key = "header", contentType = "header") {
            DateHeader(
                selectedDate = state.selectedDate,
                today = state.today,
                weekNumber = state.weekNumber,
                monthView = state.monthView,
                onToday = vm::goToToday,
                onToggleMonth = vm::toggleMonthView,
            )
        }
        item(key = "calendar", contentType = "calendar") {
            if (state.monthView) {
                MonthCalendar(
                    title = rememberDateLabels().monthTitle(state.displayedMonth),
                    cells = state.monthCells,
                    selected = state.selectedDate,
                    today = state.today,
                    datesWithShifts = state.datesWithShifts,
                    onPrev = vm::previousMonth,
                    onNext = vm::nextMonth,
                    onSelect = vm::selectFromMonth,
                )
            } else {
                WeekStrip(
                    days = state.week,
                    selected = state.selectedDate,
                    today = state.today,
                    datesWithShifts = state.datesWithShifts,
                    onSelect = vm::selectDate,
                    onPrev = vm::previousWeek,
                    onNext = vm::nextWeek,
                )
            }
        }
        if (state.isSearching) {
            item(key = "search-label", contentType = "label") {
                Text(stringResource(Res.string.x_result_s_in_week_x, shifts.size, state.weekNumber), color = WeColors.Muted, fontSize = 13.sp)
            }
        }
        if (shifts.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                EmptyState(
                    when {
                        state.isLoading -> stringResource(Res.string.loading)
                        state.isSearching -> stringResource(Res.string.no_matching_shifts_this_week)
                        else -> stringResource(Res.string.no_shifts_on_x, localShortLabel(state.selectedDate))
                    }
                )
            }
        }
        if (state.canPlan && !state.monthView) item(key = "plan", contentType = "plan") {
            Button(
                onClick = vm::openPlanForm, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.plan_shift_on_x, localShortLabel(maxOf(state.selectedDate, state.today))))
            }
        }
        items(shifts, key = { it.id }, contentType = { "shift" }) { shift ->
            ShiftCard(
                shift = shift,
                showDate = state.isSearching,
                expanded = shift.id in state.expandedIds,
                onToggle = { vm.toggleExpanded(shift.id) },
                onDelete = if (state.canPlan) ({ toDelete = shift }) else null,
                onEdit = if (state.canPlan) ({ vm.openPlanForm(shift) }) else null,
                onClock = if (vm.canClock(shift)) ({ vm.clock(shift) }) else null,
            )
        }
    }

    state.planForm?.let { PlanShiftDialog(state, it, vm) }
    toDelete?.let { shift ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(Res.string.delete_shift)) },
            text = { Text("${shift.title} • ${shift.employee} • ${localShortLabel(shift.date)}") },
            confirmButton = { TextButton(onClick = { vm.deleteShift(shift); toDelete = null }) { Text(stringResource(Res.string.delete), color = WeColors.RedFg) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
private fun DateHeader(
    selectedDate: String,
    today: String,
    weekNumber: Int,
    monthView: Boolean,
    onToday: () -> Unit,
    onToggleMonth: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CalendarToday, contentDescription = null, tint = WeColors.Primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        val label = if (selectedDate == today) stringResource(Res.string.today_x_x, rememberDateLabels().month(selectedDate), Dates.dayOfMonth(selectedDate), Dates.fromEpochDay(Dates.epochOf(selectedDate)).month)
        else localShortLabel(selectedDate)
        Text(label, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(Res.string.week_x, weekNumber), color = WeColors.BlueFg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(WeColors.SoftBlue).padding(horizontal = 8.dp, vertical = 2.dp)
        )
        Spacer(Modifier.weight(1f))
        if (selectedDate != today) {
            TextButton(onClick = onToday) { Text(stringResource(Res.string.today), color = WeColors.Primary, fontSize = 13.sp) }
        }
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onToggleMonth).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (monthView) stringResource(Res.string.week) else stringResource(Res.string.full_month), color = WeColors.Primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Icon(
                if (monthView) Icons.Filled.KeyboardArrowUp else Icons.Filled.ChevronRight,
                contentDescription = null, tint = WeColors.Primary, modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun WeekStrip(
    days: List<WeekDay>,
    selected: String,
    today: String,
    datesWithShifts: Set<String>,
    onSelect: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev, modifier = Modifier.width(32.dp).height(48.dp)) {
            Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(Res.string.previous_week), tint = WeColors.Muted)
        }
        val dateLabels = rememberDateLabels()
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEach { day ->
                DayCell(
                    date = day.date,
                    label = dateLabels.weekday(day.date).uppercase(),
                    day = day.dayOfMonth,
                    isSelected = day.date == selected,
                    isToday = day.date == today,
                    hasShifts = day.date in datesWithShifts,
                    onClick = { onSelect(day.date) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        IconButton(onClick = onNext, modifier = Modifier.width(32.dp).height(48.dp)) {
            Icon(Icons.Filled.ChevronRight, contentDescription = stringResource(Res.string.next_week), tint = WeColors.Muted)
        }
    }
}

@Composable
private fun DayCell(
    date: String,
    label: String,
    day: Int,
    isSelected: Boolean,
    isToday: Boolean,
    hasShifts: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = when {
        isSelected -> WeColors.Navy
        isToday -> WeColors.Teal
        else -> WeColors.Border
    }
    val description = dayDescription(date, isToday, hasShifts)
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) WeColors.Accent else WeColors.Surface)
            .border(if (isToday && !isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                selected = isSelected
                role = Role.Tab
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            label, fontSize = 10.sp, color = if (isSelected) Color.White else WeColors.Muted,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
        )
        Spacer(Modifier.height(3.dp))
        Text("$day", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (isSelected) Color.White else WeColors.Ink)
        Spacer(Modifier.height(3.dp))
        ShiftDot(visible = hasShifts, onDark = isSelected)
    }
}

@Composable
private fun ShiftDot(visible: Boolean, onDark: Boolean) {
    Box(
        Modifier.size(5.dp).clip(CircleShape)
            .background(if (!visible) Color.Transparent else if (onDark) Color.White else WeColors.Teal)
    )
}

@Composable
private fun MonthCalendar(
    title: String,
    cells: List<MonthCell?>,
    selected: String,
    today: String,
    datesWithShifts: Set<String>,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelect: (String) -> Unit,
) {
    WeCard {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrev) { Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(Res.string.previous_month), tint = WeColors.Ink) }
                Text(
                    title, Modifier.weight(1f), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
                IconButton(onClick = onNext) { Icon(Icons.Filled.ChevronRight, contentDescription = stringResource(Res.string.next_month), tint = WeColors.Ink) }
            }
            Row(Modifier.fillMaxWidth()) {
                stringArrayResource(Res.array.weekday_initials).forEach {
                    Text(it, Modifier.weight(1f), color = WeColors.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(4.dp))
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { cell ->
                        Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                            if (cell != null) {
                                MonthDay(
                                    cell = cell,
                                    isSelected = cell.date == selected,
                                    isToday = cell.date == today,
                                    hasShifts = cell.date in datesWithShifts,
                                    onClick = { onSelect(cell.date) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthDay(cell: MonthCell, isSelected: Boolean, isToday: Boolean, hasShifts: Boolean, onClick: () -> Unit) {
    val description = dayDescription(cell.date, isToday, hasShifts)
    Column(
        Modifier.fillMaxSize()
            .clip(CircleShape)
            .background(if (isSelected) WeColors.Accent else Color.Transparent)
            .then(if (isToday && !isSelected) Modifier.border(1.5.dp, WeColors.Teal, CircleShape) else Modifier)
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                selected = isSelected
                role = Role.Tab
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "${cell.dayOfMonth}", fontSize = 14.sp,
            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) Color.White else WeColors.Ink
        )
        ShiftDot(visible = hasShifts, onDark = isSelected)
    }
}

@Composable
private fun ShiftCard(shift: Shift, showDate: Boolean, expanded: Boolean, onToggle: () -> Unit, onDelete: (() -> Unit)?, onEdit: (() -> Unit)? = null, onClock: (() -> Unit)? = null) {
    WeCard(onClick = onToggle) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    if (showDate) {
                        Text(localShortLabel(shift.date), color = WeColors.Primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(shift.title, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(shift.employee, color = WeColors.Ink.copy(alpha = 0.75f), fontSize = 13.sp)
                }
                ShiftTypeChip(shift.type)
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) stringResource(Res.string.collapse) else stringResource(Res.string.expand),
                    tint = WeColors.Muted
                )
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = WeColors.Border)
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow(Icons.Filled.Schedule, shift.time)
                    if (shift.location.isNotBlank()) DetailRow(Icons.Filled.Place, shift.location)
                    if (shift.notes.isNotBlank()) Text(shift.notes, color = WeColors.Muted, fontSize = 13.sp)
                    shift.clockedInAt?.let { inAt ->
                        val worked = shift.clockedOutAt?.let { " – " + Dates.localTime(it) } ?: ""
                        Text(stringResource(Res.string.clocked_x, Dates.localTime(inAt) + worked), color = WeColors.Teal, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (onClock != null) Button(
                        onClick = onClock, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
                    ) { Text(stringResource(if (shift.clockedInAt == null) Res.string.clock_in else Res.string.clock_out)) }
                    Row {
                        if (onEdit != null) TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(Res.string.edit_shift), color = WeColors.Primary)
                        }
                        if (onDelete != null) TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(Res.string.delete_shift_2), color = WeColors.RedFg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = WeColors.Teal, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = WeColors.Ink, fontSize = 13.sp)
    }
}

@Composable
private fun ShiftTypeChip(type: ShiftType) = when (type) {
    ShiftType.Normal -> StatusChip(stringResource(Res.string.normal), WeColors.GreenBg, WeColors.GreenFg, bordered = true)
    ShiftType.Training -> StatusChip(stringResource(Res.string.training), WeColors.PurpleBg, WeColors.PurpleFg, bordered = true)
    ShiftType.Hazardous -> StatusChip(stringResource(Res.string.hazardous), WeColors.RedBg, WeColors.RedFg, bordered = true)
}
