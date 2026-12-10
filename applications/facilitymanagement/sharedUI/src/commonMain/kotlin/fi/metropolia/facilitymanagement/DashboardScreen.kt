package fi.metropolia.facilitymanagement

import androidx.compose.material.icons.outlined.Groups
import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.Dashboard
import fi.metropolia.facilitymanagement.data.Dates

@Composable
internal fun DashboardScreen(
    vm: DashboardViewModel,
    onBack: () -> Unit,
    onOpenSuggestedOrder: () -> Unit,
    onOpenApprovals: () -> Unit,
    onOpenKeys: () -> Unit,
    onOpenTeam: (() -> Unit)? = null,
) {
    val state by vm.uiState.collectAsState()
    LaunchedEffect(Unit) { vm.load() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back), tint = WeColors.Ink) }
            Text(stringResource(Res.string.dashboard), color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                modifier = Modifier.weight(1f).semantics { heading() })
            if (onOpenTeam != null) IconButton(onClick = onOpenTeam) {
                Icon(Icons.Outlined.Groups, contentDescription = stringResource(Res.string.manage_team), tint = WeColors.Ink)
            }
            if (state.dashboard != null) {
                TextButton(onClick = vm::toggleTables) { Text(if (state.showTables) stringResource(Res.string.charts) else stringResource(Res.string.tables), color = WeColors.Primary) }
            }
        }
        val d = state.dashboard
        when {
            !state.canSee -> Note(stringResource(Res.string.the_dashboard_is_for_managers))
            d == null && state.error != null -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(state.error?.asString().orEmpty(), color = WeColors.Ink)
                TextButton(onClick = vm::load) { Text(stringResource(Res.string.try_again), color = WeColors.Primary) }
            }
            d == null -> Note(stringResource(Res.string.loading))
            else -> DashboardContent(d, state, onOpenSuggestedOrder, onOpenApprovals, onOpenKeys)
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, color = WeColors.Muted, modifier = Modifier.padding(24.dp))

@Composable
private fun DashboardContent(
    d: Dashboard,
    state: DashboardUiState,
    onOpenSuggestedOrder: () -> Unit,
    onOpenApprovals: () -> Unit,
    onOpenKeys: () -> Unit,
) {
    val dateLabels = rememberDateLabels()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // KPI tiles: a headline number is a tile, not a chart.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(stringResource(Res.string.tasks_today), "${d.tasks.doneToday} / ${d.tasks.totalToday}", stringResource(Res.string.x_done, state.tasksPercent), Modifier.weight(1f).fillMaxHeight()) {
                LinearProgressIndicator(progress = { state.tasksPercent / 100f }, color = WeColors.Chart, trackColor = WeColors.Border,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            StatTile(stringResource(Res.string.keys_out_2), "${d.keys.out} / ${d.keys.total}", null, Modifier.weight(1f).fillMaxHeight(), onClick = onOpenKeys) {
                if (d.keys.overdue > 0) StatusLine(stringResource(Res.string.x_overdue, d.keys.overdue)) else SubLine(stringResource(Res.string.none_overdue))
            }
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(stringResource(Res.string.low_stock), "${d.stock.low + d.stock.out}", null, Modifier.weight(1f).fillMaxHeight(), onClick = onOpenSuggestedOrder) {
                if (d.stock.out > 0) StatusLine(stringResource(Res.string.x_out_of_stock, d.stock.out)) else SubLine(stringResource(Res.string.suggested_order))
            }
            StatTile(stringResource(Res.string.to_approve), "${d.pendingOrders}", pluralStringResource(Res.plurals.orders_unit, d.pendingOrders), Modifier.weight(1f).fillMaxHeight(), onClick = onOpenApprovals)
        }

        Section(stringResource(Res.string.checklist_tasks_done_last_7_days), stringResource(Res.string.x_this_week, d.tasks.doneWeek)) {
            if (state.showTables) ValueTable(d.tasks.days.map { dateLabels.weekday(it.date) + " " + it.date.drop(5) to "${it.value}" })
            else DayBarChart(d.tasks.days, stringResource(Res.string.unit_tasks), stringResource(Res.string.checklist_tasks_done_last_7_days_2))
        }
        Section(stringResource(Res.string.areas_today), null) {
            if (d.tasks.areas.isEmpty()) Text(stringResource(Res.string.no_checklists_yet), color = WeColors.Muted, fontSize = 13.sp)
            else ValueTable(d.tasks.areas.map { it.name to "${it.done} / ${it.total}" })
        }
        Section(stringResource(Res.string.tasks_by_person_this_week), null) {
            when {
                d.tasks.people.isEmpty() -> Text(stringResource(Res.string.no_tasks_done_this_week), color = WeColors.Muted, fontSize = 13.sp)
                state.showTables -> ValueTable(d.tasks.people.map { it.name to "${it.quantity}" })
                else -> RankedBars(d.tasks.people, stringResource(Res.string.unit_tasks))
            }
        }
        Section(stringResource(Res.string.supplies_taken_last_7_days), stringResource(Res.string.x_items_x_delivered, d.supplies.usedWeek, d.supplies.deliveredWeek)) {
            if (state.showTables) ValueTable(d.supplies.days.map { dateLabels.weekday(it.date) + " " + it.date.drop(5) to "${it.value}" })
            else DayBarChart(d.supplies.days, stringResource(Res.string.unit_items), stringResource(Res.string.supplies_taken_last_7_days_2))
        }
        Section(stringResource(Res.string.most_used_this_week), null) {
            when {
                d.supplies.top.isEmpty() -> Text(stringResource(Res.string.no_supplies_taken_this_week), color = WeColors.Muted, fontSize = 13.sp)
                state.showTables -> ValueTable(d.supplies.top.map { it.name to "${it.quantity}" })
                else -> RankedBars(d.supplies.top, stringResource(Res.string.unit_items))
            }
        }
        Section(stringResource(Res.string.lowest_stock), null) {
            if (d.stock.items.isEmpty()) Text(stringResource(Res.string.everything_is_above_its_minimum), color = WeColors.Muted, fontSize = 13.sp)
            else {
                ValueTable(d.stock.items.map { it.name to (if (it.stock <= 0) stringResource(Res.string.out_of_stock) else stringResource(Res.string.x_min_x, it.stock, it.minStock)) })
                TextButton(onClick = onOpenSuggestedOrder, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(Res.string.open_suggested_order), color = WeColors.Primary)
                }
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String, value: String, unit: String?, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null, extra: @Composable () -> Unit = {},
) {
    WeCard(modifier, onClick = onClick) {
        Column(Modifier.fillMaxSize().heightIn(min = 96.dp).padding(14.dp).semantics(mergeDescendants = true) {}) {
            Text(label, color = WeColors.Muted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, color = WeColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                if (unit != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(unit, color = WeColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            extra()
        }
    }
}

@Composable
private fun SubLine(text: String) = Text(text, color = WeColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

/** Critical state: status color + icon + words, never color alone. */
@Composable
private fun StatusLine(text: String) = Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Filled.PriorityHigh, contentDescription = null, tint = WeColors.RedFg, modifier = Modifier.size(14.dp))
    Text(text, color = WeColors.RedFg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Section(title: String, subtitle: String?, content: @Composable () -> Unit) {
    WeCard {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(title, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.semantics { heading() })
            if (subtitle != null) Text(subtitle, color = WeColors.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
