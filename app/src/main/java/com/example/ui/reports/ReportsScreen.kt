package com.example.ui.reports

import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.storage.ConnectionHistoryEntity
import com.example.ui.components.EmptyStateView
import com.example.ui.components.MetricCard
import com.example.ui.components.MiniSparkline
import com.example.ui.components.StatusPill
import com.example.ui.components.formatDuration
import com.example.ui.components.healthColor
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NetraElectricBlue
import com.example.ui.theme.NetraEmerald
import com.example.ui.theme.NetraNeonPurple
import com.example.ui.theme.YaldaAmber
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ReportsScreen(
    strings: AppStrings,
    history: List<ConnectionHistoryEntity>,
    onExportCsv: suspend () -> String,
    onExportJson: suspend () -> String,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedProtocol by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val availableProtocols by remember(history) {
        derivedStateOf { history.map { it.protocol }.distinct().sorted() }
    }

    val filteredHistory by remember(history, searchQuery, selectedProtocol) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            history.filter { entry ->
                val matchesProto = selectedProtocol == null || entry.protocol.equals(selectedProtocol, ignoreCase = true)
                val matchesQuery = q.isEmpty() ||
                    entry.serverName.lowercase().contains(q) ||
                    entry.endReason.lowercase().contains(q) ||
                    entry.countryCode.lowercase().contains(q)
                matchesProto && matchesQuery
            }
        }
    }

    val totalDurationSec by remember(filteredHistory) {
        derivedStateOf { filteredHistory.sumOf { it.durationSec } }
    }
    val avgQuality by remember(filteredHistory) {
        derivedStateOf {
            if (filteredHistory.isEmpty()) 0f
            else filteredHistory.map { it.avgQualityScore }.average().toFloat()
        }
    }
    val totalReconnects by remember(filteredHistory) {
        derivedStateOf { filteredHistory.sumOf { it.reconnectCount } }
    }

    val qualitySeries by remember(filteredHistory) {
        derivedStateOf { filteredHistory.take(18).reversed().map { it.avgQualityScore } }
    }
    val durationSeries by remember(filteredHistory) {
        derivedStateOf { filteredHistory.take(18).reversed().map { it.durationSec.toFloat() } }
    }
    val usageSeries by remember(filteredHistory) {
        derivedStateOf {
            filteredHistory.take(18).reversed().map { ((it.bytesDownloaded + it.bytesUploaded) / 1024f) }
        }
    }

    fun shareText(title: String, body: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val isWide = maxWidth >= 640.dp

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 880.dp)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.reportsTitle,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = strings.reportsSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (history.isNotEmpty()) {
                    IconButton(
                        onClick = { showClearConfirm = true },
                        modifier = Modifier.testTag("reports_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = strings.clearHistory,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Export Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { scope.launch { shareText("NETRA VPN History (CSV)", onExportCsv()) } },
                    enabled = history.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_csv_button")
                ) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.exportCsv, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { scope.launch { shareText("NETRA VPN History (JSON)", onExportJson()) } },
                    enabled = history.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_json_button")
                ) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.exportJson, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Spacer(Modifier.height(12.dp))

            if (history.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Rounded.Assessment,
                    title = strings.noHistoryYet,
                    hint = strings.reportsSubtitle
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    // KPI Summary Strip
                    item(key = "kpi_summary") {
                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MetricCard(strings.totalSessions, "${filteredHistory.size}", Icons.Rounded.History, NetraNeonPurple, Modifier.weight(1f))
                                MetricCard(strings.totalDuration, formatDuration(totalDurationSec), Icons.Rounded.Timer, NetraElectricBlue, Modifier.weight(1f))
                                MetricCard(strings.avgQuality, "%.0f".format(avgQuality), Icons.Rounded.AutoGraph, NetraEmerald, Modifier.weight(1f))
                                MetricCard(strings.totalReconnects, "$totalReconnects", Icons.Rounded.Refresh, YaldaAmber, Modifier.weight(1f))
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    MetricCard(strings.totalSessions, "${filteredHistory.size}", Icons.Rounded.History, NetraNeonPurple, Modifier.weight(1f))
                                    MetricCard(strings.totalDuration, formatDuration(totalDurationSec), Icons.Rounded.Timer, NetraElectricBlue, Modifier.weight(1f))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    MetricCard(strings.avgQuality, "%.0f".format(avgQuality), Icons.Rounded.AutoGraph, NetraEmerald, Modifier.weight(1f))
                                    MetricCard(strings.totalReconnects, "$totalReconnects", Icons.Rounded.Refresh, YaldaAmber, Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    // Trend Sparklines (updated only when history changes)
                    item(key = "sparkline_trends") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    RoundedCornerShape(20.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(strings.avgQuality, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        MiniSparkline(qualitySeries, NetraEmerald, Modifier.fillMaxWidth().height(48.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(strings.duration, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        MiniSparkline(durationSeries, NetraElectricBlue, Modifier.fillMaxWidth().height(48.dp))
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${strings.usageTrend} (KB)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    MiniSparkline(usageSeries, NetraNeonPurple, Modifier.fillMaxWidth().height(42.dp))
                                }
                            }
                        }
                    }

                    // Search & Protocol Filter
                    item(key = "search_filter") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(strings.searchPlaceholder) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("reports_search_input")
                            )
                            if (availableProtocols.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item(key = "proto_all") {
                                        FilterChip(
                                            selected = selectedProtocol == null,
                                            onClick = { selectedProtocol = null },
                                            label = { Text(strings.filterAll) },
                                            modifier = Modifier.testTag("reports_filter_all")
                                        )
                                    }
                                    items(availableProtocols, key = { it }) { proto ->
                                        FilterChip(
                                            selected = selectedProtocol == proto,
                                            onClick = { selectedProtocol = if (selectedProtocol == proto) null else proto },
                                            label = { Text(proto) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Session History Entries
                    items(filteredHistory, key = { it.id }) { entry ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    RoundedCornerShape(16.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = entry.serverName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entry.protocol} • ${fmt.format(Date(entry.startedAt))} • ${formatDuration(entry.durationSec)}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val totalBytes = entry.bytesDownloaded + entry.bytesUploaded
                                    Text(
                                        text = "↓ ${formatBytes(entry.bytesDownloaded)}  ↑ ${formatBytes(entry.bytesUploaded)}  •  Q: ${"%.0f".format(entry.avgQualityScore)}" +
                                            if (totalBytes == 0L && entry.reconnectCount > 0) "  •  ↻${entry.reconnectCount}" else "",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.size(8.dp))
                                StatusPill(
                                    label = entry.endReason,
                                    color = healthColor(if (entry.endReason == "USER_DISCONNECT") "OK" else "WARN")
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(strings.clearHistory) },
            text = {
                Text(
                    if (strings.isRtl) "آیا مطمئن هستید که می‌خواهید تمام سابقه اتصال‌ها را پاک کنید؟"
                    else "Are you sure you want to clear all connection history records?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearHistory()
                        showClearConfirm = false
                    },
                    modifier = Modifier.testTag("reports_clear_confirm")
                ) { Text(strings.delete) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text(strings.cancel) }
            }
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}
