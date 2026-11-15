package fi.metropolia.facilitymanagement

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

private val Navy = Color(0xFF063B52)
private val Teal = Color(0xFF087EA4)
private val Canvas = Color(0xFFF2F4F5)
private val Ink = Color(0xFF17232B)
private val Muted = Color(0xFF75818A)

enum class MainTab(val title: String) {
    Areas("Areas"), Supplies("Supplies"), Keys("Keys"), Shifts("Shifts")
}

@Composable
fun App() {
    val mainViewModel: MainViewModel = viewModel { MainViewModel() }
    val uiState by mainViewModel.uiState.collectAsState()

    MaterialTheme {
        Scaffold(
            containerColor = Canvas,
            topBar = { WeCleanHeader() },
            bottomBar = {
                NavigationBar(containerColor = Color.White, tonalElevation = 2.dp) {
                    MainTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = uiState.selectedTab == tab,
                            onClick = { mainViewModel.selectTab(tab) },
                            icon = {
                                Icon(
                                    imageVector = when (tab) {
                                        MainTab.Areas -> Icons.Filled.Business
                                        MainTab.Supplies -> Icons.Filled.Archive
                                        MainTab.Keys -> Icons.Filled.Key
                                        MainTab.Shifts -> Icons.Filled.AccessTime
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(23.dp)
                                )
                            },
                            label = { Text(tab.title, fontSize = 12.sp) },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Navy,
                                selectedTextColor = Navy,
                                indicatorColor = Color(0xFFE5F3F7),
                                unselectedIconColor = Muted,
                                unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                when (uiState.selectedTab) {
                    MainTab.Keys -> KeysScreen()
                    MainTab.Areas -> PlaceholderScreen(
                        title = "Areas",
                        subtitle = "Buildings, rooms and cleaning locations",
                        icon = Icons.Filled.Business,
                        cards = listOf("Metro Health Center", "Apex Medical Center")
                    )
                    MainTab.Supplies -> PlaceholderScreen(
                        title = "Supplies",
                        subtitle = "Inventory and stock management",
                        icon = Icons.Filled.Archive,
                        cards = listOf("Cleaning products", "Equipment and supplies")
                    )
                    MainTab.Shifts -> PlaceholderScreen(
                        title = "Shifts",
                        subtitle = "Employee schedules and shift management",
                        icon = Icons.Filled.AccessTime,
                        cards = listOf("Today’s schedule", "Upcoming shifts")
                    )
                }
            }
        }
    }
}

@Composable
private fun WeCleanHeader() {
    Surface(color = Color.White, shadowElevation = 1.dp) {
        Row(
            Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE6F3F7)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Business, contentDescription = null, tint = Teal, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text("WeClean", color = Navy, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Spacer(Modifier.weight(1f))
            Text("WC", color = Navy, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                modifier = Modifier.clip(CircleShape).background(Color(0xFFE8EEF0)).padding(horizontal = 11.dp, vertical = 9.dp))
        }
    }
}

@Composable
private fun KeysScreen() {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Canvas),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { NfcScanCard() }
    }
}

@Composable
private fun NfcScanCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 23.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(194.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(190.dp).clip(CircleShape).background(Color(0xFFF3FAFC)))
                Box(Modifier.size(154.dp).clip(CircleShape).background(Color(0xFFE7F5F9)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(128.dp).clip(CircleShape).background(Color(0xFFCFEAF2)), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(96.dp).clip(CircleShape).background(Teal), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Nfc, contentDescription = null, tint = Color.White, modifier = Modifier.size(46.dp))
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp).size(26.dp).clip(CircleShape).background(Navy))
            }
            Spacer(Modifier.height(15.dp))
            Button(
                onClick = { },
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Navy),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 22.dp, vertical = 13.dp)
            ) {
                Icon(Icons.Filled.Nfc, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(9.dp))
                Text("Tap to NFC Scan", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PlaceholderScreen(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, cards: List<String>) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(title, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 14.sp)
        cards.forEach { item ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Color(0xFFE7F3F7), shape = RoundedCornerShape(12.dp)) {
                        Icon(icon, contentDescription = null, tint = Teal, modifier = Modifier.padding(12.dp).size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(item, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Feature details coming soon", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
