package fi.metropolia.facilitymanagement

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val MainTab.icon: ImageVector
    get() = when (this) {
        MainTab.Areas -> Icons.Outlined.Apartment
        MainTab.Supplies -> Icons.Outlined.Inventory2
        MainTab.Keys -> Icons.Outlined.VpnKey
        MainTab.Shifts -> Icons.Filled.CalendarMonth
    }

@Composable
fun App(onSignOut: (() -> Unit)? = null) {
    // Activity/VC-scoped ViewModels: state survives tab switches and rotation.
    val mainVm: MainViewModel = viewModel { MainViewModel() }
    val shiftsVm: ShiftsViewModel = viewModel { ShiftsViewModel() }
    val suppliesVm: SuppliesViewModel = viewModel { SuppliesViewModel() }
    val areasVm: AreasViewModel = viewModel { AreasViewModel() }
    val keysVm: KeysViewModel = viewModel { KeysViewModel() }

    val nav by mainVm.uiState.collectAsState()
    // App only observes the small slices it needs; each screen collects its own state,
    // so typing in one tab doesn't recompose the scaffold or other tabs.
    val cartCount by remember(suppliesVm) { suppliesVm.uiState.map { it.cartCount }.distinctUntilChanged() }.collectAsState(0)
    val suppliesLoading by remember(suppliesVm) { suppliesVm.uiState.map { it.isLoading || it.cartBusy }.distinctUntilChanged() }.collectAsState(false)
    val shiftsLoading by remember(shiftsVm) { shiftsVm.uiState.map { it.isLoading }.distinctUntilChanged() }.collectAsState(false)
    val areasLoading by remember(areasVm) { areasVm.uiState.map { it.isLoading }.distinctUntilChanged() }.collectAsState(false)
    val keysLoading by remember(keysVm) { keysVm.uiState.map { it.isLoading }.distinctUntilChanged() }.collectAsState(false)
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        AppGraph.messages.messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    val isLoading = when (nav.selectedTab) {
        MainTab.Shifts -> shiftsLoading
        MainTab.Supplies -> suppliesLoading
        MainTab.Areas -> areasLoading
        MainTab.Keys -> keysLoading
    }

    MaterialTheme {
        Scaffold(
            containerColor = WeColors.Canvas,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                WeCleanHeader(
                    showCart = nav.selectedTab == MainTab.Supplies,
                    cartCount = cartCount,
                    onRefresh = {
                        when (nav.selectedTab) {
                            MainTab.Shifts -> shiftsVm.refresh()
                            MainTab.Supplies -> suppliesVm.refresh()
                            MainTab.Areas -> areasVm.refresh()
                            MainTab.Keys -> keysVm.refresh()
                        }
                    },
                    onCart = mainVm::openCart,
                    onSignOut = onSignOut,
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Color.White, tonalElevation = 2.dp) {
                    MainTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = nav.selectedTab == tab,
                            onClick = { mainVm.selectTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(23.dp)) },
                            label = { Text(tab.title, fontSize = 12.sp) },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = WeColors.Navy,
                                selectedTextColor = WeColors.Navy,
                                indicatorColor = Color(0xFFE5F3F7),
                                unselectedIconColor = WeColors.Ink,
                                unselectedTextColor = WeColors.Ink,
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                when {
                    nav.showCart -> CartScreen(suppliesVm, onBack = mainVm::closeCart)
                    nav.selectedTab == MainTab.Shifts -> ShiftsScreen(shiftsVm)
                    nav.selectedTab == MainTab.Supplies -> SuppliesScreen(suppliesVm, onOpenCart = mainVm::openCart)
                    nav.selectedTab == MainTab.Areas -> AreasScreen(areasVm)
                    nav.selectedTab == MainTab.Keys -> KeysScreen(keysVm)
                }
                if (isLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = WeColors.Teal)
                }
            }
        }
    }
}

