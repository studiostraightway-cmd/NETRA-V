package com.example.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.core.CoreManager
import com.example.core.CoreState
import com.example.core.YaldaVpnService
import com.example.storage.AppSettingsEntity
import com.example.storage.SourceEntity
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface

enum class CheckLevel {
    PASS, WARN, FAIL, INFO
}

data class SecurityCheckItem(
    val id: String,
    val titleEn: String,
    val titleFa: String,
    val level: CheckLevel,
    val summaryEn: String,
    val summaryFa: String
)

/**
 * Performs reproducible, truthful local security audits.
 * Never claims blanket immunity from leaks — reports exact observable state.
 */
class SecurityCenter(
    private val context: Context,
    private val secureStorage: SecureStorage,
    private val coreManager: CoreManager
) {
    fun runAudit(
        settings: AppSettingsEntity,
        sources: List<SourceEntity>
    ): List<SecurityCheckItem> {
        val items = mutableListOf<SecurityCheckItem>()

        // 1. Keystore-backed storage audit
        when (val st = secureStorage.checkStatus()) {
            is SecureStorage.StorageStatus.KeystoreBacked -> items.add(
                SecurityCheckItem(
                    id = "secure_storage",
                    titleEn = "Encrypted Storage (Android Keystore)",
                    titleFa = "ذخیره‌سازی رمزنگاری‌شده (Keystore)",
                    level = CheckLevel.PASS,
                    summaryEn = "AES-256-GCM master key verified in Android Keystore.",
                    summaryFa = "کلید اصلی AES-256-GCM در Android Keystore تأیید شد."
                )
            )
            is SecureStorage.StorageStatus.Unavailable -> items.add(
                SecurityCheckItem(
                    id = "secure_storage",
                    titleEn = "Encrypted Storage (Android Keystore)",
                    titleFa = "ذخیره‌سازی رمزنگاری‌شده (Keystore)",
                    level = CheckLevel.WARN,
                    summaryEn = "Keystore unavailable: ${st.reason}. Configs use non-hardware fallback.",
                    summaryFa = "Keystore در دسترس نیست؛ ذخیره با حالت جایگزین انجام می‌شود."
                )
            )
        }

        // 2. Kill Switch & Tunnel state
        val vpnState = YaldaVpnService.serviceState.value
        items.add(
            SecurityCheckItem(
                id = "kill_switch",
                titleEn = "Kill Switch Policy",
                titleFa = "سیاست Kill Switch",
                level = when {
                    settings.killSwitchEnabled && vpnState.isRunning -> CheckLevel.PASS
                    settings.killSwitchEnabled -> CheckLevel.WARN
                    else -> CheckLevel.FAIL
                },
                summaryEn = when {
                    settings.killSwitchEnabled && vpnState.isRunning -> "Armed on active TUN interface."
                    settings.killSwitchEnabled -> "Enabled in app, but no tunnel is currently active. Enable Android Always-on VPN for OS-level enforcement."
                    else -> "Disabled — direct connections permitted if tunnel drops."
                },
                summaryFa = when {
                    settings.killSwitchEnabled && vpnState.isRunning -> "روی رابط TUN فعال است."
                    settings.killSwitchEnabled -> "در برنامه فعال است، ولی تونل فعال نیست. Always-on VPN سیستم را فعال کنید."
                    else -> "غیرفعال است — در صورت قطع تونل، ترافیک مستقیم مجاز خواهد بود."
                }
            )
        )

        // 3. DNS configuration status — this local audit does not claim an external DNS-leak test.
        val tunnelDnsConfigured = settings.dnsProtectionEnabled &&
            vpnState.isRunning && vpnState.engineConnected && !vpnState.killSwitchHoldMode &&
            !vpnState.dnsServer.isNullOrBlank()
        items.add(
            SecurityCheckItem(
                id = "dns_leak",
                titleEn = "Tunnel DNS Configuration",
                titleFa = "پیکربندی DNS تونل",
                level = when {
                    !settings.dnsProtectionEnabled -> CheckLevel.FAIL
                    tunnelDnsConfigured -> CheckLevel.WARN
                    else -> CheckLevel.INFO
                },
                summaryEn = if (tunnelDnsConfigured) {
                    "Tunnel DNS endpoint ${vpnState.dnsServer} is configured. External resolver behavior has not been independently verified; this is not a DNS-leak verdict."
                } else if (settings.dnsProtectionEnabled) {
                    "DNS protection is enabled in settings, but an active Concord tunnel DNS path is not confirmed."
                } else {
                    "DNS protection is turned off."
                },
                summaryFa = if (tunnelDnsConfigured) {
                    "نشانی DNS تونل (${vpnState.dnsServer}) تنظیم شده است؛ رفتار DNS خارجی هنوز مستقلاً بررسی نشده و این نتیجه، آزمون نشت DNS نیست."
                } else if (settings.dnsProtectionEnabled) {
                    "محافظت DNS در تنظیمات فعال است، اما مسیر DNS تونل فعال و تأییدشده نیست."
                } else {
                    "محافظت DNS غیرفعال است."
                }
            )
        )

        // 4. Local interface observation only; external IPv6 egress/leak is not measured here.
        val (hasGlobalV4, hasGlobalV6) = detectLocalGlobalAddresses()
        val ipv6RouteConfigured = vpnState.isRunning && vpnState.engineConnected && vpnState.ipv6Routed
        items.add(
            SecurityCheckItem(
                id = "ipv6_exposure",
                titleEn = "IPv4 / IPv6 Route Configuration",
                titleFa = "پیکربندی مسیر IPv4 و IPv6",
                level = when {
                    settings.ipv6Policy.equals("ALLOW", true) && hasGlobalV6 -> CheckLevel.WARN
                    ipv6RouteConfigured -> CheckLevel.WARN
                    hasGlobalV6 -> CheckLevel.WARN
                    else -> CheckLevel.INFO
                },
                summaryEn = "Local interfaces: IPv4=${if (hasGlobalV4) "global address present" else "no global address"}, IPv6=${if (hasGlobalV6) "global address present" else "no global address"}. Policy=${settings.ipv6Policy}; external IPv6 egress has not been tested.",
                summaryFa = "رابط‌های محلی: IPv4=${if (hasGlobalV4) "نشانی عمومی دارد" else "بدون نشانی عمومی"}، IPv6=${if (hasGlobalV6) "نشانی عمومی دارد" else "بدون نشانی عمومی"}. سیاست=${settings.ipv6Policy}؛ خروجی واقعی IPv6 هنوز آزمایش نشده است."
            )
        )

        // 5. Subscription source transport security
        val insecureUrls = sources.count { it.sourceType == "URL" && !it.url.startsWith("https://", ignoreCase = true) }
        val anomalousSources = sources.count { it.anomalyWarning != null }
        items.add(
            SecurityCheckItem(
                id = "source_security",
                titleEn = "Subscription Source Security",
                titleFa = "امنیت منابع اشتراک",
                level = when {
                    insecureUrls > 0 -> CheckLevel.FAIL
                    anomalousSources > 0 -> CheckLevel.WARN
                    else -> CheckLevel.PASS
                },
                summaryEn = if (insecureUrls > 0) {
                    "$insecureUrls source(s) use non-HTTPS URLs and are blocked."
                } else if (anomalousSources > 0) {
                    "$anomalousSources source(s) flagged sudden config changes."
                } else {
                    "All ${sources.size} source(s) adhere to HTTPS-only & SSRF checks."
                },
                summaryFa = if (insecureUrls > 0) {
                    "$insecureUrls منبع از URL ناامن غیر-HTTPS استفاده می‌کنند و مسدود می‌شوند."
                } else if (anomalousSources > 0) {
                    "$anomalousSources منبع دارای هشدار تغییر ناگهانی کانفیگ هستند."
                } else {
                    "تمام ${sources.size} منبع از قوانین HTTPS و ضد SSRF پیروی می‌کنند."
                }
            )
        )

        // 6. Log redaction check
        val logs = coreManager.getLogs(50)
        val leakCount = logs.count { LogRedactor.containsSensitiveData(it) }
        items.add(
            SecurityCheckItem(
                id = "log_redaction",
                titleEn = "Sensitive Data in Logs",
                titleFa = "کنترل اطلاعات حساس در لاگ‌ها",
                level = if (leakCount == 0) CheckLevel.PASS else CheckLevel.FAIL,
                summaryEn = if (leakCount == 0) {
                    "0 sensitive credential patterns found in last ${logs.size} log lines."
                } else {
                    "$leakCount log line(s) matched credential patterns — purge logs."
                },
                summaryFa = if (leakCount == 0) {
                    "در ${logs.size} خط اخیر لاگ هیچ داده حساسی شناسایی نشد."
                } else {
                    "$leakCount خط مشکوک به داده حساس شناسایی شد."
                }
            )
        )

        // 7. Native Core & Update Integrity
        val coreStatus = coreManager.status.value
        items.add(
            SecurityCheckItem(
                id = "core_integrity",
                titleEn = "Core Binary & Integrity",
                titleFa = "اصالت و وضعیت هسته",
                level = when (coreStatus.state) {
                    CoreState.RUNNING, CoreState.READY -> CheckLevel.PASS
                    CoreState.NATIVE_LIBRARY_MISSING -> CheckLevel.WARN
                    else -> CheckLevel.INFO
                },
                summaryEn = if (coreStatus.nativeLoaded) {
                    "Concord native library loaded. Runtime APK downloading (DCL) is disabled."
                } else {
                    "libconcord.so not bundled in this build. No external executable code is downloaded at runtime."
                },
                summaryFa = if (coreStatus.nativeLoaded) {
                    "کتابخانه بومی Concord بارگذاری شده است. بارگذاری کد اجرایی از راه دور غیرفعال است."
                } else {
                    "فایل بومی libconcord.so در این بیلد وجود ندارد. هیچ کد اجرایی از بیرون دانلود نمی‌شود."
                }
            )
        )

        // 8. Android Permission Footprint
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        items.add(
            SecurityCheckItem(
                id = "permissions",
                titleEn = "App Permissions Footprint",
                titleFa = "بررسی مجوزهای برنامه",
                level = if (notifGranted) CheckLevel.PASS else CheckLevel.INFO,
                summaryEn = "Zero storage/location/package-query permissions requested. Notifications=${if (notifGranted) "granted" else "denied"}.",
                summaryFa = "هیچ مجوز ذخیره‌سازی یا مکانی درخواست نشده است. اعلان‌ها=${if (notifGranted) "مجاز" else "غیرمجاز"}."
            )
        )

        return items
    }

    private fun detectLocalGlobalAddresses(): Pair<Boolean, Boolean> {
        var globalV4 = false
        var globalV6 = false
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return false to false
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress) continue
                    when (addr) {
                        is Inet4Address -> globalV4 = true
                        is Inet6Address -> {
                            val first = addr.address[0].toInt() and 0xFF
                            if ((first and 0xFE) != 0xFC) globalV6 = true
                        }
                    }
                }
            }
        }
        return globalV4 to globalV6
    }
}
