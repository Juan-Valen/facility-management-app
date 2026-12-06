package fi.metropolia.facilitymanagement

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
internal fun KeysScreen(vm: KeysViewModel) {
    val state by vm.uiState.collectAsState()
    val filterOptions = remember { KeyFilter.entries.map { FilterOption(it.label, if (it == KeyFilter.All) null else it) } }
    val keys = state.visibleKeys
    if (state.nfcScanning) NfcReader(vm::finishScan)
    val newName = remember(state.pendingTag) { androidx.compose.runtime.mutableStateOf("") }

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
            ScanCard(
                icon = Icons.Filled.Nfc,
                buttonText = if (state.nfcScanning) "Cancel Scan" else "Tap to NFC Scan",
                onScan = vm::toggleNfcScan,
                statusText = if (state.nfcScanning) "Hold the phone near the key tag." else state.scanMessage,
                enabled = !state.isLoading,
            )
        }
        state.pendingTag?.let { tag ->
            item {
                Column {
                    Text("New tag $tag")
                    androidx.compose.material3.OutlinedTextField(
                        value = newName.value, onValueChange = { newName.value = it },
                        singleLine = true, label = { Text("New key set name") })
                    OutlinedButton(onClick = { vm.createRing(newName.value) }, enabled = newName.value.isNotBlank()) {
                        Text("Create key set")
                    }
                    Text("Or select an existing set to assign this tag.")
                }
            }
        }
        if (keys.isEmpty()) {
            item(key = "empty", contentType = "empty") { EmptyState(if (state.isLoading) "Loading." else "No keys found") }
        }
        items(keys, key = { it.id }, contentType = { "key" }) { key ->
            if (state.pendingTag != null) {
                OutlinedButton(onClick = { vm.assignTag(key.id) }) { Text("Assign to ${key.name}") }
            }
            KeyRow(
                key = key,
                busy = key.id in state.busyIds,
                localOnly = state.localRings.any { it.id == key.id },
                onCheckout = { vm.checkout(key) },
                onReturn = { vm.returnKey(key) },
            )
        }
    }
}

@Composable
private fun KeyRow(key: KeyItem, busy: Boolean, localOnly: Boolean, onCheckout: () -> Unit, onReturn: () -> Unit) {
    val isOut = key.checkedOutBy != null
    WeCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VpnKey, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(key.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("${key.tag}  ${key.area}", color = WeColors.Muted, fontSize = 12.sp)
                }
                if (isOut) StatusChip("Out: ${key.checkedOutBy}", WeColors.RedBg, WeColors.RedFg)
                else StatusChip("Available", WeColors.GreenBg, WeColors.GreenFg)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = if (isOut) onReturn else onCheckout,
                enabled = !busy && !localOnly,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.height(38.dp).align(Alignment.End)
            ) {
                if (busy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = WeColors.Navy)
                else Text(if (isOut) "Return key" else "Check out", color = WeColors.Navy, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}
