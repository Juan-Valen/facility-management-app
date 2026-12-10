package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Sanitizer
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.Area
import fi.metropolia.facilitymanagement.data.AreaStats
import fi.metropolia.facilitymanagement.data.KeyKind
import fi.metropolia.facilitymanagement.data.KeyRing

@Composable
internal fun AreasScreen(vm: AreasViewModel, onOpenChecklist: (Area) -> Unit = {}) {
    val state by vm.uiState.collectAsState()
    val areas = state.visibleAreas

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = ScreenSpacing) {
        item(key = "search", contentType = "search") {
            SearchBar<Nothing>(query = state.query, onQueryChange = vm::onQueryChange, placeholder = stringResource(Res.string.search_area_zone_or_chemical))
        }
        state.stats?.let { stats -> item(key = "stats", contentType = "stats") { StatsRow(stats) } }
        if (areas.isEmpty()) {
            item(key = "empty", contentType = "empty") { EmptyState(if (state.isLoading) stringResource(Res.string.loading) else stringResource(Res.string.no_areas_found)) }
        }
        items(areas, key = { it.id }, contentType = { "area" }) { area ->
            AreaCard(
                area = area,
                verifiedIds = state.verifiedKeyRingIds,
                verifyingRingIds = state.verifyingRingIds,
                auditing = area.id in state.auditingAreaIds,
                audited = area.id in state.auditedAreaIds,
                onNfcCheck = vm::verifyKeyRing,
                onAudit = { vm.logAudit(area.id) },
                onChecklist = { onOpenChecklist(area) },
            )
        }
    }
}

@Composable
private fun StatsRow(stats: AreaStats) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(Icons.Filled.Apartment, "${stats.activeZones}", stringResource(Res.string.active_zones), Modifier.weight(1f))
        StatTile(Icons.Filled.Sanitizer, "${stats.chemicals}", stringResource(Res.string.chemicals), Modifier.weight(1f))
        StatTile(Icons.Filled.VpnKey, "${stats.keysOut}", stringResource(Res.string.keys_out), Modifier.weight(1f))
    }
}

@Composable
private fun StatTile(icon: ImageVector, value: String, label: String, modifier: Modifier) {
    Surface(modifier, color = WeColors.Surface, shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp) {
        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(4.dp))
            Text(value, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(label, color = WeColors.Ink, fontSize = 11.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AreaCard(
    area: Area,
    verifiedIds: Set<String>,
    verifyingRingIds: Set<String>,
    auditing: Boolean,
    audited: Boolean,
    onNfcCheck: (String) -> Unit,
    onAudit: () -> Unit,
    onChecklist: () -> Unit,
) {
    WeCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusChip(area.category, WeColors.ChipBlue, WeColors.Navy)
                Spacer(Modifier.width(6.dp))
                Text(area.zone, color = WeColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                StatusChip(if (audited) stringResource(Res.string.audited_just_now) else area.lastCleaned, WeColors.ChipBlue, WeColors.Navy, Icons.Outlined.CheckCircle)
            }
            Spacer(Modifier.height(8.dp))
            Text(area.name, color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(12.dp))

            if (area.chemicals.isNotEmpty()) {
                Section(Icons.Filled.Science, stringResource(Res.string.assigned_chemical_inventory_x, area.chemicals.size)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        area.chemicals.forEach { chem ->
                            Row(
                                Modifier.clip(RoundedCornerShape(8.dp)).background(WeColors.Surface).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Spacer(Modifier.size(5.dp).clip(CircleShape).background(WeColors.Navy))
                                Spacer(Modifier.width(6.dp))
                                Text(chem, color = WeColors.Ink, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (area.keyRings.isNotEmpty()) {
                val present = area.keyRings.count { it.present }
                val allPresent = present == area.keyRings.size
                Section(
                    Icons.Filled.VpnKey, stringResource(Res.string.secured_key_rings),
                    trailing = {
                        Text(
                            stringResource(Res.string.x_x_present, present, area.keyRings.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = if (allPresent) WeColors.Navy else WeColors.RedFg
                        )
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        area.keyRings.forEach { ring ->
                            KeyRingRow(
                                ring = ring,
                                verified = ring.id in verifiedIds,
                                busy = ring.id in verifyingRingIds,
                                onNfcCheck = { onNfcCheck(ring.id) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            OutlinedButton(
                onClick = onChecklist,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Outlined.Checklist, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (area.tasksTotal > 0) stringResource(Res.string.checklist_x_x_done_today, area.tasksDone, area.tasksTotal) else stringResource(Res.string.checklist),
                    color = WeColors.Navy, fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onAudit,
                enabled = !audited && !auditing,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
            ) {
                Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (audited) stringResource(Res.string.audit_logged) else stringResource(Res.string.log_custodial_audit), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Section(
    icon: ImageVector,
    title: String,
    trailing: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(WeColors.SectionBlue).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(title, color = WeColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            trailing()
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun KeyRingRow(ring: KeyRing, verified: Boolean, busy: Boolean, onNfcCheck: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(WeColors.Surface).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (ring.kind == KeyKind.NfcRing) Icons.Outlined.Badge else Icons.Outlined.Shield,
            contentDescription = null, tint = WeColors.Navy, modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(ring.name, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(if (ring.present) ring.info else stringResource(Res.string.missing_x, ring.info), color = if (ring.present) WeColors.Muted else WeColors.RedFg, fontSize = 11.sp)
        }
        when (ring.kind) {
            KeyKind.NfcRing -> Button(
                onClick = onNfcCheck,
                enabled = !busy && !verified,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WeColors.ChipBlue, contentColor = WeColors.Navy,
                    disabledContainerColor = if (verified) WeColors.GreenBg else WeColors.ChipBlue,
                    disabledContentColor = if (verified) WeColors.GreenFg else WeColors.Muted,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = WeColors.Navy)
                } else {
                    Icon(Icons.Filled.Nfc, contentDescription = null, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text(if (verified) stringResource(Res.string.verified) else stringResource(Res.string.nfc_check), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            KeyKind.VaultMaster -> Text(
                stringResource(Res.string.locked), color = WeColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(WeColors.NeutralChip).padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
