package com.example.ui.sources

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.diagnostics.ErrorAnalyzer
import com.example.storage.ConfigurationEntity
import com.example.storage.SourceEntity
import com.example.subscriptions.SourceManager
import com.example.ui.components.EmptyStateView
import com.example.ui.components.StatusPill
import com.example.ui.components.healthColor
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.YaldaAmber
import com.example.ui.theme.YaldaEmerald
import com.example.ui.theme.YaldaRubyBright
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SourcesScreen(
    strings: AppStrings,
    sources: List<SourceEntity>,
    revisions: List<ConfigurationEntity>,
    activeNodeCounts: Map<Long, Int> = emptyMap(),
    isRefreshing: Boolean,
    onAddUrl: (name: String, desc: String, url: String) -> Unit,
    onUpdateSource: (SourceEntity, name: String, desc: String, url: String) -> Unit,
    onImportText: (name: String, desc: String, sourceType: String, content: String) -> Unit,
    onToggleEnabled: (SourceEntity, Boolean) -> Unit,
    onDeleteSource: (SourceEntity) -> Unit,
    onRefreshSource: (SourceEntity) -> Unit,
    onRefreshAll: () -> Unit,
    onRestorePresets: () -> Unit,
    onLoadRevisions: (Long) -> Unit,
    onRollback: (sourceId: Long, configId: Long) -> Unit,
    batchSyncResults: List<SourceManager.SourceSyncResult>? = null,
    onDismissBatchSyncReport: () -> Unit = {},
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = remember(context) {
        context.getSystemService(ClipboardManager::class.java)
    }

    var searchQuery by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf("ALL") }
    var showAddMenu by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<SourceEntity?>(null) }
    var deletingSource by remember { mutableStateOf<SourceEntity?>(null) }
    var showClipboardDialog by remember { mutableStateOf(false) }
    var revisionTarget by remember { mutableStateOf<SourceEntity?>(null) }

    val filteredSources by remember(sources, searchQuery, sourceFilter) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            sources.filter { source ->
                val matchesSearch = q.isEmpty() ||
                    source.name.lowercase().contains(q) ||
                    source.url.lowercase().contains(q) ||
                    source.description.lowercase().contains(q) ||
                    source.detectedFormat.lowercase().contains(q)
                val hasWarning = !source.lastError.isNullOrBlank() ||
                    !source.anomalyWarning.isNullOrBlank() ||
                    source.lastStatus.uppercase() in setOf("WARNING", "ERROR")
                val matchesFilter = when (sourceFilter) {
                    "ENABLED" -> source.enabled
                    "ATTENTION" -> hasWarning
                    else -> true
                }
                matchesSearch && matchesFilter
            }
        }
    }

    val allEnabled by remember(sources) {
        derivedStateOf { sources.isNotEmpty() && sources.all { it.enabled } }
    }

    fun readClipboardText(): String = runCatching {
        clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull().orEmpty()

    fun copyToClipboard(label: String, text: String) {
        runCatching {
            clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        }
        onNotify(if (strings.isRtl) "لینک منبع کپی شد" else "Source URL copied")
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { content ->
                val displayName = uri.lastPathSegment?.substringAfterLast('/')?.take(60) ?: "Imported File"
                onImportText(displayName, "Local YAML/Config File", "FILE", content)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 760.dp).align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = strings.sourcesTitle,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (strings.isRtl) "مدیریت سادهٔ لینک‌ها و فایل‌های کانفیگ" else "Manage subscription links and local config files",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onRefreshAll,
                        enabled = !isRefreshing && sources.any { it.sourceType == "URL" && it.enabled },
                        modifier = Modifier.testTag("refresh_all_sources_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshAll)
                    }
                }
            }

            if (isRefreshing) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SourceSummaryTile(
                        label = if (strings.isRtl) "کل منابع" else "Total",
                        value = sources.size.toString(),
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.primary
                    )
                    SourceSummaryTile(
                        label = if (strings.isRtl) "فعال" else "Enabled",
                        value = sources.count { it.enabled }.toString(),
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.tertiary
                    )
                    SourceSummaryTile(
                        label = if (strings.isRtl) "نیازمند بررسی" else "Attention",
                        value = sources.count {
                            !it.lastError.isNullOrBlank() ||
                                !it.anomalyWarning.isNullOrBlank() ||
                                it.lastStatus.uppercase() in setOf("WARNING", "ERROR")
                        }.toString(),
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.error
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Icon(
                                    Icons.Rounded.AddLink,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(12.dp).size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (strings.isRtl) "منبع جدید اضافه کنید" else "Add a new source",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = if (strings.isRtl) "افزودن لینک یا ورود از روش‌های دیگر" else "Add a link or import from another source",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.92f)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showAddDialog = true },
                                modifier = Modifier.weight(1f).testTag("add_url_source_button")
                            ) {
                                Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(strings.addUrlSource, maxLines = 1)
                            }
                            TextButton(
                                onClick = { showAddMenu = true },
                                modifier = Modifier.weight(1f).testTag("sources_add_fab")
                            ) {
                                Text(if (strings.isRtl) "روش‌های دیگر" else "Other methods", maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (sources.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(strings.searchPlaceholder) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("sources_search_input")
                    )
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = sourceFilter == "ALL",
                            onClick = { sourceFilter = "ALL" },
                            label = { Text(if (strings.isRtl) "همه" else "All") },
                            modifier = Modifier.testTag("source_filter_all")
                        )
                        FilterChip(
                            selected = sourceFilter == "ENABLED",
                            onClick = { sourceFilter = "ENABLED" },
                            label = { Text(if (strings.isRtl) "فعال" else "Enabled") },
                            modifier = Modifier.testTag("source_filter_enabled")
                        )
                        FilterChip(
                            selected = sourceFilter == "ATTENTION",
                            onClick = { sourceFilter = "ATTENTION" },
                            label = { Text(if (strings.isRtl) "نیازمند بررسی" else "Attention") },
                            modifier = Modifier.testTag("source_filter_attention")
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (strings.isRtl) "فهرست منابع" else "Your sources",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        AssistChip(
                            onClick = {
                                val target = !allEnabled
                                sources.forEach { if (it.enabled != target) onToggleEnabled(it, target) }
                            },
                            label = {
                                Text(
                                    when {
                                        allEnabled && strings.isRtl -> "غیرفعال‌کردن همه"
                                        allEnabled -> "Disable all"
                                        strings.isRtl -> "فعال‌کردن همه"
                                        else -> "Enable all"
                                    }
                                )
                            },
                            leadingIcon = { Icon(Icons.Rounded.ToggleOn, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.testTag("toggle_all_sources_chip")
                        )
                    }
                }
                if (filteredSources.isEmpty()) {
                    item {
                        EmptyStateView(
                            icon = Icons.Rounded.Search,
                            title = if (strings.isRtl) "موردی پیدا نشد" else "No matching sources",
                            hint = if (strings.isRtl) "عبارت جست‌وجو یا فیلتر را تغییر دهید." else "Try another search or filter.",
                            actionLabel = if (strings.isRtl) "نمایش همه" else "Show all",
                            onAction = {
                                searchQuery = ""
                                sourceFilter = "ALL"
                            }
                        )
                    }
                } else {
                    items(filteredSources, key = { it.id }) { source ->
                        SourceCard(
                            strings = strings,
                            source = source,
                            activeNodeCount = activeNodeCounts[source.id] ?: 0,
                            onToggle = { onToggleEnabled(source, it) },
                            onRefresh = { onRefreshSource(source) },
                            onCopyUrl = { copyToClipboard(source.name, source.url) },
                            onEdit = { editingSource = source },
                            onRevisions = {
                                revisionTarget = source
                                onLoadRevisions(source.id)
                            },
                            onDelete = { deletingSource = source }
                        )
                    }
                }
            } else {
                item {
                    EmptyStateView(
                        icon = Icons.Rounded.CloudSync,
                        title = strings.emptySourcesTitle,
                        hint = strings.emptySourcesHint,
                        actionLabel = strings.addUrlSource,
                        onAction = { showAddMenu = true }
                    )
                }
                item {
                    AssistChip(
                        onClick = onRestorePresets,
                        label = { Text(strings.restorePresets) },
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("restore_presets_button")
                    )
                }
            }
        }
    }

    if (showAddMenu) {
        AlertDialog(
            onDismissRequest = { showAddMenu = false },
            title = { Text(if (strings.isRtl) "افزودن منبع جدید" else "Add New Source") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AddMethodRow(
                        icon = Icons.Rounded.AddLink,
                        title = strings.addUrlSource,
                        subtitle = if (strings.isRtl) "لینک اشتراک HTTPS (Clash / V2Ray / Base64)" else "HTTPS subscription link (Clash / V2Ray / Base64)",
                        onClick = {
                            showAddMenu = false
                            showAddDialog = true
                        }
                    )
                    AddMethodRow(
                        icon = Icons.Rounded.ContentPaste,
                        title = strings.pasteClipboard,
                        subtitle = if (strings.isRtl) "درج مستقیم متن کانفیگ یا لینک‌های VLESS/VMess/Trojan" else "Paste YAML or VLESS/VMess/Trojan/SS URIs",
                        onClick = {
                            showAddMenu = false
                            showClipboardDialog = true
                        }
                    )
                    AddMethodRow(
                        icon = Icons.Rounded.FileOpen,
                        title = strings.importYamlFile,
                        subtitle = if (strings.isRtl) "انتخاب فایل YAML / JSON / TXT از حافظه" else "Pick local YAML / JSON / TXT config file",
                        onClick = {
                            showAddMenu = false
                            filePicker.launch(arrayOf("text/*", "application/x-yaml", "application/json", "*/*"))
                        }
                    )
                    AddMethodRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = strings.restorePresets,
                        subtitle = if (strings.isRtl) "افزودن ۱۲ منبع عمومی و منتخب گیت‌هاب" else "Load 12 curated public GitHub feeds",
                        onClick = {
                            showAddMenu = false
                            onRestorePresets()
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddMenu = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showAddDialog) {
        UrlSourceDialog(
            strings = strings,
            title = strings.addUrlSource,
            initialName = "",
            initialDesc = "",
            initialUrl = "",
            showUrlField = true,
            onPasteUrl = ::readClipboardText,
            onDismiss = { showAddDialog = false },
            onConfirm = { name, desc, url ->
                showAddDialog = false
                onAddUrl(name, desc, url)
            }
        )
    }

    editingSource?.let { src ->
        UrlSourceDialog(
            strings = strings,
            title = strings.edit,
            initialName = src.name,
            initialDesc = src.description,
            initialUrl = src.url,
            showUrlField = src.sourceType == "URL",
            onPasteUrl = ::readClipboardText,
            onDismiss = { editingSource = null },
            onConfirm = { name, desc, url ->
                editingSource = null
                onUpdateSource(src, name, desc, url)
            }
        )
    }

    deletingSource?.let { src ->
        AlertDialog(
            onDismissRequest = { deletingSource = null },
            title = { Text(strings.delete) },
            text = {
                Text(
                    if (strings.isRtl) "آیا مطمئن هستید که منبع «${src.name}» و نودهای آن حذف شوند؟"
                    else "Delete source '${src.name}' and all its imported nodes?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        deletingSource = null
                        onDeleteSource(src)
                    },
                    modifier = Modifier.testTag("confirm_delete_source")
                ) { Text(strings.delete) }
            },
            dismissButton = {
                TextButton(onClick = { deletingSource = null }) { Text(strings.cancel) }
            }
        )
    }

    if (showClipboardDialog) {
        var name by remember { mutableStateOf(if (strings.isRtl) "کانفیگ دستی" else "Clipboard Config") }
        var body by remember { mutableStateOf(readClipboardText()) }
        AlertDialog(
            onDismissRequest = { showClipboardDialog = false },
            title = { Text(strings.pasteClipboard) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(strings.sourceNameLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("YAML / VLESS / VMess / Trojan / SS / Base64") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clipboard_content_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClipboardDialog = false
                        onImportText(name, "Clipboard import", "CLIPBOARD", body)
                    },
                    enabled = body.isNotBlank(),
                    modifier = Modifier.testTag("confirm_clipboard_import")
                ) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showClipboardDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    revisionTarget?.let { src ->
        AlertDialog(
            onDismissRequest = { revisionTarget = null },
            title = { Text("${strings.historyRevisions}: ${src.name}") },
            text = {
                if (revisions.isEmpty()) {
                    Text(strings.neverUpdated)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        revisions.take(8).forEach { rev ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "v${rev.version} • ${rev.format}" + if (rev.isActive) " (Active)" else "",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            text = rev.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (!rev.isActive) {
                                        TextButton(onClick = { onRollback(src.id, rev.id) }) {
                                            Text(strings.rollback)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { revisionTarget = null }) { Text(strings.cancel) }
            }
        )
    }

    batchSyncResults?.let { results ->
        AlertDialog(
            onDismissRequest = onDismissBatchSyncReport,
            title = {
                val okCount = results.count { it.success }
                Text(
                    if (strings.isRtl) "گزارش به‌روزرسانی ($okCount/${results.size} موفق)"
                    else "Sync Report ($okCount/${results.size} succeeded)"
                )
            },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results.size) { idx ->
                        val r = results[idx]
                        val insight = r.error?.let { ErrorAnalyzer.analyze(it) }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(r.sourceName, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    StatusPill(if (r.success) "OK" else "ERROR", healthColor(if (r.success) "OK" else "ERROR"))
                                }
                                r.report?.let { rep ->
                                    Text(
                                        "${rep.detectedFormat} • ${strings.valid}: ${rep.validNodes.size} • ${strings.duplicates}: ${rep.duplicateCount} • ${strings.invalid}: ${rep.invalidEntries.size}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                insight?.let {
                                    Text(
                                        text = if (strings.isRtl) "${it.titleFa}: ${it.hintFa}" else "${it.titleEn}: ${it.hintEn}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = YaldaRubyBright
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = onDismissBatchSyncReport) {
                    Text(if (strings.isRtl) "بستن" else "Close")
                }
            }
        )
    }
}

@Composable
private fun AddMethodRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.68f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SourceSummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: androidx.compose.ui.graphics.Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = accent ?: MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SourceCard(
    strings: AppStrings,
    source: SourceEntity,
    activeNodeCount: Int,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onCopyUrl: () -> Unit,
    onEdit: () -> Unit,
    onRevisions: () -> Unit,
    onDelete: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val updatedText = if (source.lastUpdatedAt > 0L) fmt.format(Date(source.lastUpdatedAt)) else strings.neverUpdated
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f), RoundedCornerShape(20.dp))
            .testTag("source_card_${source.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = source.sourceType,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = source.detectedFormat,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    StatusPill(label = source.lastStatus, color = healthColor(source.lastStatus))
                    Switch(
                        checked = source.enabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.testTag("source_toggle_${source.id}")
                    )
                }
            }

            if (source.url.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = source.url,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onCopyUrl) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = if (strings.isRtl) "کپی لینک" else "Copy link")
                        }
                    }
                }
            }

            if (source.description.isNotBlank()) {
                Text(
                    text = source.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SourceMetric(strings.extracted, source.extractedCount, Modifier.weight(1f))
                SourceMetric(strings.valid, source.validCount, Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                SourceMetric(strings.duplicates, source.duplicateCount, Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
                SourceMetric(strings.invalid, source.invalidCount, Modifier.weight(1f), if (source.invalidCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = if (strings.isRtl) {
                    "نود فعال برای اتصال: $activeNodeCount از حداکثر ۳۰  •  کانفیگ معتبر در منبع: ${source.validCount}"
                } else {
                    "Active for connection: $activeNodeCount / 30 max  •  Valid configs in feed: ${source.validCount}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("source_active_node_count_${source.id}")
            )

            source.anomalyWarning?.let { warning ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(17.dp))
                    Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            source.lastError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = updatedText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (source.sourceType == "URL") {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshAll)
                        }
                    }
                    IconButton(onClick = onRevisions) {
                        Icon(Icons.Rounded.History, contentDescription = strings.historyRevisions)
                    }
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Rounded.Edit, contentDescription = strings.edit)
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.delete, tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceMetric(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
    accent: androidx.compose.ui.graphics.Color? = null
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = accent ?: MaterialTheme.colorScheme.primary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UrlSourceDialog(
    strings: AppStrings,
    title: String,
    initialName: String,
    initialDesc: String,
    initialUrl: String,
    showUrlField: Boolean,
    onPasteUrl: () -> String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, desc: String, url: String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var desc by remember { mutableStateOf(initialDesc) }
    var url by remember { mutableStateOf(initialUrl) }
    val trimmedUrl = url.trim()
    val urlError = when {
        !showUrlField || trimmedUrl.isEmpty() -> null
        !trimmedUrl.startsWith("https://", ignoreCase = true) -> {
            if (strings.isRtl) "فقط لینک‌های امن HTTPS پشتیبانی می‌شوند." else "Only secure HTTPS URLs are allowed."
        }
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.sourceNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("source_name_input")
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(strings.sourceDescLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (showUrlField) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text(strings.sourceUrlLabel) },
                        placeholder = { Text("https://raw.githubusercontent.com/...") },
                        isError = urlError != null,
                        supportingText = urlError?.let { msg -> { Text(msg) } },
                        trailingIcon = {
                            IconButton(onClick = { url = onPasteUrl().trim() }) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = strings.pasteClipboard)
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("source_url_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.ifBlank { "Subscription" }, desc, trimmedUrl) },
                enabled = !showUrlField || (trimmedUrl.isNotBlank() && urlError == null),
                modifier = Modifier.testTag("save_source_button")
            ) { Text(strings.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}
