package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import fi.metropolia.facilitymanagement.data.settings.Settings
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.flow.flowOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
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
        MainTab.Chats -> Icons.Outlined.Forum
    }

@Composable
fun App(onSignOut: (() -> Unit)? = null) {
    // Activity/VC-scoped ViewModels: state survives tab switches and rotation.
    val mainVm: MainViewModel = viewModel { MainViewModel() }
    val shiftsVm: ShiftsViewModel = viewModel { ShiftsViewModel() }
    val suppliesVm: SuppliesViewModel = viewModel { SuppliesViewModel() }
    val areasVm: AreasViewModel = viewModel { AreasViewModel() }
    val keysVm: KeysViewModel = viewModel { KeysViewModel() }
    val chatVm: ChatViewModel = viewModel { ChatViewModel() }
    val suggestedOrderVm: SuggestedOrderViewModel = viewModel { SuggestedOrderViewModel() }
    val dashboardVm: DashboardViewModel = viewModel { DashboardViewModel() }
    val permissions by AppGraph.user.permissions.collectAsState()
    val nfcVm: NfcViewModel = viewModel { NfcViewModel() }
    val settingsVm: SettingsViewModel = viewModel { SettingsViewModel() }
    val checklistVm: ChecklistViewModel = viewModel { ChecklistViewModel() }
    val teamVm: TeamViewModel = viewModel { TeamViewModel() }
    val themeMode by Settings.app.themeMode.collectAsState()
    val language by Settings.app.language.collectAsState()

    val nav by mainVm.uiState.collectAsState()
    // App only observes the small slices it needs; each screen collects its own state,
    // so typing in one tab doesn't recompose the scaffold or other tabs.
    val cartCount by remember(suppliesVm) { suppliesVm.uiState.map { it.cartCount }.distinctUntilChanged() }.collectAsState(0)
    val suppliesLoading by remember(suppliesVm) { suppliesVm.uiState.map { it.isLoading || it.cartBusy }.distinctUntilChanged() }.collectAsState(false)
    val shiftsLoading by remember(shiftsVm) { shiftsVm.uiState.map { it.isLoading }.distinctUntilChanged() }.collectAsState(false)
    val areasLoading by remember(areasVm) { areasVm.uiState.map { it.isLoading }.distinctUntilChanged() }.collectAsState(false)
    val keysLoading by remember(keysVm) { keysVm.uiState.map { it.isLoading }.distinctUntilChanged() }.collectAsState(false)
    val chatLoading by remember(chatVm) { chatVm.uiState.map { it.isLoading }.distinctUntilChanged() }.collectAsState(false)
    val chatUnread by remember(chatVm) { chatVm.uiState.map { it.totalUnread }.distinctUntilChanged() }.collectAsState(0)
    val keysOverdue by remember(keysVm) { keysVm.uiState.map { it.overdueCount }.distinctUntilChanged() }.collectAsState(0)
    val chatThreadOpen by remember(chatVm) { chatVm.uiState.map { it.openConversationId != null }.distinctUntilChanged() }.collectAsState(false)
    val snackbar = remember { SnackbarHostState() }

    // Android back on the Cart screen returns to Supplies instead of closing the app.
    PlatformBackHandler(enabled = nav.showCart) { mainVm.closeCart() }
    PlatformBackHandler(enabled = nav.showDashboard) { mainVm.closeDashboard() }
    PlatformBackHandler(enabled = nav.showSuggestedOrder) { mainVm.closeSuggestedOrder(); suppliesVm.refresh() }
    PlatformBackHandler(enabled = nav.showSettings) { mainVm.closeSettings() }
    PlatformBackHandler(enabled = nav.showTeam) { mainVm.closeTeam() }
    PlatformBackHandler(enabled = nav.checklistAreaId != null) { checklistVm.close(); mainVm.closeChecklist(); areasVm.refresh() }
    PlatformBackHandler(enabled = nav.showNfc) { mainVm.closeNfc(); keysVm.refresh() }

    // weclean://nfc?tag=<UID> (iOS Shortcuts automation, adb) → same flow as a scan.
    // Role & permissions of the signed-in user (GET me); screens hide what the role can't do.
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { AppGraph.user.load(AppGraph.repository) }

    // Notifications: ask once, then poll the inbox every 30 s while the app is in the foreground.
    val askNotificationPermission = rememberNotificationPermission()
    LaunchedEffect(Unit) { askNotificationPermission() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        AppGraph.notifications.suppress = { n ->
            n.kind == "chat" && mainVm.uiState.value.selectedTab == MainTab.Chats &&
                chatVm.uiState.value.openConversationId == n.data["conversationId"]
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val me = AppGraph.user.me.filterNotNull().first() // wait for GET me instead of skipping a round
                Crash.guard("notification poll") { AppGraph.notifications.poll(me.id) }
                delay(30_000)
            }
        }
    }

    // Offline mode: retry queued writes every 15 s while open; tell the user about refused ones.
    val connectivity = AppGraph.connectivity
    val isOffline by remember(connectivity) { connectivity?.offline ?: flowOf(false) }.collectAsState(false)
    val pending by remember(connectivity) { connectivity?.pendingChanges ?: flowOf(0) }.collectAsState(0)
    val offlineBanner = when {
        isOffline && pending > 0 -> stringResource(Res.string.offline_changes_x, pending)
        isOffline -> stringResource(Res.string.offline_saved_data)
        pending > 0 -> stringResource(Res.string.syncing_x, pending)
        else -> null
    }
    val syncScope = rememberCoroutineScope()
    suspend fun syncOnce() {
        connectivity ?: return
        val wasOffline = connectivity.offline.value
        Crash.guard("offline sync") {
            if (wasOffline) AppGraph.repository.isReachable() // clears the flag once the server answers
            if (connectivity.pendingChanges.value > 0) connectivity.syncNow()
        }
        if (wasOffline && !connectivity.offline.value) {
            // Back online: reload the screens so they show the server's data again.
            shiftsVm.refresh(); suppliesVm.refresh(); areasVm.refresh(); keysVm.refresh()
            if (nav.checklistAreaId != null) checklistVm.refresh()
        }
    }
    LaunchedEffect(connectivity, lifecycle) {
        connectivity ?: return@LaunchedEffect
        launch { connectivity.problems.collect { AppGraph.messages.show(it) } }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                syncOnce()
                delay(15_000)
            }
        }
    }

    LaunchedEffect(Unit) {
        DeepLinks.nfcTags.collect { tag ->
            DeepLinks.consumed()
            mainVm.openNfc()
            nfcVm.onTagFromLink(tag)
        }
    }

    LaunchedEffect(Unit) {
        AppGraph.messages.messages.collect { msg ->
            AppGraph.messages.markShown()
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg.resolve())
        }
    }

    val isLoading = when (nav.selectedTab) {
        MainTab.Shifts -> shiftsLoading
        MainTab.Supplies -> suppliesLoading
        MainTab.Areas -> areasLoading
        MainTab.Keys -> keysLoading
        MainTab.Chats -> chatLoading
    }
    // An open chat is full screen (own top bar, input at the bottom), like WhatsApp.
    val fullScreenChat = nav.selectedTab == MainTab.Chats && chatThreadOpen

    // key: a new language rebuilds the UI so every string is read again (iOS switches live; Android recreates the activity).
    WeCleanTheme(themeMode) { key(language) {
        Scaffold(
            containerColor = WeColors.Canvas,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                if (!fullScreenChat) WeCleanHeader(
                    showCart = nav.selectedTab == MainTab.Supplies,
                    cartCount = cartCount,
                    onRefresh = {
                        scope.launch { AppGraph.user.load(AppGraph.repository) }
                        if (nav.showTeam) teamVm.load()
                        else if (nav.showDashboard) dashboardVm.load()
                        else when (nav.selectedTab) {
                            MainTab.Shifts -> shiftsVm.refresh()
                            MainTab.Supplies -> suppliesVm.refresh()
                            MainTab.Areas -> if (nav.checklistAreaId != null) checklistVm.refresh() else areasVm.refresh()
                            MainTab.Keys -> keysVm.refresh()
                            MainTab.Chats -> chatVm.refreshConversations()
                        }
                    },
                    onCart = mainVm::openCart,
                    onSettings = { settingsVm.checkServer(); mainVm.openSettings() },
                    onDashboard = if (permissions.seeDashboard) mainVm::openDashboard else null,
                )
            },
            bottomBar = {
                if (!fullScreenChat) NavigationBar(containerColor = WeColors.Surface, tonalElevation = 2.dp) {
                    MainTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = nav.selectedTab == tab,
                            onClick = {
                                // Leaving the checklist by tab skips its back handler: refresh the areas' done counts too.
                                if (nav.checklistAreaId != null) { checklistVm.close(); areasVm.refresh() }
                                mainVm.selectTab(tab)
                            },
                            icon = {
                                val badge = when (tab) {
                                    MainTab.Chats -> chatUnread
                                    MainTab.Keys -> keysOverdue // overdue key sets (part 10)
                                    else -> 0
                                }
                                if (badge > 0) {
                                    BadgedBox(badge = { Badge { Text(if (badge > 99) "99+" else "$badge") } }) {
                                        Icon(tab.icon, contentDescription = null, modifier = Modifier.size(23.dp))
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = null, modifier = Modifier.size(23.dp))
                                }
                            },
                            label = { Text(stringResource(tab.title), fontSize = 12.sp) },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = WeColors.Navy,
                                selectedTextColor = WeColors.Navy,
                                indicatorColor = WeColors.NavIndicator,
                                unselectedIconColor = WeColors.Ink,
                                unselectedTextColor = WeColors.Ink,
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(Modifier.fillMaxSize().padding(innerPadding)) {
            offlineBanner?.let { OfflineBanner(it, onClick = { syncScope.launch { syncOnce() } }) }
            Box(Modifier.fillMaxSize()) {
                when {
                    // Only managers/supervisors; if the role is taken away while open, the page closes.
                    nav.showTeam && permissions.approveOrders -> TeamScreen(teamVm, onBack = mainVm::closeTeam)
                    nav.showDashboard -> DashboardScreen(
                        dashboardVm,
                        onBack = mainVm::closeDashboard,
                        onOpenSuggestedOrder = { mainVm.closeDashboard(); mainVm.openSuggestedOrder() },
                        onOpenApprovals = { mainVm.closeDashboard(); mainVm.openCart() },
                        onOpenTeam = if (permissions.approveOrders) mainVm::openTeam else null,
                        onOpenKeys = { mainVm.closeDashboard(); keysVm.setFilter(KeyFilter.Overdue.takeIf { (dashboardVm.uiState.value.dashboard?.keys?.overdue ?: 0) > 0 }); mainVm.selectTab(MainTab.Keys) },
                    )
                    nav.showSettings -> SettingsScreen(settingsVm, onBack = mainVm::closeSettings, onSignOut = onSignOut,
                        onOpenTeam = { if (permissions.approveOrders) mainVm.openTeam() })
                    nav.showCart -> CartScreen(suppliesVm, onBack = mainVm::closeCart)
                    nav.showSuggestedOrder -> SuggestedOrderScreen(suggestedOrderVm, onBack = { mainVm.closeSuggestedOrder(); suppliesVm.refresh() })
                    nav.showNfc -> NfcScreen(nfcVm, onBack = { mainVm.closeNfc(); keysVm.refresh() })
                    nav.selectedTab == MainTab.Shifts -> ShiftsScreen(shiftsVm)
                    nav.selectedTab == MainTab.Supplies -> SuppliesScreen(suppliesVm, onOpenCart = mainVm::openCart, onOpenSuggestedOrder = mainVm::openSuggestedOrder)
                    nav.checklistAreaId != null -> ChecklistScreen(checklistVm, onBack = {
                        checklistVm.close(); mainVm.closeChecklist(); areasVm.refresh()
                    })
                    nav.selectedTab == MainTab.Areas -> AreasScreen(areasVm, onOpenChecklist = { area ->
                        checklistVm.open(area.id, area.name); mainVm.openChecklist(area.id)
                    })
                    nav.selectedTab == MainTab.Keys -> KeysScreen(keysVm, onOpenNfc = mainVm::openNfc)
                    nav.selectedTab == MainTab.Chats -> ChatsScreen(chatVm)
                }
                if (isLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = WeColors.Teal)
                }
            }
            }
        }
    } }
}

/** "Offline – changes will sync" strip under the header; read out by TalkBack/VoiceOver when it changes. */
@Composable
internal fun OfflineBanner(text: String, onClick: (() -> Unit)? = null) {
    Text(
        text,
        color = WeColors.PurpleFg,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().background(WeColors.PurpleBg)
            .then(if (onClick != null) Modifier.heightIn(min = 48.dp).clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}
