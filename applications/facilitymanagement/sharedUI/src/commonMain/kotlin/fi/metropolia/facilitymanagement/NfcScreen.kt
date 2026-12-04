package fi.metropolia.facilitymanagement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.KeyItem

@Composable
internal fun NfcScreen(vm: NfcViewModel, onBack: () -> Unit) {
    val state by vm.uiState.collectAsState()
    val startReader = rememberNfcScanner(onTag = vm::onTagScanned, onProblem = vm::onScanProblem)
    val openSettings = rememberOpenNfcSettings()
    val scan = { vm.onScanStarted(); startReader() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = ScreenSpacing) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to keys", tint = WeColors.Ink) }
                Text("NFC key scan", color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
            }
        }
        if (state.canRegister) item(key = "mode") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = state.mode == NfcMode.Scan, onClick = { vm.setMode(NfcMode.Scan) }, label = { Text("Scan key") },
                    modifier = Modifier.heightIn(min = 48.dp))
                FilterChip(selected = state.mode == NfcMode.Register, onClick = { vm.setMode(NfcMode.Register) }, label = { Text("Register tag") },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        if (state.mode == NfcMode.Register && state.registerKey == null) {
            item(key = "pick-title") { SectionLabel("1. Pick the key set that gets the new tag") }
            item(key = "pick-search") {
                OutlinedTextField(
                    value = state.keyQuery, onValueChange = vm::onKeyQueryChange, singleLine = true,
                    label = { Text("Search key set or area") }, modifier = Modifier.fillMaxWidth(),
                )
            }
            items(state.visibleKeys.take(50), key = { "pick-${it.id}" }) { key -> KeyPickRow(key) { vm.selectKeyToRegister(key.id) } }
        } else {
            if (state.mode == NfcMode.Register) item(key = "registering") {
                WeCard {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("2. Scan the new tag for", color = WeColors.Muted, fontSize = 12.sp)
                            Text(state.registerKey?.name.orEmpty(), color = WeColors.Ink, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = vm::clearKeyToRegister, modifier = Modifier.heightIn(min = 48.dp)) { Text("Change") }
                    }
                }
            }
            item(key = "status") { StatusCard(state, onScan = scan, vm = vm, openSettings = openSettings) }
        }
        item(key = "manual") { ManualEntry(state, vm) }
    }
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, color = WeColors.Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.semantics { heading() })

@Composable
private fun StatusCard(state: NfcUiState, onScan: () -> Unit, vm: NfcViewModel, openSettings: (() -> Unit)?) {
    when (val status = state.status) {
        NfcStatus.Ready -> ScanCard(
            icon = Icons.Filled.Nfc,
            buttonText = if (state.mode == NfcMode.Register) "Scan new tag" else "Start scan",
            onScan = onScan,
            statusText = if (state.mode == NfcMode.Register) "Tap the new tag to register it" else "Tap key ring",
        )
        NfcStatus.Scanning -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            ScanCard(icon = Icons.Filled.Nfc, buttonText = "Cancel", onScan = vm::cancelScan, statusText = "Hold the phone near the key ring…")
        }
        is NfcStatus.Looking -> MessageCard(Icons.Filled.Nfc, "Looking up tag", status.uid, busy = true)
        is NfcStatus.Found -> FoundCard(status, state.busy, vm)
        is NfcStatus.UnknownTag -> UnknownTagCard(status, state, vm)
        is NfcStatus.Problem -> MessageCard(Icons.Filled.ErrorOutline, status.message, null) {
            if (status.kind == NfcProblem.NfcOff && openSettings != null) {
                Button(onClick = openSettings, colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Open NFC settings")
                }
            }
            if (status.kind != NfcProblem.NoNfc && status.kind != NfcProblem.NotAllowed) {
                OutlinedButton(onClick = if (status.kind == NfcProblem.ServerDown || status.kind == NfcProblem.Failed) vm::reset else onScan,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again") }
            }
        }
    }
}

@Composable
private fun MessageCard(icon: ImageVector, title: String, detail: String?, busy: Boolean = false, actions: @Composable () -> Unit = {}) {
    WeCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (busy) CircularProgressIndicator(color = WeColors.Teal, modifier = Modifier.size(36.dp))
            else Icon(icon, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (detail != null) Text(detail, color = WeColors.Muted, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

@Composable
private fun FoundCard(found: NfcStatus.Found, busy: Boolean, vm: NfcViewModel) {
    val key = found.key
    val isOut = key.checkedOutBy != null
    WeCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VpnKey, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(key.name, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(key.area.ifBlank { "No area" }, color = WeColors.Muted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            if (isOut) StatusChip("Checked out by ${key.checkedOutBy}", WeColors.RedBg, WeColors.RedFg)
            else StatusChip("Available", WeColors.GreenBg, WeColors.GreenFg)
            Spacer(Modifier.height(6.dp))
            Text("Tag ${found.uid}", color = WeColors.Muted, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            found.verified?.let { ok ->
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, contentDescription = null,
                        tint = if (ok) WeColors.GreenFg else WeColors.RedFg, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (ok) "Verified: this tag belongs to this key set" else "Not verified: the ring is out or the tag doesn't match",
                        color = if (ok) WeColors.GreenFg else WeColors.RedFg, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = if (isOut) vm::returnKey else vm::checkOut, enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent), modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    if (busy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    else Text(if (isOut) "Return" else "Check out")
                }
                OutlinedButton(onClick = vm::verify, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Verify") }
                TextButton(onClick = vm::reset, modifier = Modifier.heightIn(min = 48.dp)) { Text("Scan another") }
            }
        }
    }
}

@Composable
private fun UnknownTagCard(status: NfcStatus.UnknownTag, state: NfcUiState, vm: NfcViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MessageCard(Icons.Filled.ErrorOutline, "Unknown tag", status.uid) {
            OutlinedButton(onClick = vm::reset, modifier = Modifier.heightIn(min = 48.dp)) { Text("Scan again") }
            if (state.canRegister && state.keys.isEmpty()) {
                Button(onClick = vm::startRegisterForUnknownTag, colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Register it") }
            }
        }
        if (state.canRegister && state.keys.isNotEmpty()) {
            SectionLabel("Put this tag on a key set")
            OutlinedTextField(value = state.keyQuery, onValueChange = vm::onKeyQueryChange, singleLine = true,
                label = { Text("Search key set or area") }, modifier = Modifier.fillMaxWidth())
            state.visibleKeys.take(20).forEach { key -> KeyPickRow(key) { vm.registerUnknownTagTo(key.id) } }
        }
    }
}

@Composable
private fun KeyPickRow(key: KeyItem, onClick: () -> Unit) {
    WeCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.VpnKey, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(key.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(key.area, color = WeColors.Muted, fontSize = 12.sp)
            }
            Text(key.tag.ifBlank { "no tag" }, color = WeColors.Muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ManualEntry(state: NfcUiState, vm: NfcViewModel) {
    WeCard {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("No NFC? Type the tag", color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("The UID printed on the key ring, e.g. 04A23B1C5D6E80", color = WeColors.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.manualUid, onValueChange = vm::onManualUidChange, singleLine = true,
                    label = { Text("Tag UID") }, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.lookUpManual() }),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = vm::lookUpManual, enabled = state.manualUidValid, shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.mode == NfcMode.Register && state.registerKey != null) "Register" else "Look up")
                }
            }
        }
    }
}
