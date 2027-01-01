package com.example.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.Settings as AndroidSettings
import com.example.security.KillSwitchPolicy
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.heightIn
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

private data class NetraLaunchableApp(val packageName: String, val label: String)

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
    var showSplitTunnelPicker by remember { mutableStateOf(false) }
    var pickedBypassPackages by remember(settings.splitTunnelBypassPackages) {
        mutableStateOf(KillSwitchPolicy.parseBypassPackages(settings.splitTunnelBypassPackages).toSet())
    }
    val launcherApps = remember(context) {
        runCatching {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(launcherIntent, 0)
                .mapNotNull { info ->
                    val activity = info.activityInfo ?: return@mapNotNull null
                    val packageName = activity.packageName?.takeIf {
                        it.isNotBlank() && it != context.packageName
                    } ?: return@mapNotNull null
                    NetraLaunchableApp(
                        packageName = packageName,
                        label = info.loadLabel(context.packageManager).toString().ifBlank { packageName }
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }.getOrDefault(emptyList())
    }
    val isSpeedProfile = settings.weightLatency >= 40f && settings.weightSpeed >= 20f
    val isBalancedProfile = abs(settings.weightStability - 30f) < 0.1f &&
        abs(settings.weightLatency - 25f) < 0.1f &&
        abs(settings.weightPacketLoss - 20f) < 0.1f &&
        abs(settings.weightSpeed - 15f) < 0.1f &&
        abs(settings.weightHistory - 10f) < 0.1f
    val isProtectionProfile = settings.killSwitchEnabled &&
        settings.ipv6Policy == "BLOCK" && settings.weightStability >= 38f && settings.weightSpeed <= 6f
    val isRestrictedProfile = settings.networkProfile == "RESTRICTED" && settings.autoReconnect &&
        abs(settings.weightStability - 35f) < 0.1f &&
        abs(settings.weightLatency - 30f) < 0.1f &&
        abs(settings.weightPacketLoss - 25f) < 0.1f &&
        settings.weightSpeed <= 0.1f &&
        abs(settings.weightHistory - 10f) < 0.1f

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
                        "حالت شبکه محدود پایداری، تأخیر و افت بسته را در اولویت می‌گذارد و اتصال مجدد را روشن می‌کند. پروتکل را جعل یا به‌طور جادویی تبدیل نمی‌کند."
                    } else {
                        "Restricted mode prioritizes stability, latency and loss, and enables reconnect. It does not fabricate or magically convert server protocols."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (strings.isRtl) "ترکیب‌های سازگار در موتور فعلی: VLESS+REALITY با TCP/RAW یا gRPC؛ VLESS با TLS روی WebSocket/gRPC؛ Trojan TLS؛ Shadowsocks؛ و Hysteria2/TUIC روی UDP/QUIC. هیچ‌کدام روی همهٔ اپراتورها تضمین‌شده نیستند."
                    else "Current compatible combinations: VLESS+REALITY over TCP/RAW or gRPC; VLESS with TLS over WebSocket/gRPC; Trojan TLS; Shadowsocks; and Hysteria2/TUIC over UDP/QUIC. None is guaranteed to work on every carrier.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                        label = { Text(if (strings.isRtl) "سرعت" else "Speed", maxLines = 1) },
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
                        label = { Text(if (strings.isRtl) "متعادل" else "Balanced", maxLines = 1) },
                        modifier = Modifier.weight(1f).testTag("profile_balanced")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = isRestrictedProfile,
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    weightStability = 35f,
                                    weightLatency = 30f,
                                    weightPacketLoss = 25f,
                                    weightSpeed = 0f,
                                    weightHistory = 10f,
                                    autoReconnect = true,
                                    smartSelection = true,
                                    networkProfile = "RESTRICTED",
                                    killSwitchEnabled = true,
                                    dnsProtectionEnabled = true,
                                    ipv6Policy = "BLOCK"
                                )
                            }
                        },
                        label = { Text(if (strings.isRtl) "شبکه محدود" else "Restricted", maxLines = 1) },
                        modifier = Modifier.weight(1f).testTag("profile_restricted")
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
                        label = { Text(if (strings.isRtl) "محافظت" else "Protection", maxLines = 1) },
                        modifier = Modifier.weight(1f).testTag("profile_protection")
                    )
                }
            }

            // Restricted networks and TLS ClientHello settings
            SectionHeader(if (strings.isRtl) "سازگاری با شبکه‌های محدود" else "Restricted Network Compatibility")
            SettingsGroup {
                Text(
                    if (strings.isRtl) {
                        "این پروفایل‌ها مسیرهای سازگار را اولویت‌بندی می‌کنند؛ هیچ حالت واحدی روی همه اپراتورها یا هنگام قطع کامل اینترنت بین‌الملل تضمین‌شده نیست."
                    } else {
                        "These profiles prioritize compatible paths; no single mode works on every carrier or during a complete international upstream cutoff."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("AUTO", "RESTRICTED", "TCP_ONLY").forEach { mode ->
                        FilterChip(
                            selected = settings.networkProfile == mode,
                            onClick = { onUpdateSettings { it.copy(networkProfile = mode) } },
                            label = {
                                Text(when (mode) {
                                    "RESTRICTED" -> if (strings.isRtl) "شبکه محدود" else "Restricted"
                                    "TCP_ONLY" -> if (strings.isRtl) "فقط TCP" else "TCP only"
                                    else -> if (strings.isRtl) "خودکار" else "Auto"
                                }, maxLines = 1)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    if (strings.isRtl) {
                        "فقط TCP: سرورهای UDP/QUIC مانند Hysteria2 و TUIC کنار گذاشته می‌شوند. حالت محدود آن‌ها را حذف نمی‌کند، فقط امتیازشان را پایین می‌آورد."
                    } else {
                        "TCP only excludes UDP/QUIC nodes such as Hysteria2 and TUIC. Restricted mode keeps them as fallbacks but lowers their rank."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    if (strings.isRtl) "اثر انگشت TLS ClientHello" else "TLS ClientHello Fingerprint",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("AUTO", "CHROME", "CHROME120", "RANDOM").forEach { fingerprint ->
                        FilterChip(
                            selected = settings.tlsClientFingerprint == fingerprint,
                            onClick = { onUpdateSettings { it.copy(tlsClientFingerprint = fingerprint) } },
                            label = {
                                Text(when (fingerprint) {
                                    "CHROME" -> "Chrome"
                                    "CHROME120" -> "Chrome120"
                                    "RANDOM" -> if (strings.isRtl) "تصادفی" else "Random"
                                    else -> if (strings.isRtl) "خودکار" else "Auto"
                                }, maxLines = 1)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    if (strings.isRtl) {
                        "این گزینه فقط ClientHello اتصال‌های TLS معمولی را تغییر می‌دهد؛ در اتصال‌های REALITY، Concord این انتخاب را اعمال نمی‌کند. SNI، IP یا هویت را جعل نمی‌کند. در حالت خودکار، fingerprint کانفیگ حفظ می‌شود."
                    } else {
                        "This changes only the ClientHello fingerprint for ordinary TLS nodes. Concord does not apply this override to REALITY connections. It does not forge SNI, IP or identity. Auto preserves the profile setting."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Connection
            SectionHeader(strings.secConnection)
            SettingsGroup {
                ToggleRow(strings.autoConnect, settings.autoConnect) { v -> onUpdateSettings { it.copy(autoConnect = v) } }
                Text(
                    text = strings.autoConnectDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp)
                )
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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(strings.dnsProtection, style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = if (strings.isRtl) "DNS در این نسخه همیشه از مسیر تونل عبور می‌کند و قابل خاموش‌کردن نیست؛ برای جلوگیری از نشت DNS، سرور DNS انتخاب‌شده داخل رابط VPN ثبت می‌شود."
                        else "DNS is always routed through the VPN tunnel in this build and cannot be disabled. The selected DNS endpoint is installed on the VPN interface to avoid direct DNS fallback.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(strings.secureStorage, style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = if (strings.isRtl) "ذخیره‌های جدید با AES-256-GCM و Android Keystore رمز می‌شوند. اگر Keystore در دسترس نباشد، ذخیره یا استفاده از اطلاعات حساس متوقف می‌شود. داده‌های قدیمیِ ذخیره‌شده با روش ضعیف، هنگام استفاده به رمزنگاری امن ارتقا می‌یابند."
                        else "New data uses AES-256-GCM with Android Keystore. Sensitive writes and use are refused when Keystore is unavailable. Legacy reversible entries are upgraded to encryption before use.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (strings.isRtl) "برای جلوگیری از بازگشت اینترنت به اتصال مستقیم هنگام توقف یا بسته‌شدن سرویس، قفل دائمی را از تنظیمات Android فعال کنید." else "For OS-enforced lockdown when the app or VPN service stops, enable Android's Always-on VPN and Block connections without VPN options.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        runCatching { context.startActivity(Intent(AndroidSettings.ACTION_VPN_SETTINGS)) }
                            .onFailure { runCatching { context.startActivity(Intent(AndroidSettings.ACTION_SETTINGS)) } }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("open_android_vpn_settings")
                ) {
                    Text(if (strings.isRtl) "تنظیمات قفل VPN در Android" else "Open Android VPN lockdown settings")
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
                            label = {
                                Text(
                                    when (mode) {
                                        "GLOBAL" -> if (strings.isRtl) "سراسری" else "Global"
                                        "BYPASS_LAN" -> if (strings.isRtl) "عبور LAN" else "Bypass LAN"
                                        else -> if (strings.isRtl) "قانون‌محور" else "Rule-based"
                                    }
                                )
                            }
                        )
                    }
                }
                Text(
                    text = when (settings.routingMode) {
                        "GLOBAL" -> if (strings.isRtl) "تمام ترافیک اینترنت از سرور انتخاب‌شده عبور می‌کند." else "All internet traffic uses the selected proxy."
                        "BYPASS_LAN" -> if (strings.isRtl) "شبکه‌های خصوصی و محلی مستقیم می‌مانند؛ سایر مقصدها از VPN عبور می‌کنند." else "Private and local network destinations stay direct; other destinations use the VPN."
                        else -> if (strings.isRtl) "حالت پیش‌فرض قانون‌محور؛ قانون نهایی همهٔ مقصدهای اینترنتی را به سرور انتخاب‌شده می‌فرستد." else "Rule mode; the final catch-all rule routes internet destinations through the selected proxy."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = if (strings.isRtl) "IP خروجی ثابت را نمی‌توان فقط با تغییر کانفیگ روی گوشی تحمیل کرد. IP خروجی را سرور/ارائه‌دهنده تعیین می‌کند؛ ثابت ماندن IP فقط با خروجی ثابت و تحت کنترل همان ارائه‌دهنده ممکن است. قفل‌کردن IP دامنهٔ سرور هم IP خروجی را ثابت نمی‌کند."
                    else "A fixed public exit IP cannot be forced by a client-side config. The exit server/provider determines it; stable egress requires a provider-controlled fixed endpoint. Pinning the proxy host IP does not pin the public exit IP.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                                Text(
                    text = if (strings.isRtl) "برنامه‌های انتخاب‌شده از تونل VPN عبور نمی‌کنند و مستقیماً از اینترنت دستگاه استفاده می‌کنند." else "Selected apps bypass the VPN and use the device's direct network.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        pickedBypassPackages = KillSwitchPolicy.parseBypassPackages(settings.splitTunnelBypassPackages).toSet()
                        showSplitTunnelPicker = true
                    },
                    modifier = Modifier.fillMaxWidth().testTag("open_split_tunnel_picker")
                ) {
                    Text(
                        if (strings.isRtl) "انتخاب برنامه‌ها (" + pickedBypassPackages.size + ")"
                        else "Choose apps (" + pickedBypassPackages.size + " selected)"
                    )
                }
                OutlinedTextField(
                    value = splitInput,
                    onValueChange = { splitInput = it },
                    label = { Text(if (strings.isRtl) "نام بسته‌های اضافی (اختیاری)" else "Additional package names (optional)") },
                    placeholder = { Text("com.example.bank, com.example.local") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        val safePackages = KillSwitchPolicy.parseBypassPackages(splitInput).toSet()
                        pickedBypassPackages = safePackages
                        onUpdateSettings { it.copy(splitTunnelBypassPackages = safePackages.sorted().joinToString(",")) }
                    }
                ) { Text(strings.save) }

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

            SectionHeader(if (strings.isRtl) "معرفی NETRA" else "About NETRA")
            SettingsGroup {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${strings.appTitle}  •  v${com.example.BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (strings.isRtl) {
                                "اتصال امن اندروید با موتور Concord"
                            } else {
                                "Android VPN powered by the Concord engine"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                        Text(
                            text = if (strings.isRtl) {
                                "ساخت ${com.example.BuildConfig.VERSION_CODE}"
                            } else {
                                "Build ${com.example.BuildConfig.VERSION_CODE}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    TextButton(
                        onClick = onOpenHelp,
                        modifier = Modifier.testTag("settings_about_help_button")
                    ) {
                        Text(strings.navHelp, maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (showSplitTunnelPicker) {
        AlertDialog(
            onDismissRequest = { showSplitTunnelPicker = false },
            title = {
                Text(if (strings.isRtl) "برنامه‌های خارج از تونل" else "Apps that bypass the VPN")
            },
            text = {
                Column {
                    Text(
                        if (strings.isRtl) "تیک برنامه‌هایی را بزنید که نباید از VPN عبور کنند. تغییرات فقط پس از ذخیره برای اتصال بعدی اعمال می‌شود."
                        else "Select apps that should not use the VPN. Changes are applied to the next connection after saving.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    if (launcherApps.isEmpty()) {
                        Text(if (strings.isRtl) "برنامهٔ قابل‌نمایشی پیدا نشد." else "No launchable apps were found.")
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                            items(launcherApps, key = { it.packageName }) { app ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = app.packageName in pickedBypassPackages,
                                        onCheckedChange = { checked ->
                                            pickedBypassPackages = if (checked) {
                                                pickedBypassPackages + app.packageName
                                            } else {
                                                pickedBypassPackages - app.packageName
                                            }
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            app.packageName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val packed = pickedBypassPackages.sorted().joinToString(",")
                        splitInput = packed
                        onUpdateSettings { it.copy(splitTunnelBypassPackages = packed) }
                        showSplitTunnelPicker = false
                    }
                ) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showSplitTunnelPicker = false }) {
                    Text(if (strings.isRtl) "انصراف" else "Cancel")
                }
            }
        )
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
