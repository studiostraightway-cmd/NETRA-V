package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppDestination
import com.example.ui.MainViewModel
import com.example.ui.components.YaldaAtmosphereBox
import com.example.ui.dashboard.DashboardScreen
import com.example.ui.diagnostics.DiagnosticsScreen
import com.example.ui.help.HelpScreen
import com.example.ui.i18n.Strings
import com.example.ui.reports.ReportsScreen
import com.example.ui.servers.ServersScreen
import com.example.ui.settings.LogsViewerDialog
import com.example.ui.settings.SettingsScreen
import com.example.ui.sources.SourcesScreen
import com.example.ui.theme.YaldaVpnTheme
import com.example.widget.NetraWidget

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory((application as YaldaApplication).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val widgetToggleRequested = intent?.action == NetraWidget.ACTION_TOGGLE
        if (widgetToggleRequested) intent?.action = null
        setContent {
            YaldaVpnApp(viewModel, widgetToggleRequested)
        }
    }
}

private data class NavEntry(
    val dest: AppDestination,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

@Composable
fun YaldaVpnApp(viewModel: MainViewModel, widgetToggleRequested: Boolean = false) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val activeNodeCounts = remember(servers) {
        servers.groupingBy { it.sourceId }.eachCount()
    }
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val reports by viewModel.diagnosticReports.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val coreStatus by viewModel.coreStatus.collectAsStateWithLifecycle()
    val networkState by viewModel.networkState.collectAsStateWithLifecycle()
    val publicIp by viewModel.publicIpState.collectAsStateWithLifecycle()
    val isProbing by viewModel.isProbing.collectAsStateWithLifecycle()
    val probeProgress by viewModel.probeProgress.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshingSources.collectAsStateWithLifecycle()
    val isRunningDiag by viewModel.isRunningDiagnostics.collectAsStateWithLifecycle()
    val securityChecks by viewModel.securityChecks.collectAsStateWithLifecycle()
    val revisions by viewModel.revisionsForSource.collectAsStateWithLifecycle()
    val coreLogs by viewModel.coreLogs.collectAsStateWithLifecycle()
    val serverHealthHistory by viewModel.serverHealthHistory.collectAsStateWithLifecycle()
    val isProbingSingle by viewModel.isProbingSingle.collectAsStateWithLifecycle()
    val isRunningSpeedTest by viewModel.isRunningSpeedTest.collectAsStateWithLifecycle()
    val speedTestStage by viewModel.speedTestStage.collectAsStateWithLifecycle()
    val batchSyncResults by viewModel.lastBatchSyncResults.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()

    val strings = remember(settings.languageCode) { Strings.forCode(settings.languageCode) }
    var currentDest by remember { mutableStateOf(AppDestination.DASHBOARD) }
    var diagnosticsInitialTab by remember { mutableIntStateOf(0) }
    var showGlobalLogs by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            viewModel.toggleConnect()
        } else {
            viewModel.postMessage("VPN permission denied")
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Notification consent is optional; handled gracefully in SecurityCenter */ }

    fun handleConnectToggle() {
        val phase = connectionState.phase
        // Never prompt for permissions when disconnecting, cancelling recovery, or clearing an error
        if (phase == com.example.network.ConnectionPhase.CONNECTED ||
            phase == com.example.network.ConnectionPhase.CONNECTING ||
            phase == com.example.network.ConnectionPhase.RECOVERING ||
            phase == com.example.network.ConnectionPhase.ERROR
        ) {
            viewModel.toggleConnect()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val prepareIntent = runCatching { VpnService.prepare(context) }.getOrNull()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.toggleConnect()
        }
    }

    // Route widget requests through the existing Android VPN-consent flow.
    LaunchedEffect(widgetToggleRequested) {
        if (widgetToggleRequested) {
            currentDest = AppDestination.DASHBOARD
            handleConnectToggle()
        }
    }

    LaunchedEffect(bannerMessage) {
        bannerMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    BackHandler(enabled = currentDest != AppDestination.DASHBOARD) {
        currentDest = AppDestination.DASHBOARD
    }

    val selectedServer = remember(servers, settings.selectedServerId, connectionState.activeServer) {
        servers.firstOrNull { it.id == settings.selectedServerId } ?: connectionState.activeServer
    }

    // Phone bottom bar: 5 crisp destinations; Reports & Help are 1-tap from Dashboard / Diagnostics header
    val bottomNavItems = remember(strings) {
        listOf(
            NavEntry(AppDestination.DASHBOARD, strings.navDashboard, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
            NavEntry(AppDestination.SERVERS, strings.navServers, Icons.Rounded.Public, Icons.Outlined.Public, "nav_servers"),
            NavEntry(AppDestination.SOURCES, strings.navSources, Icons.Rounded.CloudSync, Icons.Outlined.CloudSync, "nav_sources"),
            NavEntry(AppDestination.DIAGNOSTICS, strings.navDiagnostics, Icons.Rounded.HealthAndSafety, Icons.Outlined.HealthAndSafety, "nav_diagnostics"),
            NavEntry(AppDestination.SETTINGS, strings.navSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    // Tablet / Expanded rail & drawer: all 6 main pages + Help
    val allNavItems = remember(strings) {
        listOf(
            NavEntry(AppDestination.DASHBOARD, strings.navDashboard, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
            NavEntry(AppDestination.SERVERS, strings.navServers, Icons.Rounded.Public, Icons.Outlined.Public, "nav_servers"),
            NavEntry(AppDestination.SOURCES, strings.navSources, Icons.Rounded.CloudSync, Icons.Outlined.CloudSync, "nav_sources"),
            NavEntry(AppDestination.DIAGNOSTICS, strings.navDiagnostics, Icons.Rounded.HealthAndSafety, Icons.Outlined.HealthAndSafety, "nav_diagnostics"),
            NavEntry(AppDestination.REPORTS, strings.navReports, Icons.Rounded.Assessment, Icons.Outlined.Assessment, "nav_reports"),
            NavEntry(AppDestination.SETTINGS, strings.navSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings"),
            NavEntry(AppDestination.HELP, strings.navHelp, Icons.AutoMirrored.Rounded.Help, Icons.AutoMirrored.Outlined.HelpOutline, "nav_help")
        )
    }

    val screenContent: @Composable () -> Unit = {
        when (currentDest) {
            AppDestination.DASHBOARD -> DashboardScreen(
                strings = strings,
                connectionState = connectionState,
                coreStatus = coreStatus,
                networkState = networkState,
                selectedServer = selectedServer,
                allServers = servers,
                settings = settings,
                sourceCount = sources.size,
                publicIp = publicIp,
                isProbing = isProbing,
                onRefreshPublicIp = viewModel::refreshPublicIpNow,
                onFindBestLocation = viewModel::runSmartSelection,
                onSelectRecommendedServer = viewModel::selectServer,
                onToggleConnect = ::handleConnectToggle,
                onOpenServers = { currentDest = AppDestination.SERVERS },
                onOpenSources = { currentDest = AppDestination.SOURCES },
                onOpenSecurity = {
                    diagnosticsInitialTab = 1
                    viewModel.refreshSecurityAudit()
                    currentDest = AppDestination.DIAGNOSTICS
                },
                onOpenReports = { currentDest = AppDestination.REPORTS },
                onOpenHelp = { currentDest = AppDestination.HELP }
            )
            AppDestination.SERVERS -> ServersScreen(
                strings = strings,
                servers = servers,
                sources = sources,
                settings = settings,
                selectedServerId = settings.selectedServerId,
                healthHistory = serverHealthHistory,
                isProbing = isProbing,
                isProbingSingle = isProbingSingle,
                isRunningSpeedTest = isRunningSpeedTest,
                speedTestStage = speedTestStage,
                probeProgress = probeProgress,
                onSelectServer = viewModel::selectServer,
                onProbeAll = viewModel::probeAllServers,
                onCancelProbe = viewModel::cancelProbeAllServers,
                onProbeSingle = viewModel::probeSingleServer,
                onLoadHealthHistory = viewModel::loadHealthHistory,
                onRunSpeedTest = viewModel::runBoundedSpeedTest,
                onSmartPick = viewModel::runSmartSelection,
                onOpenSources = { currentDest = AppDestination.SOURCES },
                onDeleteServer = viewModel::deleteServer
            )
            AppDestination.SOURCES -> SourcesScreen(
                strings = strings,
                sources = sources,
                revisions = revisions,
                activeNodeCounts = activeNodeCounts,
                isRefreshing = isRefreshing,
                onAddUrl = viewModel::addUrlSource,
                onUpdateSource = viewModel::updateSource,
                onImportText = viewModel::importTextSource,
                onToggleEnabled = viewModel::toggleSourceEnabled,
                onDeleteSource = viewModel::deleteSource,
                onRefreshSource = viewModel::refreshSource,
                onRefreshAll = viewModel::refreshAllSources,
                onRestorePresets = viewModel::restoreDefaultSources,
                onLoadRevisions = viewModel::loadRevisions,
                onRollback = viewModel::rollbackSource,
                batchSyncResults = batchSyncResults,
                onDismissBatchSyncReport = viewModel::dismissBatchSyncReport,
                onNotify = viewModel::postMessage
            )
            AppDestination.DIAGNOSTICS -> DiagnosticsScreen(
                strings = strings,
                reports = reports,
                securityChecks = securityChecks,
                isRunningDiagnostics = isRunningDiag,
                initialTab = diagnosticsInitialTab,
                onRunDiagnostics = viewModel::runDiagnostics,
                onRefreshSecurity = viewModel::refreshSecurityAudit,
                onOpenReports = { currentDest = AppDestination.REPORTS },
                onBuildShareReport = viewModel::buildShareableReport
            )
            AppDestination.REPORTS -> ReportsScreen(
                strings = strings,
                history = history,
                onExportCsv = viewModel::exportHistoryCsv,
                onExportJson = viewModel::exportHistoryJson,
                onClearHistory = viewModel::clearHistory
            )
            AppDestination.SETTINGS -> SettingsScreen(
                strings = strings,
                settings = settings,
                coreLogs = coreLogs,
                onUpdateSettings = viewModel::updateSettings,
                onExportBackup = viewModel::exportBackupJson,
                onRestoreBackup = viewModel::restoreBackupJson,
                onRefreshLogs = viewModel::refreshLogs,
                onClearLogs = viewModel::clearLogs,
                onOpenHelp = { currentDest = AppDestination.HELP }
            )
            AppDestination.HELP -> HelpScreen(
                strings = strings,
                onLoadDefaultSources = viewModel::restoreDefaultSources,
                onOpenLogs = {
                    viewModel.refreshLogs()
                    showGlobalLogs = true
                }
            )
        }
    }

    YaldaVpnTheme(themeMode = settings.themeMode, isRtl = strings.isRtl) {
        YaldaAtmosphereBox {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useDrawer = maxWidth >= 840.dp
                val useRail = !useDrawer && maxWidth >= 600.dp

                val mainScaffold: @Composable () -> Unit = {
                    Scaffold(
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            if (!useRail && !useDrawer) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                    tonalElevation = 2.dp
                                ) {
                                    bottomNavItems.forEach { item ->
                                        val selected = currentDest == item.dest
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { currentDest = item.dest },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label
                                                )
                                            },
                                            label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            modifier = Modifier.testTag(item.tag)
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (useRail) {
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                                ) {
                                    Column(
                                        modifier = Modifier.verticalScroll(rememberScrollState())
                                    ) {
                                        allNavItems.forEach { item ->
                                            val selected = currentDest == item.dest
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = { currentDest = item.dest },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                        contentDescription = item.label
                                                    )
                                                },
                                                label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                modifier = Modifier.testTag(item.tag)
                                            )
                                        }
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                screenContent()
                            }
                        }
                    }
                }

                if (useDrawer) {
                    PermanentNavigationDrawer(
                        drawerContent = {
                            PermanentDrawerSheet(
                                drawerContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                modifier = Modifier.width(232.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp, vertical = 18.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = strings.appTitle,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                    Text(
                                        text = "v1.2 • ${networkState.transport}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    Spacer(Modifier.height(12.dp))

                                    allNavItems.forEach { item ->
                                        val selected = currentDest == item.dest
                                        NavigationDrawerItem(
                                            selected = selected,
                                            onClick = { currentDest = item.dest },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label
                                                )
                                            },
                                            label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            colors = NavigationDrawerItemDefaults.colors(
                                                unselectedContainerColor = Color.Transparent
                                            ),
                                            modifier = Modifier
                                                .padding(vertical = 2.dp)
                                                .testTag(item.tag)
                                        )
                                    }
                                }
                            }
                        },
                        content = mainScaffold
                    )
                } else {
                    mainScaffold()
                }

                if (showGlobalLogs) {
                    LogsViewerDialog(
                        strings = strings,
                        logs = coreLogs,
                        onClear = viewModel::clearLogs,
                        onDismiss = { showGlobalLogs = false }
                    )
                }
            }
        }
    }
}
