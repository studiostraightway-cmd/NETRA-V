package com.example.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.configuration.ConfigNormalizer
import com.example.core.CoreState
import com.example.core.CoreStatus
import com.example.network.ConnectionPhase
import com.example.network.ConnectionUiState
import com.example.network.NetworkSnapshot
import com.example.network.BestLocationAdvisor
import com.example.network.BestLocationRecommendation
import com.example.network.TransportType
import com.example.storage.AppSettingsEntity
import com.example.storage.ServerEntity
import com.example.ui.components.ConnectOrb
import com.example.ui.components.CyberGlobe
import com.example.ui.components.MetricCard
import com.example.ui.components.OfflineWorldMapBackdrop
import com.example.ui.components.StatusPill
import com.example.ui.components.formatDuration
import com.example.ui.components.formatRate
import com.example.ui.i18n.AppStrings
import com.example.ui.PublicIpUiState
import com.example.ui.theme.YaldaAmber
import com.example.ui.theme.YaldaEmerald
import com.example.ui.theme.YaldaMoonCyan
import com.example.ui.theme.YaldaRubyBright

@Composable
fun DashboardScreen(
    strings: AppStrings,
    connectionState: ConnectionUiState,
    coreStatus: CoreStatus,
    networkState: NetworkSnapshot,
    selectedServer: ServerEntity?,
    allServers: List<ServerEntity>,
    settings: AppSettingsEntity,
    sourceCount: Int,
    publicIp: PublicIpUiState,
    isProbing: Boolean,
    onRefreshPublicIp: () -> Unit,
    onFindBestLocation: () -> Unit,
    onSelectRecommendedServer: (ServerEntity) -> Unit,
    onToggleConnect: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val phaseLabel = when (connectionState.phase) {
        ConnectionPhase.CONNECTED -> strings.statusConnected
        ConnectionPhase.CONNECTING -> strings.statusConnecting
        ConnectionPhase.RECOVERING -> strings.statusRecovering
        ConnectionPhase.DISCONNECTING -> strings.statusDisconnecting
        ConnectionPhase.ERROR -> strings.statusError
        ConnectionPhase.DISCONNECTED -> strings.statusDisconnected
    }
    val phaseColor = when (connectionState.phase) {
        ConnectionPhase.CONNECTED -> YaldaEmerald
        ConnectionPhase.CONNECTING, ConnectionPhase.DISCONNECTING -> YaldaMoonCyan
        ConnectionPhase.RECOVERING -> YaldaAmber
        ConnectionPhase.ERROR -> YaldaRubyBright
        ConnectionPhase.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val buttonLabel = when (connectionState.phase) {
        ConnectionPhase.CONNECTED -> if (strings.isRtl) "قطع اتصال" else "Disconnect"
        ConnectionPhase.CONNECTING -> if (strings.isRtl) "لغو اتصال" else "Cancel"
        ConnectionPhase.RECOVERING -> if (strings.isRtl) "توقف تلاش" else "Stop retry"
        ConnectionPhase.DISCONNECTING -> if (strings.isRtl) "در حال قطع…" else "Disconnecting…"
        ConnectionPhase.ERROR -> if (strings.isRtl) "تلاش مجدد" else "Retry"
        ConnectionPhase.DISCONNECTED -> if (strings.isRtl) "اتصال امن" else "Connect securely"
    }
    val mapServer = when (connectionState.phase) {
        ConnectionPhase.CONNECTED, ConnectionPhase.CONNECTING, ConnectionPhase.RECOVERING, ConnectionPhase.DISCONNECTING ->
            connectionState.activeServer ?: selectedServer
        else -> selectedServer
    }
    val batterySaver = settings.batteryOptimizationMode.uppercase() in setOf("POWER_SAVER", "AGGRESSIVE", "BATTERY_SAVER")
    val bestLocation = remember(allServers, settings, networkState) {
        BestLocationAdvisor.recommend(allServers, settings, networkState)
    }

    val securityLabel = when {
        connectionState.phase == ConnectionPhase.CONNECTED && settings.killSwitchEnabled -> strings.protected
        connectionState.killSwitchState.trafficBlockedDuringRecovery -> strings.killSwitchArmed
        settings.killSwitchEnabled -> strings.killSwitchArmed
        else -> strings.unprotected
    }
    val securityColor = when {
        connectionState.phase == ConnectionPhase.CONNECTED && settings.killSwitchEnabled -> YaldaEmerald
        settings.killSwitchEnabled -> YaldaAmber
        else -> YaldaRubyBright
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val isWide = maxWidth >= 680.dp

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = if (isWide) 980.dp else 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Refined Header with Status Pill & Quick Help Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.appTitle,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${com.example.BuildConfig.VERSION_NAME} • ${networkState.transport} • $sourceCount ${strings.navSources}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    StatusPill(label = phaseLabel, color = phaseColor)
                    IconButton(
                        onClick = onOpenReports,
                        modifier = Modifier.testTag("dashboard_reports_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Assessment,
                            contentDescription = strings.navReports,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = onOpenHelp,
                        modifier = Modifier.testTag("dashboard_help_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = strings.navHelp,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            val orbSection: @Composable () -> Unit = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 316.dp)
                            .aspectRatio(1f)
                            .graphicsLayer {},
                        contentAlignment = Alignment.Center
                    ) {
                        OfflineWorldMapBackdrop(
                            servers = allServers,
                            selectedServer = mapServer,
                            phase = connectionState.phase,
                            modifier = Modifier.fillMaxSize()
                        )
                        CyberGlobe(
                            phase = connectionState.phase,
                            batterySaver = batterySaver,
                            selectedServer = connectionState.activeServer ?: selectedServer,
                            modifier = Modifier.fillMaxSize()
                        )
                        ConnectOrb(
                            phase = connectionState.phase,
                            label = buttonLabel,
                            contentDescription = buttonLabel,
                            batterySaver = batterySaver,
                            onClick = onToggleConnect
                        )
                    }

                    AnimatedVisibility(visible = connectionState.lastError != null && connectionState.phase == ConnectionPhase.ERROR) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
                        ) {
                            Text(
                                text = connectionState.lastError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    AnimatedVisibility(visible = coreStatus.state == CoreState.NATIVE_LIBRARY_MISSING) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, YaldaAmber.copy(alpha = 0.40f), RoundedCornerShape(16.dp)),
                            shape = RoundedCornerShape(16.dp),
                            color = YaldaAmber.copy(alpha = 0.11f)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = YaldaAmber,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = strings.coreNoticeTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = YaldaAmber
                                    )
                                    Text(
                                        text = strings.coreNoticeBody,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = coreStatus.lastError?.takeIf { it.isNotBlank() }
                                            ?: coreStatus.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val detailSection: @Composable () -> Unit = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Elevated Selected Server Card with subtle gradient border
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                Brush.horizontalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                    )
                                ),
                                RoundedCornerShape(22.dp)
                            )
                            .clip(RoundedCornerShape(22.dp))
                            .clickable(onClick = onOpenServers)
                            .testTag("dashboard_selected_server_card"),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                        tonalElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selectedServer != null) {
                                        Text(
                                            text = ConfigNormalizer.flagEmoji(selectedServer.countryCode),
                                            style = MaterialTheme.typography.titleLarge
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Public,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.selectedServer,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = selectedServer?.name ?: strings.noServerSelected,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = selectedServer?.let { "${it.countryName} • ${it.protocol}" }
                                            ?: "SOCKS5 ${settings.socksPort} • HTTP ${settings.httpPort}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = strings.navServers,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    BestLocationCard(
                        strings = strings,
                        recommendation = bestLocation,
                        network = networkState,
                        isProbing = isProbing,
                        onFindBest = onFindBestLocation,
                        onChoose = onSelectRecommendedServer
                    )

                    PublicIpCard(
                        state = publicIp,
                        isRtl = strings.isRtl,
                        onRefresh = onRefreshPublicIp
                    )

                    // 2x2 Essential Telemetry Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCard(
                            label = strings.ping,
                            value = selectedServer?.latencyMs?.let { "${it} ms" } ?: "—",
                            icon = Icons.Rounded.Speed,
                            accent = YaldaMoonCyan,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            label = strings.duration,
                            value = if (connectionState.phase == ConnectionPhase.CONNECTED) {
                                formatDuration(connectionState.durationSec)
                            } else "00:00",
                            icon = Icons.Rounded.Timer,
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCard(
                            label = strings.download,
                            value = if (connectionState.isRealTelemetry) formatRate(connectionState.downloadBps) else "—",
                            icon = Icons.Rounded.ArrowDownward,
                            accent = YaldaEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            label = strings.upload,
                            value = if (connectionState.isRealTelemetry) formatRate(connectionState.uploadBps) else "—",
                            icon = Icons.Rounded.ArrowUpward,
                            accent = YaldaAmber,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Security Status Bar
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, securityColor.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onOpenSecurity)
                            .testTag("dashboard_security_card"),
                        shape = RoundedCornerShape(18.dp),
                        color = securityColor.copy(alpha = 0.12f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = securityColor
                                )
                                Column {
                                    Text(
                                        text = strings.securityStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = securityLabel,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = securityColor
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = strings.tabSecurity,
                                tint = securityColor
                            )
                        }
                    }

                    // Quick Sources Shortcut
                    if (selectedServer == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            TextButton(
                                onClick = onOpenSources,
                                modifier = Modifier.testTag("dashboard_quick_import_button")
                            ) {
                                Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("${strings.quickImport} ($sourceCount)")
                            }
                        }
                    }
                }
            }

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(0.9f)) { orbSection() }
                    Box(modifier = Modifier.weight(1.1f)) { detailSection() }
                }
            } else {
                orbSection()
                Spacer(Modifier.height(18.dp))
                detailSection()
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}


@Composable
private fun PublicIpCard(
    state: PublicIpUiState,
    isRtl: Boolean,
    onRefresh: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Public,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(21.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = when {
                        state.viaVpn -> if (isRtl) "IP خروجی VPN" else "VPN exit IP"
                        else -> if (isRtl) "IP فعلی اینترنت" else "Current public IP"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = when {
                        state.isLoading -> if (isRtl) "در حال بررسی…" else "Checking…"
                        state.currentIp != null -> state.currentIp
                        else -> if (isRtl) "نامشخص" else "Unavailable"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.viaVpn && state.previousIp != null) {
                    val changed = state.currentIp != null && state.currentIp != state.previousIp
                    Text(
                        text = if (isRtl) {
                            "قبل از اتصال: ${state.previousIp}  •  " +
                                if (changed) "IP تغییر کرده" else if (state.currentIp == null) "تغییر IP تأیید نشد" else "IP یکسان است"
                        } else {
                            "Before: ${state.previousIp}  •  " +
                                if (changed) "IP changed" else if (state.currentIp == null) "Change not confirmed" else "Same IP"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (changed) YaldaEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (state.error != null && !state.isLoading) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onRefresh,
                enabled = !state.isLoading,
                modifier = Modifier.testTag("dashboard_refresh_public_ip")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudSync,
                    contentDescription = if (isRtl) "بررسی دوباره IP" else "Refresh IP",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun BestLocationCard(
    strings: AppStrings,
    recommendation: BestLocationRecommendation?,
    network: NetworkSnapshot,
    isProbing: Boolean,
    onFindBest: () -> Unit,
    onChoose: (ServerEntity) -> Unit
) {
    val networkLabel = when (network.transport) {
        TransportType.WIFI -> if (strings.isRtl) "Wi-Fi" else "Wi-Fi"
        TransportType.CELLULAR -> if (strings.isRtl) "اینترنت همراه" else "Cellular"
        TransportType.ETHERNET -> if (strings.isRtl) "Ethernet" else "Ethernet"
        TransportType.VPN -> if (strings.isRtl) "شبکه VPN" else "VPN network"
        TransportType.OTHER -> if (strings.isRtl) "شبکه دیگر" else "Other network"
        TransportType.NONE -> if (strings.isRtl) "بدون شبکه" else "No network"
    }
    val networkHint = when {
        network.transport == TransportType.NONE -> strings.bestLocationNoNetworkHint
        !network.hasValidatedInternet -> strings.bestLocationUnvalidatedHint
        network.transport == TransportType.CELLULAR || network.isMetered -> strings.bestLocationMobileHint
        else -> strings.bestLocationWifiHint
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                RoundedCornerShape(20.dp)
            )
            .testTag("dashboard_best_location_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.bestLocationTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    label = if (network.isMetered) {
                        if (strings.isRtl) "$networkLabel • حجمی" else "$networkLabel • Metered"
                    } else networkLabel,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Text(
                text = strings.bestLocationSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = strings.bestLocationMetadataNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (recommendation == null) {
                Text(
                    text = strings.bestLocationNeedsScan,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            } else {
                val server = recommendation.server
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (server.countryCode == "UN") {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Text(
                                    text = ConfigNormalizer.flagEmoji(server.countryCode),
                                    style = MaterialTheme.typography.headlineSmall
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = server.countryName.takeIf { it.isNotBlank() && it != "Unknown" }
                                ?: server.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = server.name + " • " + server.protocol,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${recommendation.score}/100",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                        Text(
                            text = if (strings.isRtl) "امتیاز مسیر" else "Route score",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCard(
                        label = strings.ping,
                        value = server.latencyMs?.let { "$it ms" } ?: "—",
                        icon = Icons.Rounded.Speed,
                        accent = YaldaMoonCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        label = if (strings.isRtl) "نوسان" else "Jitter",
                        value = server.jitterMs?.let { "$it ms" } ?: "—",
                        icon = Icons.Rounded.Timer,
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        label = if (strings.isRtl) "افت بسته" else "Packet loss",
                        value = server.packetLossPct?.let { "%.0f%%".format(it) } ?: "—",
                        icon = Icons.Rounded.Public,
                        accent = YaldaEmerald,
                        modifier = Modifier.weight(1f)
                    )
                }

                val speedText = server.downloadMbps?.let {
                    "${strings.bestLocationMeasuredSpeed}: %.1f Mbps".format(it)
                } ?: strings.bestLocationNoSpeed
                Text(
                    text = speedText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = when (recommendation.evidence) {
                        BestLocationRecommendation.Evidence.PREVIOUSLY_CONNECTED -> strings.bestLocationPreviousEvidence
                        BestLocationRecommendation.Evidence.TCP_REACHABLE -> strings.bestLocationTcpEvidence
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = networkHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onFindBest,
                    enabled = !isProbing && network.transport != TransportType.NONE,
                    modifier = Modifier.weight(1f).testTag("dashboard_find_best_location")
                ) {
                    Text(if (isProbing) strings.bestLocationScanning else strings.bestLocationRefresh, maxLines = 1)
                }
                if (recommendation != null) {
                    TextButton(
                        onClick = { onChoose(recommendation.server) },
                        enabled = !isProbing,
                        modifier = Modifier.testTag("dashboard_choose_best_location")
                    ) {
                        Text(strings.bestLocationChoose, maxLines = 1)
                    }
                }
            }
            if (isProbing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

