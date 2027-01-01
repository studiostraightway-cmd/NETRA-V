package com.example.ui.servers

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.configuration.ConfigNormalizer
import com.example.storage.AppSettingsEntity
import com.example.storage.ServerEntity
import com.example.storage.ServerHealthEntity
import com.example.storage.SourceEntity
import com.example.ui.components.EmptyStateView
import com.example.ui.components.StatusPill
import com.example.ui.components.healthColor
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.YaldaEmerald
import com.example.ui.theme.YaldaMoonCyan
import kotlin.math.roundToInt

private fun resolvedCountry(server: ServerEntity): Pair<String, String> {
    if (server.countryCode.isNotBlank() && !server.countryCode.equals("UN", true) &&
        server.countryName.isNotBlank() && !server.countryName.equals("Unknown", true)
    ) return server.countryCode to server.countryName
    return ConfigNormalizer.inferCountry(server.name)
}

@Composable
fun ServersScreen(
    strings: AppStrings,
    servers: List<ServerEntity>,
    sources: List<SourceEntity>,
    settings: AppSettingsEntity,
    selectedServerId: Long?,
    healthHistory: List<ServerHealthEntity>,
    isProbing: Boolean,
    isProbingSingle: Boolean,
    isRunningSpeedTest: Boolean,
    speedTestStage: String?,
    probeProgress: Pair<Int, Int>?,
    onSelectServer: (ServerEntity) -> Unit,
    onProbeAll: () -> Unit,
    onCancelProbe: () -> Unit,
    onProbeSingle: (ServerEntity) -> Unit,
    onLoadHealthHistory: (Long) -> Unit,
    onRunSpeedTest: (ServerEntity, Boolean) -> Unit,
    onSmartPick: () -> Unit,
    onOpenSources: () -> Unit,
    onDeleteServer: (ServerEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var search by remember { mutableStateOf("") }
    var countryFilter by remember { mutableStateOf<String?>(null) }
    var protocolFilter by remember { mutableStateOf<String?>(null) }
    var sortByPing by remember { mutableStateOf(false) }
    var detailTargetId by remember { mutableStateOf<Long?>(null) }
    var speedTestConsentTarget by remember { mutableStateOf<ServerEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ServerEntity?>(null) }
    var onlyUnreachable by remember { mutableStateOf(false) }
    var onlyTcpReachable by remember { mutableStateOf(false) }

    val countries by remember(servers) {
        derivedStateOf { servers.map { resolvedCountry(it).first }.distinct().sorted() }
    }
    val protocols by remember(servers) {
        derivedStateOf { servers.map { it.protocol }.distinct().sorted() }
    }
    val filtered by remember(servers, search, countryFilter, protocolFilter, sortByPing, onlyUnreachable, onlyTcpReachable) {
        derivedStateOf {
            servers.filter { s ->
                val matchesSearch = search.isBlank() ||
                    s.name.contains(search, ignoreCase = true) ||
                    s.host.contains(search, ignoreCase = true) ||
                    resolvedCountry(s).second.contains(search, ignoreCase = true) ||
                    s.protocol.contains(search, ignoreCase = true)
                val matchesCountry = countryFilter == null || resolvedCountry(s).first == countryFilter
                val matchesProto = protocolFilter == null || s.protocol == protocolFilter
                val matchesHealth = when {
                    onlyUnreachable -> s.healthStatus.equals("UNREACHABLE", ignoreCase = true)
                    onlyTcpReachable -> s.healthStatus.equals("HEALTHY", true) || s.healthStatus.equals("DEGRADED", true)
                    else -> true
                }
                matchesSearch && matchesCountry && matchesProto && matchesHealth
            }.let { list ->
                if (sortByPing) {
                    list.sortedBy { it.latencyMs ?: Int.MAX_VALUE }
                } else {
                    list.sortedWith(
                        compareByDescending<ServerEntity> { it.compositeScore }
                            .thenBy { it.latencyMs ?: Int.MAX_VALUE }
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1040.dp)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = "${strings.serversTitle} (${servers.size})",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            val tcpResponsive = servers.count { it.healthStatus.equals("HEALTHY", true) || it.healthStatus.equals("DEGRADED", true) }
            val tcpFailed = servers.count { it.healthStatus.equals("UNREACHABLE", true) }
            val untested = servers.count { it.healthStatus.equals("UNKNOWN", true) }
            Text(
                text = if (strings.isRtl) {
                    "پاسخ TCP: $tcpResponsive  •  پاسخ نداد: $tcpFailed  •  تست‌نشده: $untested"
                } else {
                    "TCP reachable: $tcpResponsive  •  failed: $tcpFailed  •  untested: $untested"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = strings.smartPickDescription,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onSmartPick,
                    enabled = !isProbing && servers.isNotEmpty(),
                    modifier = Modifier
                        .weight(1.15f)
                        .testTag("smart_pick_button")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (isProbing) strings.bestLocationScanning else strings.smartPick, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onProbeAll,
                    enabled = !isProbing && servers.isNotEmpty(),
                    modifier = Modifier
                        .weight(0.85f)
                        .testTag("probe_all_button")
                ) {
                    Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (isProbing) strings.probing else strings.probeAll, maxLines = 1)
                }
            }

            if (isProbing) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onCancelProbe,
                    modifier = Modifier.fillMaxWidth().testTag("cancel_probe_button")
                ) {
                    Text(if (strings.isRtl) "توقف آزمایش" else "Stop test")
                }
            }

            if (isProbing || isRunningSpeedTest) {
                Spacer(Modifier.height(8.dp))
                val progress = probeProgress?.let { (d, t) -> if (t > 0) d.toFloat() / t else 0f }
                if (progress != null && isProbing) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                speedTestStage?.let { st ->
                    Text(st, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text(strings.searchPlaceholder) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_search_input")
            )

            Spacer(Modifier.height(8.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                item {
                    FilterChip(
                        selected = !sortByPing,
                        onClick = { sortByPing = false },
                        label = { Text(strings.sortQuality) },
                        modifier = Modifier.testTag("sort_quality_chip")
                    )
                }
                item {
                    FilterChip(
                        selected = onlyUnreachable,
                        onClick = {
                            onlyUnreachable = !onlyUnreachable
                            if (onlyUnreachable) onlyTcpReachable = false
                        },
                        label = { Text(if (strings.isRtl) "غیرقابل‌دسترسی" else "Unreachable only") },
                        modifier = Modifier.testTag("only_unreachable_filter")
                    )
                }
                item {
                    FilterChip(
                        selected = onlyTcpReachable,
                        onClick = {
                            onlyTcpReachable = !onlyTcpReachable
                            if (onlyTcpReachable) onlyUnreachable = false
                        },
                        label = { Text(if (strings.isRtl) "پاسخ‌گو در TCP" else "TCP reachable") },
                        modifier = Modifier.testTag("only_tcp_reachable_filter")
                    )
                }
                item {
                    FilterChip(
                        selected = sortByPing,
                        onClick = { sortByPing = true },
                        label = { Text(strings.sortPing) },
                        modifier = Modifier.testTag("sort_ping_chip")
                    )
                }
                if (countries.size > 1) {
                    item {
                        FilterChip(
                            selected = countryFilter == null,
                            onClick = { countryFilter = null },
                            label = { Text(strings.allCountries) }
                        )
                    }
                    items(countries) { code ->
                        FilterChip(
                            selected = countryFilter == code,
                            onClick = { countryFilter = if (countryFilter == code) null else code },
                            label = { Text("${ConfigNormalizer.flagEmoji(code)} $code") }
                        )
                    }
                }
                if (protocols.size > 1) {
                    item {
                        FilterChip(
                            selected = protocolFilter == null,
                            onClick = { protocolFilter = null },
                            label = { Text(strings.allProtocols) }
                        )
                    }
                    items(protocols) { proto ->
                        FilterChip(
                            selected = protocolFilter == proto,
                            onClick = { protocolFilter = if (protocolFilter == proto) null else proto },
                            label = { Text(proto) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (filtered.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Rounded.Public,
                    title = strings.emptyServersTitle,
                    hint = strings.emptyServersHint,
                    actionLabel = strings.quickImport,
                    onAction = onOpenSources
                )
            } else {
                val countryGroups = remember(filtered) {
                    filtered.groupBy { resolvedCountry(it) }
                        .toList()
                        .sortedWith(
                            compareBy<Pair<Pair<String, String>, List<ServerEntity>>>(
                                { it.first.first.equals("UN", true) || it.first.second.equals("Unknown", true) },
                                { it.first.second.lowercase() }
                            )
                        )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    countryGroups.forEach { (country, nodes) ->
                        item(key = "country_${country.first}_${country.second}") {
                            CountrySectionHeader(
                                countryCode = country.first,
                                countryName = if (country.second.equals("Unknown", true)) {
                                    if (strings.isRtl) "کشور نامشخص" else "Unknown country"
                                } else country.second,
                                serverCount = nodes.size
                            )
                        }
                        items(nodes, key = { it.id }) { server ->
                            ServerRowCard(
                                strings = strings,
                                server = server,
                                isSelected = server.id == selectedServerId,
                                onSelect = { onSelectServer(server) },
                                onInspect = {
                                    detailTargetId = server.id
                                    onLoadHealthHistory(server.id)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    detailTargetId?.let { id ->
        val target = servers.firstOrNull { it.id == id }
        if (target != null) {
            val srcName = sources.firstOrNull { it.id == target.sourceId }?.name ?: "Unknown Source"
            ServerDetailSheet(
                strings = strings,
                server = target,
                sourceName = srcName,
                healthHistory = healthHistory,
                settings = settings,
                isProbingSingle = isProbingSingle,
                onDismiss = { detailTargetId = null },
                onSelect = { onSelectServer(target) },
                onProbeSingle = { onProbeSingle(target) },
                onOpenSpeedTest = { speedTestConsentTarget = target },
                onDelete = { deleteTarget = target }
            )
        }
    }

    speedTestConsentTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { speedTestConsentTarget = null },
            title = { Text(if (strings.isRtl) "تأیید مصرف دیتا برای تست سرعت" else "Speed Test Data Consent") },
            text = {
                Text(
                    if (strings.isRtl) {
                        "برای اینکه سرعت مربوط به همین کانفیگ باشد، باید ابتدا به همین سرور متصل باشید. تست از مسیر VPN حداکثر تا ${settings.speedTestLimitMb} مگابایت مصرف می‌کند. ادامه می‌دهید؟"
                    } else {
                        "To measure this exact node, connect to it first. The download/upload test is routed through the VPN and uses at most ${settings.speedTestLimitMb} MB. Continue?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val srv = target
                        speedTestConsentTarget = null
                        onRunSpeedTest(srv, true)
                    },
                    modifier = Modifier.testTag("confirm_speed_test_button")
                ) { Text(if (strings.isRtl) "شروع تست" else "Start Test") }
            },
            dismissButton = {
                TextButton(onClick = { speedTestConsentTarget = null }) { Text(strings.cancel) }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(if (strings.isRtl) "حذف کانفیگ؟" else "Remove this config?") },
            text = {
                Text(
                    if (strings.isRtl) {
                        "«${target.name}» از فهرست این دستگاه حذف می‌شود. اگر هنوز در منبع اشتراک باشد، ممکن است با به‌روزرسانی بعدی دوباره اضافه شود."
                    } else {
                        "${target.name} will be removed from this device. If it remains in its subscription source, it may return on the next refresh."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteServer(target)
                        deleteTarget = null
                        detailTargetId = null
                    }
                ) { Text(if (strings.isRtl) "حذف" else "Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun ServerRowCard(
    strings: AppStrings,
    server: ServerEntity,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onInspect: () -> Unit
) {
    val isUdpProtocol = server.protocol.uppercase() in setOf("HYSTERIA2", "TUIC", "WIREGUARD") ||
        server.network.contains("udp", ignoreCase = true) ||
        server.network.contains("quic", ignoreCase = true)
    val healthLabel = when {
        isUdpProtocol && server.isLastSuccessful ->
            if (strings.isRtl) "اتصال واقعی قبلی" else "Previously connected"
        server.selectionRationale.startsWith("UDP/QUIC reserve") ->
            if (strings.isRtl) "UDP/QUIC تأییدنشده" else "UDP/QUIC unverified"
        server.selectionRationale.startsWith("TCP handshake") ||
            server.selectionRationale.startsWith("TCP-only preflight") -> when (server.healthStatus.uppercase()) {
                "HEALTHY" -> if (strings.isRtl) "پورت TCP در دسترس" else "TCP reachable"
                "DEGRADED" -> if (strings.isRtl) "TCP ناپایدار" else "TCP unstable"
                else -> strings.healthUnknown
            }
        else -> when (server.healthStatus.uppercase()) {
            "HEALTHY" -> strings.healthHealthy
            "DEGRADED" -> strings.healthDegraded
            "UNREACHABLE" -> strings.healthUnreachable
            else -> strings.healthUnknown
        }
    }
    val statusCol = when {
        isUdpProtocol && server.isLastSuccessful -> healthColor("HEALTHY")
        else -> healthColor(server.healthStatus)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (isSelected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
                else Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
            )
            .clickable(onClick = onSelect)
            .testTag("server_item_card_${server.id}"),
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.30f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
        }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    val country = resolvedCountry(server)
                    Text(ConfigNormalizer.flagEmoji(country.first), style = MaterialTheme.typography.titleLarge)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = server.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = strings.selectedServer,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            text = "${server.protocol} • ${server.network.uppercase()} • ${country.second}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(label = healthLabel, color = statusCol)
                    IconButton(
                        onClick = onInspect,
                        modifier = Modifier.testTag("server_info_button_${server.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = server.latencyMs?.let { "${it} ms" } ?: "—",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold),
                    color = YaldaMoonCyan
                )
                if (server.compositeScore > 0f) {
                    Text(
                        text = "${strings.sortQuality}: ${server.compositeScore.roundToInt()}/100",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = YaldaEmerald
                    )
                }
                if (server.isLastSuccessful) {
                    Text(
                        text = strings.lastSuccess,
                        style = MaterialTheme.typography.labelSmall,
                        color = YaldaEmerald
                    )
                }
            }

            if (server.selectionRationale.isNotBlank()) {
                Text(
                    text = server.selectionRationale,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}


@Composable
private fun CountrySectionHeader(
    countryCode: String,
    countryName: String,
    serverCount: Int
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(ConfigNormalizer.flagEmoji(countryCode), style = MaterialTheme.typography.titleLarge)
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(countryName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text(countryCode, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                serverCount.toString(),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
