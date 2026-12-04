package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.KeyHistoryEntry
import fi.metropolia.facilitymanagement.data.Dates
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.History
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.KeyItem

@Composable
internal fun KeysScreen(vm: KeysViewModel, onOpenNfc: () -> Unit) {
    val state by vm.uiState.collectAsState()
    val filterOptions = remember { KeyFilter.entries.map { FilterOption(it.label, if (it == KeyFilter.All) null else it) } }
    val keys = state.visibleKeys

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = ScreenSpacing) {
        item(key = "search", contentType = "search") {
            SearchBar(
                query = state.query,
                onQueryChange = vm::onQueryChange,
                filterOptions = filterOptions,
                selectedFilter = state.filter.takeIf { it != KeyFilter.All },
                onFilterSelected = vm::setFilter,
                placeholder = "Search key, tag or area",
            )
        }
        item(key = "nfc", contentType = "scan") {
            // Opens the NFC screen (scan, look up, check out / return / verify, register tags).
            ScanCard(
                icon = Icons.Filled.Nfc,
                buttonText = "Tap to NFC Scan",
                onScan = onOpenNfc,
                statusText = "Scan a key ring to check it out or return it",
                compact = true,
            )
        }
        if (keys.isEmpty()) {
            item(key = "empty", contentType = "empty") { EmptyState(if (state.isLoading) "Loading…" else "No keys found") }
        }
        items(keys, key = { it.id }, contentType = { "key" }) { key ->
            KeyRow(
                key = key,
                busy = key.id in state.busyIds,
                onCheckout = { vm.checkout(key) },
                onReturn = { vm.returnKey(key) },
                onHistory = { vm.openHistory(key) },
            )
        }
    }
    state.history?.let { KeyHistoryDialog(it, onDismiss = vm::closeHistory) }
}

@Composable
private fun KeyRow(key: KeyItem, busy: Boolean, onCheckout: () -> Unit, onReturn: () -> Unit, onHistory: () -> Unit) {
    val isOut = key.checkedOutBy != null
    WeCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VpnKey, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(key.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("${key.tag} • ${key.area}", color = WeColors.Muted, fontSize = 12.sp)
                }
                when {
                    key.overdue -> StatusChip("Overdue: ${key.checkedOutBy}", WeColors.RedBg, WeColors.RedFg, Icons.Filled.PriorityHigh)
                    isOut -> StatusChip("Out: ${key.checkedOutBy}", WeColors.BlueBg, WeColors.BlueFg)
                    else -> StatusChip("Available", WeColors.GreenBg, WeColors.GreenFg)
                }
            }
            key.checkedOutAt?.let { at ->
                Text(
                    "Since ${Dates.localDateTime(at)}", color = if (key.overdue) WeColors.RedFg else WeColors.Muted, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 34.dp, top = 4.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onHistory, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Filled.History, contentDescription = null, tint = WeColors.Primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("History", color = WeColors.Primary, fontSize = 13.sp)
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(
                onClick = if (isOut) onReturn else onCheckout,
                enabled = !busy,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (busy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = WeColors.Navy)
                else Text(if (isOut) "Return key" else "Check out", color = WeColors.Navy, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            }
        }
    }
}

@Composable
private fun KeyHistoryDialog(state: KeyHistoryState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${state.keyName} – history") },
        text = {
            when {
                state.isLoading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = WeColors.Teal)
                }
                state.error != null -> Text(state.error, color = WeColors.RedFg)
                state.entries.isEmpty() -> Text("This key set hasn't been checked out yet.", color = WeColors.Muted)
                else -> LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.entries, key = { it.id }) { e -> KeyHistoryRow(e) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun KeyHistoryRow(e: KeyHistoryEntry) {
    val returned = e.returnedAt?.let { Dates.localDateTime(it) }
    val summary = buildString {
        append("${e.userName}: out ${Dates.localDateTime(e.checkedOutAt)}")
        if (returned != null) append(", returned $returned") else append(", not returned yet")
        if (e.overdue) append(", overdue") else if (e.late) append(", returned late")
    }
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = summary }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(e.userName, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            when {
                e.overdue -> StatusChip("Overdue", WeColors.RedBg, WeColors.RedFg)
                e.late -> StatusChip("Late", WeColors.RedBg, WeColors.RedFg)
                e.returnedAt == null -> StatusChip("Out", WeColors.BlueBg, WeColors.BlueFg)
            }
        }
        Text("Out ${Dates.localDateTime(e.checkedOutAt)} · ${Dates.duration(e.minutes)}", color = WeColors.Muted, fontSize = 12.sp)
        if (returned != null) {
            Text("Returned $returned${e.returnedBy?.let { " by $it" } ?: ""}", color = WeColors.Muted, fontSize = 12.sp)
        }
    }
}
