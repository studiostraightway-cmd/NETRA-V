package com.example.ui.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.configuration.ConfigNormalizer
import com.example.network.SmartSelector
import com.example.storage.AppSettingsEntity
import com.example.storage.ServerEntity
import com.example.storage.ServerHealthEntity
import com.example.ui.components.MiniSparkline
import com.example.ui.components.StatusPill
import com.example.ui.components.healthColor
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.YaldaAmber
import com.example.ui.theme.YaldaEmerald
import com.example.ui.theme.YaldaMoonCyan
import kotlin.math.roundToInt

/**
 * Interactive Server Detail modal sheet displaying:
 * - Full normalized metadata & source attribution
 * - Real RTT latency & stability trend sparklines from Room `server_health`
 * - Exact normalized SmartSelector weighted score breakdown
 * - Single-node Probe & Select actions
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDetailSheet(
    strings: AppStrings,
    server: ServerEntity,
    sourceName: String,
    healthHistory: List<ServerHealthEntity>,
    settings: AppSettingsEntity,
    isProbingSingle: Boolean,
    onDismiss: () -> Unit,
    onSelect: () -> Unit,
    onProbeSingle: () -> Unit,
    onOpenSpeedTest: () -> Unit,
    onDelete: () -> Unit
) {
    val resolvedCountry = if (
        server.countryCode.isNotBlank() && !server.countryCode.equals("UN", true) &&
        server.countryName.isNotBlank() && !server.countryName.equals("Unknown", true)
    ) server.countryCode to server.countryName else ConfigNormalizer.inferCountry(server.name)
    val weights = SmartSelector.Weights.fromSettings(settings).normalized()
    val rttSeries = healthHistory.reversed().mapNotNull { it.latencyMs?.toFloat() }
    val lossSeries = healthHistory.reversed().mapNotNull { it.packetLossPct }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                    Text(ConfigNormalizer.flagEmoji(resolvedCountry.first), style = MaterialTheme.typography.headlineMedium)
                    Column {
                        Text(
                            text = server.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "${server.protocol} • ${server.network.uppercase()} • ${resolvedCountry.second}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    label = when {
                        server.protocol.uppercase() in setOf("HYSTERIA2", "TUIC", "WIREGUARD") && server.isLastSuccessful ->
                            if (strings.isRtl) "اتصال واقعی قبلی" else "Previously connected"
                        server.selectionRationale.startsWith("UDP/QUIC reserve") ->
                            if (strings.isRtl) "UDP/QUIC تأییدنشده" else "UDP/QUIC unverified"
                        server.selectionRationale.startsWith("TCP handshake") ||
                            server.selectionRationale.startsWith("TCP-only preflight") ->
                            if (strings.isRtl) "پاسخ TCP" else "TCP reachable"
                        else -> server.healthStatus
                    },
                    color = if (server.isLastSuccessful && server.protocol.uppercase() in setOf("HYSTERIA2", "TUIC", "WIREGUARD")) {
                        healthColor("HEALTHY")
                    } else healthColor(server.healthStatus)
                )
            }

            // Metadata card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetaRow(if (strings.isRtl) "میزبان" else "Host", "${server.host}:${server.port}")
                    MetaRow(if (strings.isRtl) "منبع" else "Source", sourceName)
                    MetaRow("TLS", if (server.tlsEnabled) "Enabled" else "Plain / Transport")
                    MetaRow(if (strings.isRtl) "شناسه یکتا" else "Fingerprint", server.fingerprint.take(16) + "…")
                    MetaRow(if (strings.isRtl) "تأخیر DNS" else "DNS Time", server.dnsMs?.let { "${it} ms" } ?: "—")
                    MetaRow(if (strings.isRtl) "جیتر" else "Jitter", server.jitterMs?.let { "${it} ms" } ?: "—")
                    MetaRow(if (strings.isRtl) "اتلاف بسته" else "Packet Loss", server.packetLossPct?.let { "${it.roundToInt()}%" } ?: "—")
                    MetaRow(
                        if (strings.isRtl) "نوع بررسی" else "Probe evidence",
                        server.selectionRationale.ifBlank {
                            if (strings.isRtl) "هنوز بررسی نشده" else "Not tested yet"
                        }
                    )
                    Text(
                        text = if (strings.isRtl) "پاسخ TCP فقط دسترسی به میزبان و پورت را نشان می‌دهد؛ موفقیت ورود و عبور واقعی ترافیک فقط پس از اتصال بومی VPN تأیید می‌شود. گزینه‌های UDP/QUIC با تست TCP سنجیده نمی‌شوند."
                        else "A TCP response proves only host:port reachability. Proxy authentication and tunneled traffic are confirmed only by a native VPN connection. UDP/QUIC nodes are not validated by TCP tests.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MetaRow(
                        if (strings.isRtl) "سرعت (تست اخیر)" else "Last Speed Test",
                        if (server.downloadMbps != null || server.uploadMbps != null) {
                            "↓ ${server.downloadMbps?.let { "%.1f".format(it) } ?: "—"} / ↑ ${server.uploadMbps?.let { "%.1f".format(it) } ?: "—"} Mbps"
                        } else "—"
                    )
                }
            }

            // Real health trend sparklines
            if (rttSeries.size >= 2) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (strings.isRtl) "روند تأخیر (ms)" else "RTT Trend (ms)", style = MaterialTheme.typography.labelSmall)
                            MiniSparkline(rttSeries, YaldaMoonCyan, Modifier.fillMaxWidth().height(48.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (strings.isRtl) "روند اتلاف بسته (%)" else "Loss Trend (%)", style = MaterialTheme.typography.labelSmall)
                            MiniSparkline(if (lossSeries.size >= 2) lossSeries else listOf(0f, 0f), YaldaAmber, Modifier.fillMaxWidth().height(48.dp))
                        }
                    }
                }
            }

            // SmartSelector Weight Breakdown
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (strings.isRtl) "تحلیل امتیاز هوشمند" else "Smart Score Breakdown",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            "${server.compositeScore.roundToInt()}/100",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = YaldaEmerald
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    WeightBar(strings.weightStability, weights.stability, server.stabilityScore)
                    WeightBar(
                        strings.weightLatency,
                        weights.latency,
                        server.latencyMs?.let { (100f - it / 10f).coerceIn(0f, 100f) } ?: 0f
                    )
                    WeightBar(
                        strings.weightLoss,
                        weights.packetLoss,
                        server.packetLossPct?.let { (100f - it).coerceIn(0f, 100f) } ?: 0f
                    )
                    WeightBar(
                        strings.weightSpeed,
                        weights.speed,
                        server.downloadMbps?.let { (it * 2f).coerceIn(0f, 100f) } ?: 0f
                    )
                    WeightBar(strings.weightHistory, weights.history, server.successRate)

                    if (server.selectionRationale.isNotBlank()) {
                        Text(
                            text = server.selectionRationale,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }

            if (isProbingSingle) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Text(
                if (strings.isRtl) "وضعیت بالا فقط دسترسی شبکه را می‌سنجد؛ عبور واقعی اینترنت از تونل باید پس از اتصال بررسی شود."
                else "The status above checks network reachability only; real traffic through the VPN must be verified after connecting.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        onSelect()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f).testTag("detail_select_server_button")
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.selectServer, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onProbeSingle,
                    enabled = !isProbingSingle,
                    modifier = Modifier.weight(1f).testTag("detail_probe_server_button")
                ) {
                    Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (strings.isRtl) "تست" else "Probe", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenSpeedTest,
                    modifier = Modifier.testTag("detail_speed_test_button")
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = strings.weightSpeed, modifier = Modifier.size(18.dp))
                }
            }
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.fillMaxWidth().testTag("detail_delete_server_button")
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(if (strings.isRtl) "حذف کانفیگ از این دستگاه" else "Remove config from this device")
            }
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily), color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun WeightBar(label: String, normalizedWeight: Float, rawValue: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$label (${(normalizedWeight * 100).roundToInt()}%)", style = MaterialTheme.typography.labelSmall)
            Text("${rawValue.roundToInt()}/100", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily))
        }
        LinearProgressIndicator(
            progress = { (rawValue / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(5.dp)
        )
    }
}
