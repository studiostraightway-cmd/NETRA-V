package com.example.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.storage.AppSettingsEntity
import com.example.ui.components.SectionHeader
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NetraThemeChoices
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.abs

@Composable
fun SettingsScreen(
    strings: AppStrings,
    settings: AppSettingsEntity,
    coreLogs: List<String>,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onExportBackup: suspend () -> String,
    onRestoreBackup: (String) -> Unit,
    onRefreshLogs: () -> Unit,
    onClearLogs: () -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dnsInput by remember(settings.dnsPrimary) { mutableStateOf(settings.dnsPrimary) }
    var splitInput by remember(settings.splitTunnelBypassPackages) { mutableStateOf(settings.splitTunnelBypassPackages) }
    var socksInput by remember(settings.socksPort) { mutableStateOf(settings.socksPort.toString()) }
    var httpInput by remember(settings.httpPort) { mutableStateOf(settings.httpPort.toString()) }
    var showLogsDialog by remember { mutableStateOf(false) }
    val isSpeedProfile = settings.weightLatency >= 40f && settings.weightSpeed >= 20f
    val isBalancedProfile = abs(settings.weightStability - 30f) < 0.1f &&
        abs(settings.weightLatency - 25f) < 0.1f &&
        abs(settings.weightPacketLoss - 20f) < 0.1f &&
        abs(settings.weightSpeed - 15f) < 0.1f &&
        abs(settings.weightHistory - 10f) < 0.1f
    val isProtectionProfile = settings.killSwitchEnabled && settings.dnsProtectionEnabled &&
        settings.ipv6Policy == "BLOCK" && settings.weightStability >= 38f && settings.weightSpeed <= 6f

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { json -> onRestoreBackup(json) }
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.settingsTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                OutlinedButton(
                    onClick = onOpenHelp,
                    modifier = Modifier.testTag("settings_help_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.navHelp)
                }
            }

            // Proxy Ports (SOCKS5 1080 / HTTP 8080) — matches user screenshot feature
            SectionHeader(strings.secProxyPorts)
            SettingsGroup {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = socksInput,
                        onValueChange = { s -> socksInput = s.filter { it.isDigit() }.take(5) },
                        label = { Text(strings.socksPortLabel) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("socks_port_input")
                    )
                    OutlinedTextField(
                        value = httpInput,
                        onValueChange = { s -> httpInput = s.filter { it.isDigit() }.take(5) },
                        label = { Text(strings.httpPortLabel) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("http_port_input")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.portApplyHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            val sp = socksInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 1080
                            val hp = httpInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                            socksInput = sp.toString()
                            httpInput = hp.toString()
                            onUpdateSettings { it.copy(socksPort = sp, httpPort = hp) }
                        },
                        modifier = Modifier.testTag("save_ports_button")
                    ) { Text(strings.save) }
                }
            }

            // Appearance & Language
            SectionHeader(strings.secAppearance)
            SettingsGroup {
                Text(
                    text = strings.themeMode,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (strings.isRtl) "یکی از شش ترکیب رنگ با کنتراست خوانا را انتخاب کنید." else "Choose one of six balanced, high-contrast color palettes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NetraThemeChoices.chunked(3).forEachIndexed { rowIndex, rowChoices ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowChoices.forEach { choice ->
                            FilterChip(
                                selected = settings.themeMode.equals(choice.key, ignoreCase = true),
                                onClick = { onUpdateSettings { it.copy(themeMode = choice.key) } },
                                label = {
                                    Text(
                                        if (strings.isRtl) choice.labelFa else choice.labelEn,
                                        maxLines = 1
                                    )
                                },
                                leadingIcon = {
                                    Text("●", color = choice.swatch, style = MaterialTheme.typography.titleMedium)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_chip_${choice.key.lowercase()}")
                            )
                        }
                        if (rowChoices.size < 3) {
                            repeat(3 - rowChoices.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(strings.language, style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.languageCode == "fa",
                        onClick = { onUpdateSettings { it.copy(languageCode = "fa") } },
                        label = { Text("فارسی (RTL)") },
                        modifier = Modifier.testTag("lang_chip_fa")
                    )
                    FilterChip(
                        selected = settings.languageCode == "en",
                        onClick = { onUpdateSettings { it.copy(languageCode = "en") } },
                        label = { Text("English (LTR)") },
                        modifier = Modifier.testTag("lang_chip_en")
                    )
                }
            }

            // Logs card — matches user screenshot feature
            SectionHeader(strings.secLogs)
            SettingsGroup {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onRefreshLogs()
                            showLogsDialog = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("view_logs_button")
                    ) {
                        Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(strings.viewLogs, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onClearLogs,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("clear_logs_button")
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(strings.clearLogs, maxLines = 1)
                    }
                }
            }

            // One-tap presets inspired by Proton profiles and competitor quick-connect workflows.
            SectionHeader(if (strings.isRtl) "پروفایل‌های اتصال سریع" else "Quick Connection Profiles")
            SettingsGroup {
                Text(
                    if (strings.isRtl) {
                        "هر پروفایل فقط تنظیمات انتخاب سرور و محافظت همین برنامه را تغییر می‌دهد؛ ویژگی‌های وابسته به سرور اختصاصی را شبیه‌سازی نمی‌کند."
                    } else {
                        "Presets change NETRA's local server-selection and protection settings only; they do not simulate provider-owned server features."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = isSpeedProfile,
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    weightStability = 15f,
                                    weightLatency = 45f,
                                    weightPacketLoss = 10f,
                                    weightSpeed = 25f,
                                    weightHistory = 5f
                                )
                            }
                        },
                        label = { Text(if (strings.isRtl) "سرعت" else "Speed") },
                        modifier = Modifier.weight(1f).testTag("profile_speed")
                    )
                    FilterChip(
                        selected = isBalancedProfile,
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    weightStability = 30f,
                                    weightLatency = 25f,
                                    weightPacketLoss = 20f,
                                    weightSpeed = 15f,
                                    weightHistory = 10f
                                )
                            }
                        },
                        label = { Text(if (strings.isRtl) "متعادل" else "Balanced") },
                        modifier = Modifier.weight(1f).testTag("profile_balanced")
                    )
                    FilterChip(
                        selected = isProtectionProfile,
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    weightStability = 40f,
                                    weightLatency = 15f,
                                    weightPacketLoss = 20f,
                                    weightSpeed = 5f,
                                    weightHistory = 20f,
                                    autoReconnect = true,
                                    killSwitchEnabled = true,
                                    dnsProtectionEnabled = true,
                                    ipv6Policy = "BLOCK"
                                )
                            }
                        },
                        label = { Text(if (strings.isRtl) "محافظت" else "Protection") },
                        modifier = Modifier.weight(1f).testTag("profile_protection")
                    )
                }
            }

            // Connection
            SectionHeader(strings.secConnection)
            SettingsGroup {
                ToggleRow(strings.autoConnect, settings.autoConnect) { v -> onUpdateSettings { it.copy(autoConnect = v) } }
                ToggleRow(strings.autoReconnect, settings.autoReconnect) { v -> onUpdateSettings { it.copy(autoReconnect = v) } }
                ToggleRow(strings.smartSelection, settings.smartSelection) { v -> onUpdateSettings { it.copy(smartSelection = v) } }
                WeightSlider(strings.connectionTimeout, settings.connectionTimeoutSec.toFloat(), 5f..60f, "s") { v ->
                    onUpdateSettings { it.copy(connectionTimeoutSec = v.roundToInt()) }
                }
            }

            // Smart Server Weights
            SectionHeader(strings.secSmartWeights)
            SettingsGroup {
                WeightSlider(strings.weightStability, settings.weightStability, 0f..60f, "%") { v ->
                    onUpdateSettings { it.copy(weightStability = v) }
                }
                WeightSlider(strings.weightLatency, settings.weightLatency, 0f..60f, "%") { v ->
                    onUpdateSettings { it.copy(weightLatency = v) }
                }
                WeightSlider(strings.weightLoss, settings.weightPacketLoss, 0f..60f, "%") { v ->
                    onUpdateSettings { it.copy(weightPacketLoss = v) }
                }
                WeightSlider(strings.weightSpeed, settings.weightSpeed, 0f..60f, "%") { v ->
                    onUpdateSettings { it.copy(weightSpeed = v) }
                }
                WeightSlider(strings.weightHistory, settings.weightHistory, 0f..60f, "%") { v ->
                    onUpdateSettings { it.copy(weightHistory = v) }
                }
            }

            // Security
            SectionHeader(strings.secSecurity)
            SettingsGroup {
                ToggleRow(strings.killSwitch, settings.killSwitchEnabled, "kill_switch_toggle") { v ->
                    onUpdateSettings { it.copy(killSwitchEnabled = v) }
                }
                ToggleRow(strings.dnsProtection, settings.dnsProtectionEnabled) { v ->
                    onUpdateSettings { it.copy(dnsProtectionEnabled = v) }
                }
                ToggleRow(strings.secureStorage, settings.secureStorageEnabled) { v ->
                    onUpdateSettings { it.copy(secureStorageEnabled = v) }
                }
                Text(strings.ipv6Policy, style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("BLOCK", "TUNNEL", "ALLOW").forEach { pol ->
                        FilterChip(
                            selected = settings.ipv6Policy == pol,
                            onClick = { onUpdateSettings { it.copy(ipv6Policy = pol) } },
                            label = { Text(pol) }
                        )
                    }
                }
            }

            // Performance
            SectionHeader(strings.secPerformance)
            SettingsGroup {
                WeightSlider(strings.testInterval, settings.testIntervalMinutes.toFloat(), 5f..120f, "m") { v ->
                    onUpdateSettings { it.copy(testIntervalMinutes = v.roundToInt()) }
                }
                WeightSlider(strings.speedTestLimit, settings.speedTestLimitMb.toFloat(), 1f..20f, "MB") { v ->
                    onUpdateSettings { it.copy(speedTestLimitMb = v.roundToInt()) }
                }
                ToggleRow(strings.bgMonitoring, settings.backgroundMonitoring) { v ->
                    onUpdateSettings { it.copy(backgroundMonitoring = v) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("PERFORMANCE", "BALANCED", "SAVER").forEach { mode ->
                        FilterChip(
                            selected = settings.batteryOptimizationMode == mode,
                            onClick = { onUpdateSettings { it.copy(batteryOptimizationMode = mode) } },
                            label = { Text(mode) }
                        )
                    }
                }
            }

            // Advanced
            SectionHeader(strings.secAdvanced)
            SettingsGroup {
                OutlinedTextField(
                    value = dnsInput,
                    onValueChange = { dnsInput = it },
                    label = { Text(strings.primaryDns) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = { onUpdateSettings { it.copy(dnsPrimary = dnsInput.trim()) } }) {
                    Text(strings.save)
                }

                Spacer(Modifier.height(4.dp))
                Text(strings.routingMode, style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("RULE_BASED", "GLOBAL", "BYPASS_LAN").forEach { mode ->
                        FilterChip(
                            selected = settings.routingMode == mode,
                            onClick = { onUpdateSettings { it.copy(routingMode = mode) } },
                            label = { Text(mode) }
                        )
                    }
                }

                OutlinedTextField(
                    value = splitInput,
                    onValueChange = { splitInput = it },
                    label = { Text(strings.splitTunnel) },
                    placeholder = { Text("com.example.bank, com.example.local") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = { onUpdateSettings { it.copy(splitTunnelBypassPackages = splitInput.trim()) } }) {
                    Text(strings.save)
                }

                Text(strings.logLevel, style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ERROR", "WARN", "INFO", "DEBUG").forEach { lvl ->
                        FilterChip(
                            selected = settings.loggingLevel == lvl,
                            onClick = { onUpdateSettings { it.copy(loggingLevel = lvl) } },
                            label = { Text(lvl) }
                        )
                    }
                }
            }

            // Backup & Restore
            SectionHeader(strings.secBackup)
            SettingsGroup {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val json = onExportBackup()
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_SUBJECT, "NETRA VPN Backup")
                                    putExtra(Intent.EXTRA_TEXT, json)
                                }
                                context.startActivity(Intent.createChooser(intent, strings.exportBackup))
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("export_backup_button")
                    ) { Text(strings.exportBackup, maxLines = 1) }

                    OutlinedButton(
                        onClick = { restoreLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                        modifier = Modifier.weight(1f).testTag("restore_backup_button")
                    ) { Text(strings.restoreBackup, maxLines = 1) }
                }
            }

            SectionHeader(if (strings.isRtl) "درباره برنامه" else "About")
            SettingsGroup {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${strings.appTitle} v${com.example.BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Build ${com.example.BuildConfig.VERSION_CODE} • ${com.example.BuildConfig.APPLICATION_ID}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = onOpenHelp,
                        modifier = Modifier.testTag("settings_about_help_button")
                    ) {
                        Text(strings.navHelp)
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (showLogsDialog) {
        LogsViewerDialog(
            strings = strings,
            logs = coreLogs,
            onClear = onClearLogs,
            onDismiss = { showLogsDialog = false }
        )
    }
}

@Composable
fun LogsViewerDialog(
    strings: AppStrings,
    logs: List<String>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.secLogs) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (logs.isEmpty()) {
                    Text(strings.logsEmpty, style = MaterialTheme.typography.bodyMedium)
                } else {
                    logs.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        },
        dismissButton = {
            TextButton(onClick = onClear) { Text(strings.clearLogs) }
        }
    )
}

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    tag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier
        )
    }
}

@Composable
private fun WeightSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(
                "${value.roundToInt()}$unit",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily)
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}
