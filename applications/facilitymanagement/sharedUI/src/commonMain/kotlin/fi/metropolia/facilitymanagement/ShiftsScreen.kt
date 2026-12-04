package fi.metropolia.facilitymanagement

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

private val WEEKDAY_INITIALS = listOf("M", "T", "W", "T", "F", "S", "S")

/** Screen-reader label for a calendar day, e.g. "Thu, Nov 19, today, has shifts". */
private fun dayDescription(date: String, isToday: Boolean, hasShifts: Boolean): String = buildString {
    append(Dates.shortLabel(date))
    if (isToday) append(", today")
    append(if (hasShifts) ", has shifts" else ", no shifts")
}

@Composable
internal fun ShiftsScreen(vm: ShiftsViewModel) {
    val state by vm.uiState.collectAsState()
    val filterOptions = remember {
        listOf(FilterOption<ShiftType>("All shifts", null)) + ShiftType.entries.map { FilterOption(it.name, it) }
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
                placeholder = "Search shifts this week",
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
                    title = state.monthTitle,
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
                Text("${shifts.size} result(s) in week ${state.weekNumber}", color = WeColors.Muted, fontSize = 13.sp)
            }
        }
        if (shifts.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                EmptyState(
                    when {
                        state.isLoading -> "Loading…"
                        state.isSearching -> "No matching shifts this week"
                        else -> "No shifts on ${Dates.shortLabel(state.selectedDate)}"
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
                Text("Plan shift on ${Dates.shortLabel(maxOf(state.selectedDate, state.today))}")
            }
        }
        items(shifts, key = { it.id }, contentType = { "shift" }) { shift ->
            ShiftCard(
                shift = shift,
                showDate = state.isSearching,
                expanded = shift.id in state.expandedIds,
                onToggle = { vm.toggleExpanded(shift.id) },
                onDelete = if (state.canPlan) ({ toDelete = shift }) else null,
            )
        }
    }

    state.planForm?.let { PlanShiftDialog(state, it, vm) }
    toDelete?.let { shift ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete shift?") },
            text = { Text("${shift.title} • ${shift.employee} • ${Dates.shortLabel(shift.date)}") },
            confirmButton = { TextButton(onClick = { vm.deleteShift(shift); toDelete = null }) { Text("Delete", color = WeColors.RedFg) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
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
        val label = if (selectedDate == today) "Today, ${Dates.monthLabel(selectedDate)} ${Dates.dayOfMonth(selectedDate)}"
        else Dates.shortLabel(selectedDate)
        Text(label, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            "Week $weekNumber", color = WeColors.BlueFg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(WeColors.SoftBlue).padding(horizontal = 8.dp, vertical = 2.dp)
        )
        Spacer(Modifier.weight(1f))
        if (selectedDate != today) {
            TextButton(onClick = onToday) { Text("Today", color = WeColors.Primary, fontSize = 13.sp) }
        }
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onToggleMonth).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (monthView) "Week" else "Full Month", color = WeColors.Primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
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
        IconButton(onClick = onPrev, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous week", tint = WeColors.Muted)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEach { day ->
                DayCell(
                    date = day.date,
                    label = day.label,
                    day = day.dayOfMonth,
                    isSelected = day.date == selected,
                    isToday = day.date == today,
                    hasShifts = day.date in datesWithShifts,
                    onClick = { onSelect(day.date) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        IconButton(onClick = onNext, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Filled.ChevronRight, contentDescription = "Next week", tint = WeColors.Muted)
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
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) WeColors.Accent else WeColors.Surface)
            .border(if (isToday && !isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = dayDescription(date, isToday, hasShifts)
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
                IconButton(onClick = onPrev) { Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month", tint = WeColors.Ink) }
                Text(
                    title, Modifier.weight(1f), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
                IconButton(onClick = onNext) { Icon(Icons.Filled.ChevronRight, contentDescription = "Next month", tint = WeColors.Ink) }
            }
            Row(Modifier.fillMaxWidth()) {
                WEEKDAY_INITIALS.forEach {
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
    Column(
        Modifier.fillMaxSize()
            .clip(CircleShape)
            .background(if (isSelected) WeColors.Accent else Color.Transparent)
            .then(if (isToday && !isSelected) Modifier.border(1.5.dp, WeColors.Teal, CircleShape) else Modifier)
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = dayDescription(cell.date, isToday, hasShifts)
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
private fun ShiftCard(shift: Shift, showDate: Boolean, expanded: Boolean, onToggle: () -> Unit, onDelete: (() -> Unit)?) {
    WeCard(onClick = onToggle) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    if (showDate) {
                        Text(Dates.shortLabel(shift.date), color = WeColors.Primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(shift.title, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(shift.employee, color = WeColors.Ink.copy(alpha = 0.75f), fontSize = 13.sp)
                }
                ShiftTypeChip(shift.type)
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = WeColors.Muted
                )
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = WeColors.Border)
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow(Icons.Filled.Schedule, shift.time)
                    DetailRow(Icons.Filled.Place, shift.location)
                    if (shift.notes.isNotBlank()) Text(shift.notes, color = WeColors.Muted, fontSize = 13.sp)
                    if (onDelete != null) TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Delete shift", color = WeColors.RedFg)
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
    ShiftType.Normal -> StatusChip("Normal", WeColors.GreenBg, WeColors.GreenFg, bordered = true)
    ShiftType.Training -> StatusChip("Training", WeColors.PurpleBg, WeColors.PurpleFg, bordered = true)
    ShiftType.Hazardous -> StatusChip("Hazardous", WeColors.RedBg, WeColors.RedFg, bordered = true)
}
