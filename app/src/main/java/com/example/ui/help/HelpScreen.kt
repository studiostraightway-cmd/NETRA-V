package com.example.ui.help

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.YaldaAmber
import com.example.ui.theme.YaldaEmerald
import com.example.ui.theme.YaldaMoonCyan

private data class GuideItem(
    val icon: ImageVector,
    val titleFa: String,
    val titleEn: String,
    val bodyFa: String,
    val bodyEn: String
)

private val guideSections = listOf(
    GuideItem(
        icon = Icons.Rounded.RocketLaunch,
        titleFa = "شروع سریع (۳ مرحله ساده)",
        titleEn = "Quick Start (3 Steps)",
        bodyFa = "۱. وارد بخش «منابع» شوید؛ ۱۲ منبع آماده و عمومی گیت‌هاب از قبل بارگذاری شده‌اند. دکمه به‌روزرسانی را بزنید تا نودها استخراج و حذف تکراری شوند.\n۲. به بخش «سرورها» بروید و «تست گروهی» را بزنید تا تأخیر (RTT)، Jitter و Packet Loss واقعی اندازه‌گیری شوند، سپس «انتخاب هوشمند» را بزنید.\n۳. در داشبورد، دکمه بزرگ اتصال را لمس کنید.",
        bodyEn = "1. Open Sources — 12 curated public GitHub subscriptions are preloaded. Tap Refresh All to fetch, validate, and deduplicate nodes.\n2. Open Servers and tap Probe All to measure real TCP RTT, jitter, and packet loss, then tap Smart Pick.\n3. Return to Dashboard and press the Connect Orb."
    ),
    GuideItem(
        icon = Icons.Rounded.CloudSync,
        titleFa = "مدیریت منابع اشتراک و بازیابی نسخه",
        titleEn = "Managing Sources & Revisions",
        bodyFa = "می‌توانید تعداد نامحدود لینک HTTPS، متن کانفیگ از حافظه (Clipboard) یا فایل YAML/JSON محلی اضافه کنید. هر منبع به‌صورت مستقل پردازش می‌شود تا خطای یک لینک روی بقیه اثر نگذارد. با دکمه «تاریخچه نسخه‌ها» می‌توانید به نسخه قبلی کانفیگ برگردید. توجه: منابع عمومی گیت‌هاب ممکن است به‌سرعت تغییر یا منقضی شوند.",
        bodyEn = "Add unlimited HTTPS URLs, Clipboard text, or local YAML/JSON files. Each source is processed independently so one failing feed never blocks others. Use Revisions to roll back to an earlier snapshot. Note: free public GitHub nodes change frequently and may expire."
    ),
    GuideItem(
        icon = Icons.Rounded.AutoAwesome,
        titleFa = "موتور انتخاب هوشمند (Smart Selector)",
        titleEn = "How Smart Selection Works",
        bodyFa = "برخلاف برنامه‌هایی که فقط پینگ را بررسی می‌کنند، NETRA VPN امتیاز ترکیبی و نرمال‌سازی‌شده محاسبه می‌کند:\n• پایداری اتصال: ۳۰٪\n• تأخیر (Latency): ۲۵٪\n• اتلاف بسته (Packet Loss): ۲۰٪\n• سرعت واقعی: ۱۵٪\n• سابقه موفقیت: ۱۰٪\nدر تنظیمات می‌توانید این وزن‌ها را تغییر دهید. همچنین سرورهای خراب وارد زمان سردشدن (Cooldown) می‌شوند و تعویض مکرر سرور محدود می‌شود.",
        bodyEn = "Instead of ping alone, NETRA VPN computes a normalized score:\n• Stability: 30%\n• Latency: 25%\n• Packet Loss: 20%\n• Throughput Speed: 15%\n• Historical Success: 10%\nYou can adjust all weights in Settings. Failing nodes enter cooldown, and hysteresis prevents rapid flapping."
    ),
    GuideItem(
        icon = Icons.Rounded.Router,
        titleFa = "پورت‌های پروکسی محلی (SOCKS5 / HTTP)",
        titleEn = "Local Proxy Ports (SOCKS5 / HTTP)",
        bodyFa = "در بخش تنظیمات می‌توانید پورت‌های پروکسی محلی را تنظیم کنید:\n• پیش‌فرض SOCKS5: پورت 1080\n• پیش‌فرض HTTP: پورت 8080\nتغییر پورت در بازه مجاز (1024 تا 65535) از اتصال بعدی اعمال می‌شود.",
        bodyEn = "Configure local proxy ports inside Settings:\n• Default SOCKS5: 1080\n• Default HTTP: 8080\nValid ports range from 1024 to 65535 and take effect on the next connection."
    ),
    GuideItem(
        icon = Icons.Rounded.Security,
        titleFa = "امنیت، Kill Switch و محافظت از نشت",
        titleEn = "Security, Kill Switch & Leak Protection",
        bodyFa = "• Kill Switch: هنگام قطع ناگهانی یا تعویض سرور، مسیر مسدودکننده فعال نگه داشته می‌شود.\n• ضد SSRF و HTTPS اجباری: دریافت لینک‌های HTTP یا آدرس‌های داخلی (localhost، 10.x، 192.168.x) مسدود است.\n• رمزنگاری Keystore: کلید اصلی AES-256-GCM در Android Keystore نگهداری می‌شود.\n• پاک‌سازی لاگ: رمزها، UUIDها و توکن‌ها پیش از نمایش یا اشتراک‌گذاری خودکار حذف می‌شوند.",
        bodyEn = "• Kill Switch: Holds a fail-closed TUN route during reconnects.\n• HTTPS & Anti-SSRF: Rejects cleartext HTTP and local/private IPs.\n• Keystore Storage: Uses AES-256-GCM keys inside Android Keystore.\n• Log Redaction: Passwords, UUIDs, and tokens are scrubbed before viewing or sharing."
    ),
    GuideItem(
        icon = Icons.Rounded.Public,
        titleFa = "آمادگی برای محدودیت یا قطع اینترنت بین‌الملل",
        titleEn = "Preparing for Restricted International Connectivity",
        bodyFa = "وقتی هنوز دسترسی دارید، منابع را به‌روزرسانی کنید، نودهای سالم را آزمایش کنید و چند مسیر متفاوت را در دستگاه نگه دارید. NETRA کانفیگ‌های دریافت‌شده را محلی و رمزگذاری‌شده نگه می‌دارد و هنگام اختلال می‌تواند بین نودهای ذخیره‌شده دوباره تلاش کند. IP خروجی فقط وقتی نمایش داده می‌شود که درخواست از SOCKS خود Concord پاسخ بگیرد؛ در صورت شکست، IP اینترنت عادی به‌جای IP VPN نشان داده نمی‌شود. نکته مهم: اگر در زمان محدودیت هیچ مسیر قابل‌دسترسی به سرور خارجی وجود نداشته باشد، هیچ برنامه‌ای صرفاً با نصب روی گوشی نمی‌تواند اینترنت بین‌الملل ایجاد کند. نودهای رایگان ممکن است از کار بیفتند یا ناامن باشند؛ برای بانک، رمزها و اطلاعات حساس از سرور عمومی ناشناس استفاده نکنید.",
        bodyEn = "While access is available, refresh sources, test nodes and keep multiple independent routes stored on the device. NETRA retains fetched configurations locally with encryption and can retry saved nodes during an outage. The exit IP is shown only when a request succeeds through Concord's own SOCKS inbound; a failed check never substitutes the phone's direct IP. Important: if no route to any reachable external server exists during a restriction, an app installed on the phone cannot create international connectivity by itself. Free nodes can fail or be unsafe; do not use unknown public servers for banking, passwords or sensitive data."
    ),
    GuideItem(
        icon = Icons.Rounded.Public,
        titleFa = "نقشه زنده نودها",
        titleEn = "Live Node Map",
        bodyFa = "نقشه پشت کره از داده جغرافیایی آفلاین استفاده می‌کند و کشورهایی را که کانفیگ واردشده دارند با نشانگر نمایش می‌دهد. نشانگر سبز، نود انتخاب‌شده هنگام اتصال را مشخص می‌کند. اگر نام شهر در کانفیگ صریح نباشد، نقطه از مرکز تقریبی کشور استفاده می‌کند؛ این نقشه GPS سرور یا مسیر فیزیکی بسته‌ها را اندازه‌گیری نمی‌کند و برای نمایش به اینترنت یا نقشه‌تایل نیاز ندارد.",
        bodyEn = "The map behind the globe uses bundled offline geographic outlines and marks countries represented in your imported node list. The green marker identifies the selected node while connecting or connected. If a city is not explicitly named in the config, the pin uses an approximate country centroid; the map does not claim to know the server's GPS position or the packets' physical route, and it needs no map tiles or network requests."
    ),
    GuideItem(
        icon = Icons.Rounded.HealthAndSafety,
        titleFa = "عیب‌یابی و گزارش‌ها",
        titleEn = "Diagnostics, Logs & Reports",
        bodyFa = "در بخش «تشخیص» می‌توانید وضعیت واقعی DNS، IPv4، IPv6، اینترنت، تونل و هسته را بررسی کرده و گزارش بی‌نام‌شده را به اشتراک بگذارید. همچنین خروجی CSV و JSON تاریخچه اتصال در تب «گزارش‌ها» در دسترس است.",
        bodyEn = "Use Diagnostics to test live DNS, IPv4, IPv6, internet reachability, TUN, and core health, then share a redacted report. History can be exported as CSV or JSON from the Reports tab."
    ),
    GuideItem(
        icon = Icons.Rounded.Info,
        titleFa = "نکته شفافیت درباره هسته Concord",
        titleEn = "Honest Note on Concord Native Core",
        bodyFa = "برای برقراری تونل واقعی رمزنگاری‌شده، فایل کامپایل‌شده Rust هسته Concord (`libconcord.so`) باید داخل بسته APK (مسیر jniLibs) وجود داشته باشد. تا پیش از افزودن آن، برنامه هیچ ترافیک یا سرعت جعلی نشان نمی‌دهد و تمام ابزارهای مدیریت منبع، تست واقعی، امتیازدهی و امنیت کاملاً قابل استفاده‌اند.",
        bodyEn = "Live encrypted tunneling requires the compiled Rust Concord binary (`libconcord.so`) bundled under `app/src/main/jniLibs/<abi>/`. When absent, the app never displays fake speeds or fake tunnels while keeping all source management, real probing, scoring, security, and diagnostic tools active."
    )
)

@Composable
fun HelpScreen(
    strings: AppStrings,
    onLoadDefaultSources: () -> Unit,
    onOpenLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedIndex by remember { mutableStateOf<Int?>(0) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 14.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                // Hero Help Banner
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                                )
                            ),
                            RoundedCornerShape(24.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
                                    )
                                )
                            )
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HealthAndSafety,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = if (strings.isRtl) "راهنمای جامع NETRA VPN" else "NETRA VPN Help Guide",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (strings.isRtl) "آموزش کار با منابع، امتیازدهی هوشمند، پورت‌ها و امنیت" else "Sources, smart scoring, proxy ports & security FAQ",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                onClick = onLoadDefaultSources,
                                shape = RoundedCornerShape(14.dp),
                                color = YaldaEmerald.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("help_restore_presets_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.CloudSync, contentDescription = null, tint = YaldaEmerald, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(
                                        text = if (strings.isRtl) "بازیابی ۱۲ منبع پیش‌فرض" else "Load 12 Preset Sources",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = YaldaEmerald,
                                        maxLines = 1
                                    )
                                }
                            }
                            Surface(
                                onClick = onOpenLogs,
                                shape = RoundedCornerShape(14.dp),
                                color = YaldaMoonCyan.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("help_view_logs_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Info, contentDescription = null, tint = YaldaMoonCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(
                                        text = if (strings.isRtl) "مشاهده لاگ‌ها" else "View Logs",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = YaldaMoonCyan,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            itemsIndexed(guideSections) { idx, section ->
                val expanded = expandedIndex == idx
                val title = if (strings.isRtl) section.titleFa else section.titleEn
                val body = if (strings.isRtl) section.bodyFa else section.bodyEn
                val accent = when (idx) {
                    0 -> MaterialTheme.colorScheme.primary
                    1 -> YaldaMoonCyan
                    2 -> YaldaEmerald
                    3 -> YaldaAmber
                    else -> MaterialTheme.colorScheme.secondary
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (expanded) 0.88f else 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { expandedIndex = if (expanded) null else idx }
                        .testTag("help_section_$idx")
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(accent.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = section.icon,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (expanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = expanded) {
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
