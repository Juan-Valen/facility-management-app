package fi.metropolia.facilitymanagement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.settings.ThemeMode

private val ThemeMode.label: String
    get() = when (this) {
        ThemeMode.System -> "Follow system"
        ThemeMode.Light -> "Light"
        ThemeMode.Dark -> "Dark"
    }

@Composable
internal fun SettingsScreen(vm: SettingsViewModel, onBack: () -> Unit, onSignOut: (() -> Unit)?) {
    val state by vm.uiState.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = ScreenSpacing) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = WeColors.Ink) }
                Text("Settings", color = WeColors.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
            }
        }
        item(key = "account") {
            Section("Account") {
                Text(state.userName.ifBlank { "Signed in" }, color = WeColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                if (state.userRole.isNotBlank()) Text(state.userRole, color = WeColors.Muted, fontSize = 13.sp)
                if (onSignOut != null) {
                    Spacer(Modifier.size(8.dp))
                    OutlinedButton(onClick = onSignOut, modifier = Modifier.heightIn(min = 48.dp)) { Text("Sign out", color = WeColors.RedFg) }
                }
            }
        }
        item(key = "theme") {
            Section("Theme") {
                Column(Modifier.selectableGroup()) {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected = state.themeMode == mode, onClick = { vm.setThemeMode(mode) }, role = Role.RadioButton),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = state.themeMode == mode, onClick = null)
                            Spacer(Modifier.width(10.dp))
                            Text(mode.label, color = WeColors.Ink, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
        item(key = "server") {
            Section("Server") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (text, color) = when (state.serverStatus) {
                        ServerStatus.Checking -> "Checking…" to WeColors.Muted
                        ServerStatus.Online -> "Online" to WeColors.GreenFg
                        ServerStatus.Offline -> "Can't reach the server" to WeColors.RedFg
                    }
                    Icon(Icons.Filled.Circle, contentDescription = null, tint = color, modifier = Modifier.size(10.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(text, color = color, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = vm::checkServer, modifier = Modifier.heightIn(min = 48.dp)) { Text("Check again") }
                }
                Text(state.serverUrl, color = WeColors.Muted, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        }
        if (state.developerOptions) item(key = "dev") {
            Section("Developer options (debug build)") {
                Text("Server on this Wi-Fi, for a real phone: the computer's address and port.", color = WeColors.Muted, fontSize = 12.sp)
                Spacer(Modifier.size(6.dp))
                OutlinedTextField(
                    value = state.serverUrlDraft, onValueChange = vm::onServerUrlDraftChange, singleLine = true,
                    label = { Text("Server address") }, placeholder = { Text("192.168.1.20:8080") },
                    isError = state.serverUrlError != null,
                    supportingText = state.serverUrlError?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = vm::saveServerUrl, colors = ButtonDefaults.buttonColors(containerColor = WeColors.Accent, contentColor = WeColors.OnAccent),
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Save") }
                    TextButton(onClick = vm::resetServerUrl, modifier = Modifier.heightIn(min = 48.dp)) { Text("Use default") }
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(value = state.demoData, onValueChange = vm::setDemoData, role = Role.Switch),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Demo data", color = WeColors.Ink, fontSize = 15.sp)
                        Text("Show the app without a server", color = WeColors.Muted, fontSize = 12.sp)
                    }
                    Switch(checked = state.demoData, onCheckedChange = null)
                }
                if (state.restartNeeded) Text("Close and reopen the app to apply.", color = WeColors.BlueFg, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
        item(key = "about") {
            Section("About") { Text("WeClean ${state.appVersion}", color = WeColors.Ink) }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    WeCard {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, color = WeColors.Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.size(8.dp))
            content()
        }
    }
}
