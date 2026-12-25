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
import androidx.compose.foundation.lazy.grid.items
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
    var showAddMenu by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<SourceEntity?>(null) }
    var deletingSource by remember { mutableStateOf<SourceEntity?>(null) }
    var showClipboardDialog by remember { mutableStateOf(false) }
    var revisionTarget by remember { mutableStateOf<SourceEntity?>(null) }

    val filteredSources by remember(sources, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) sources
            else sources.filter {
                it.name.lowercase().contains(q) ||
                    it.url.lowercase().contains(q) ||
                    it.description.lowercase().contains(q) ||
                    it.detectedFormat.lowercase().contains(q)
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
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            val columns = if (maxWidth >= 720.dp) 2 else 1

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1040.dp)
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${strings.sourcesTitle} (${sources.size})",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = onRefreshAll,
                        enabled = !isRefreshing && sources.any { it.sourceType == "URL" && it.enabled },
                        modifier = Modifier.testTag("refresh_all_sources_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshAll)
                    }
                }

                if (isRefreshing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                }

                Spacer(Modifier.height(8.dp))

                // Responsive scrollable action bar
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    item {
                        AssistChip(
                            onClick = { showAddDialog = true },
                            label = { Text(strings.addUrlSource) },
                            leadingIcon = { Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.testTag("add_url_source_button")
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { showClipboardDialog = true },
                            label = { Text(strings.pasteClipboard) },
                            leadingIcon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.testTag("import_clipboard_button")
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { filePicker.launch(arrayOf("text/*", "application/x-yaml", "application/json", "*/*")) },
                            label = { Text(strings.importYamlFile) },
                            leadingIcon = { Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.testTag("import_file_button")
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
                    if (sources.isNotEmpty()) {
                        item {
                            AssistChip(
                                onClick = {
                                    val target = !allEnabled
                                    sources.forEach { if (it.enabled != target) onToggleEnabled(it, target) }
                                },
                                label = {
                                    Text(
                                        when {
                                            allEnabled && strings.isRtl -> "غیرفعال همه"
                                            allEnabled -> "Disable All"
                                            strings.isRtl -> "فعال همه"
                                            else -> "Enable All"
                                        }
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.ToggleOn, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                modifier = Modifier.testTag("toggle_all_sources_chip")
                            )
                        }
                    }
                }

                if (sources.size > 3) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(strings.searchPlaceholder) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sources_search_input")
                    )
                }

                Spacer(Modifier.height(10.dp))

                if (sources.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Rounded.CloudSync,
                        title = strings.emptySourcesTitle,
                        hint = strings.emptySourcesHint,
                        actionLabel = strings.addUrlSource,
                        onAction = { showAddDialog = true }
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(filteredSources, key = { it.id }) { source ->
                            SourceCard(
                                strings = strings,
                                source = source,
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
                }
            }
        }

        // Prominent Add Source FAB for effortless 1-tap access
        FloatingActionButton(
            onClick = { showAddMenu = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
                .testTag("sources_add_fab")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = strings.addUrlSource)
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
private fun SourceCard(
    strings: AppStrings,
    source: SourceEntity,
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
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
            .testTag("source_card_${source.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = source.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        StatusPill(label = source.lastStatus, color = healthColor(source.lastStatus))
                    }
                    Text(
                        text = "${source.sourceType} • ${source.detectedFormat} • $updatedText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = source.enabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("source_toggle_${source.id}")
                )
            }

            if (source.url.isNotBlank()) {
                Text(
                    text = source.url,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${strings.extracted}: ${source.extractedCount}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily))
                Text("${strings.valid}: ${source.validCount}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = YaldaEmerald)
                Text("${strings.duplicates}: ${source.duplicateCount}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = YaldaAmber)
                Text("${strings.invalid}: ${source.invalidCount}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = YaldaRubyBright)
            }

            source.anomalyWarning?.let { warning ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = YaldaAmber, modifier = Modifier.size(16.dp))
                    Text(warning, style = MaterialTheme.typography.bodySmall, color = YaldaAmber)
                }
            }

            source.lastError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = YaldaRubyBright, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (source.url.isNotBlank()) {
                    IconButton(onClick = onCopyUrl) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy URL", modifier = Modifier.size(19.dp))
                    }
                }
                if (source.sourceType == "URL") {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshAll, modifier = Modifier.size(20.dp))
                    }
                }
                IconButton(onClick = onRevisions) {
                    Icon(Icons.Rounded.History, contentDescription = strings.historyRevisions, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = strings.edit, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.delete, tint = YaldaRubyBright, modifier = Modifier.size(20.dp))
                }
            }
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
