package com.example.configuration

import androidx.room.withTransaction
import com.example.security.LogRedactor
import com.example.security.SecureStoragePort
import com.example.storage.ConfigurationEntity
import com.example.storage.ExcludedServerEntity
import com.example.storage.ServerEntity
import com.example.storage.ServerHealthEntity
import com.example.storage.SourceEntity
import com.example.storage.YaldaDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Coordinates atomic storage of sources, versioned encrypted configurations,
 * deduplicated servers, and configuration rollback.
 */
class ConfigRepository(
    private val db: YaldaDatabase,
    private val secureStorage: SecureStoragePort
) {
    companion object {
        const val MAX_CONFIG_BYTES = 5 * 1024 * 1024
    }
    val sources: Flow<List<SourceEntity>> = db.sourceDao().observeAll()
        .map { rows -> decryptSourcesForView(rows) }
        .flowOn(Dispatchers.IO)
    val servers: Flow<List<ServerEntity>> = db.serverDao().observeAll()

    /**
     * Source URLs can contain private subscription tokens. Decrypt them only for in-memory
     * use and lazily upgrade legacy plaintext/Base64 rows before exposing them to the fetcher.
     */
    private suspend fun decryptSourcesForView(rows: List<SourceEntity>): List<SourceEntity> {
        val result = ArrayList<SourceEntity>(rows.size)
        for (row in rows) result += decryptSourceForView(row)
        return result
    }

    private suspend fun decryptSourceForView(source: SourceEntity): SourceEntity {
        val stored = source.url.trim()
        if (stored.isEmpty()) return source
        val plaintext = runCatching { secureStorage.decrypt(stored) }.getOrNull()
            ?: return source.copy(
                url = "",
                lastStatus = "ERROR",
                lastError = "Android Keystore could not decrypt this source URL."
            )
        if (!secureStorage.isEncryptedValue(stored)) {
            val encrypted = runCatching { secureStorage.encrypt(plaintext) }.getOrNull()
                ?: return source.copy(
                    url = "",
                    lastStatus = "ERROR",
                    lastError = "Android Keystore unavailable; source URL was not exposed to network fetching."
                )
            db.sourceDao().updateUrl(source.id, stored, encrypted)
        }
        return source.copy(url = plaintext)
    }

    fun observeRevisions(sourceId: Long): Flow<List<ConfigurationEntity>> =
        db.configurationDao().observeBySource(sourceId)

    suspend fun getAllSources(): List<SourceEntity> =
        decryptSourcesForView(db.sourceDao().getAll())
    suspend fun getAllServers(): List<ServerEntity> = db.serverDao().getAll()
    suspend fun getServerById(id: Long): ServerEntity? = db.serverDao().getById(id)
    suspend fun getSourceById(id: Long): SourceEntity? =
        db.sourceDao().getById(id)?.let { decryptSourceForView(it) }

    suspend fun addSource(
        name: String,
        description: String,
        sourceType: String,
        url: String,
        autoUpdate: Boolean = true,
        updateIntervalHours: Int = 6
    ): Long {
        return db.sourceDao().insert(
            SourceEntity(
                name = name.trim().ifEmpty { "Subscription" }.take(80),
                description = description.trim().take(240),
                sourceType = sourceType,
                url = url.trim().let { if (it.isBlank()) "" else secureStorage.encrypt(it) },
                enabled = true,
                autoUpdate = autoUpdate,
                updateIntervalHours = updateIntervalHours.coerceIn(1, 168),
                lastStatus = "PENDING"
            )
        )
    }

    suspend fun updateSourceMetadata(source: SourceEntity) {
        val url = source.url.trim().let { if (it.isBlank()) "" else secureStorage.encrypt(it) }
        db.sourceDao().update(source.copy(url = url))
    }

    suspend fun setSourceEnabled(sourceId: Long, enabled: Boolean) {
        db.sourceDao().setEnabled(sourceId, enabled)
    }

    suspend fun deleteSource(sourceId: Long) {
        db.sourceDao().deleteById(sourceId)
    }

    /**
     * Inserts missing curated preset URL sources without duplicating existing ones.
     * Returns number of newly added sources.
     */
    suspend fun restoreDefaultSources(): Int {
        val existingUrls = getAllSources().map { it.url.trim().lowercase() }.toSet()
        var added = 0
        for (preset in com.example.subscriptions.DefaultSources.presets) {
            if (preset.url.trim().lowercase() !in existingUrls) {
                db.sourceDao().insert(
                    SourceEntity(
                        name = preset.name,
                        description = preset.description,
                        sourceType = "URL",
                        url = secureStorage.encrypt(preset.url),
                        enabled = true,
                        autoUpdate = true,
                        updateIntervalHours = 6,
                        lastStatus = "PENDING",
                        detectedFormat = preset.category
                    )
                )
                added++
            }
        }
        return added
    }

    /**
     * Adds NETRA Select feeds on existing installations without replacing user sources.
     * Feed URLs are encrypted with Android Keystore like all other subscription URLs.
     */
    suspend fun ensureNetraSelectSources(): Int {
        val curated = com.example.subscriptions.DefaultSources.presets.filter {
            it.name.startsWith("NETRA Select")
        }
        val existingUrls = getAllSources().map { it.url.trim().lowercase() }.toSet()
        var added = 0
        for (preset in curated) {
            if (preset.url.trim().lowercase() !in existingUrls) {
                db.sourceDao().insert(
                    SourceEntity(
                        name = preset.name,
                        description = preset.description,
                        sourceType = "URL",
                        url = secureStorage.encrypt(preset.url),
                        enabled = true,
                        autoUpdate = true,
                        updateIntervalHours = 6,
                        lastStatus = "PENDING",
                        detectedFormat = preset.category
                    )
                )
                added++
            }
        }
        return added
    }

    suspend fun ensureDefaultSourcesIfEmpty(): Int {
        return if (getAllSources().isEmpty()) {
            restoreDefaultSources()
        } else 0
    }

    /**
     * Parses, validates, deduplicates, stores a new immutable config revision (encrypted at rest),
     * and atomically updates the source's servers without affecting other sources.
     */
    suspend fun ingestRawConfig(
        sourceId: Long,
        rawContent: String,
        allowAnomalyOverride: Boolean = false,
        nodeSelector: (suspend (List<ParsedNode>) -> NodeSelectionResult)? = null
    ): ParseReport {
        val source = db.sourceDao().getById(sourceId)
            ?: throw IllegalArgumentException("Source $sourceId not found")
        val existingOtherFingerprints = db.serverDao().getAll()
            .filter { it.sourceId != sourceId }
            .map { it.fingerprint }
            .toSet()
        val previousConfig = db.configurationDao().getLatest(sourceId)

        val inputBytes = rawContent.toByteArray(Charsets.UTF_8).size
        require(inputBytes in 1..MAX_CONFIG_BYTES) {
            "Configuration is empty or exceeds the " + (MAX_CONFIG_BYTES / 1024 / 1024) + " MiB safety limit."
        }

        // Large subscriptions can contain thousands of records. Keep CPU parsing off
        // the UI dispatcher so importing a large source does not freeze the app.
        val report = withContext(Dispatchers.Default) {
            ConfigParser.parse(
                raw = rawContent,
                existingFingerprints = existingOtherFingerprints,
                previousValidCount = source.validCount,
                previousBytes = previousConfig?.byteSize ?: 0
            )
        }

        val excludedFingerprints = db.serverDao().getExcludedFingerprints().toSet()
        val availableNodes = report.validNodes.filterNot { it.fingerprint in excludedFingerprints }

        val now = System.currentTimeMillis()
        val acceptance = SourceUpdatePolicy.evaluate(report, source.validCount, allowAnomalyOverride)
        if (!acceptance.accepted) {
            val reason = LogRedactor.redact(
                acceptance.reason ?: "Configuration update rejected."
            ).take(240)
            db.sourceDao().update(
                source.copy(
                    lastUpdatedAt = now,
                    lastStatus = "WARNING",
                    lastError = reason,
                    detectedFormat = report.detectedFormat.name,
                    extractedCount = report.extractedNodes.size,
                    duplicateCount = report.duplicateCount,
                    invalidCount = report.invalidEntries.size,
                    incompleteCount = report.incompleteCount,
                    lastContentHash = report.contentHash,
                    anomalyWarning = reason
                    // validCount remains the count from the last accepted revision.
                )
            )
            return report.copy(anomalyWarning = reason)
        }

        // Only probe after the source update passes anomaly protection. This avoids spending
        // time on suspicious feeds and keeps the previous last-known-good source untouched.
        val existingBeforeSelection = db.serverDao().getBySource(sourceId)
        val selection = nodeSelector?.let { selector ->
            // Grouping, sampling and ranking a very large feed is CPU work; never do it on
            // the Android UI dispatcher. Individual DNS/socket probes switch to Dispatchers.IO.
            withContext(Dispatchers.Default) { selector(availableNodes) }
        }
        val lastKnownGood = if (selection?.warning != null) {
            existingBeforeSelection.filter {
                it.isLastSuccessful || it.healthStatus == "HEALTHY"
            }.sortedWith(
                compareByDescending<ServerEntity> { it.isLastSuccessful }
                    .thenByDescending { it.compositeScore }
                    .thenBy { it.latencyMs ?: Int.MAX_VALUE }
            ).take(30)
        } else emptyList()
        val hasOnlyUnverifiedFallbacks = selection?.selected?.isNotEmpty() == true &&
            selection.selected.all { !it.wasTested }
        val newNodeLimit = if (lastKnownGood.isNotEmpty() && hasOnlyUnverifiedFallbacks) 5 else 30
        val selected = when {
            selection != null -> selection.selected.take(newNodeLimit)
            else -> availableNodes.take(30).map { node ->
                SelectedNode(node = node, wasTested = false, rationale = "Retained by safety cap; no network preflight requested.")
            }
        }
        val retainedNodes = selected.map { it.node }
        if (nodeSelector != null && retainedNodes.isEmpty()) {
            val reason = selection?.warning ?: "No candidate passed the network preflight; the previous active node list was preserved."
            val failedContentBytes = rawContent.toByteArray(Charsets.UTF_8).size
            val failedVersion = (db.configurationDao().getMaxVersion(sourceId) ?: 0) + 1
            val encryptedFailedContent = secureStorage.encrypt(rawContent)
            db.withTransaction {
                // Keep the failed refresh for inspection/rollback, but do NOT deactivate the
                // last working revision or replace its active server list.
                db.configurationDao().insert(
                    ConfigurationEntity(
                        sourceId = sourceId,
                        version = failedVersion,
                        format = report.detectedFormat.name,
                        encryptedContent = encryptedFailedContent,
                        contentHash = report.contentHash,
                        byteSize = failedContentBytes,
                        isActive = false,
                        summary = "Not activated: no candidate passed endpoint preflight; previous active nodes preserved.",
                        createdAt = now
                    )
                )
                db.sourceDao().update(
                    source.copy(
                        lastUpdatedAt = now,
                        lastStatus = "WARNING",
                        lastError = LogRedactor.redact(reason).take(240),
                        detectedFormat = report.detectedFormat.name,
                        extractedCount = report.extractedNodes.size,
                        duplicateCount = report.duplicateCount,
                        invalidCount = report.invalidEntries.size,
                        incompleteCount = report.incompleteCount,
                        lastContentHash = report.contentHash
                    )
                )
            }
            return report.copy(
                validNodes = emptyList(),
                selectionSummary = (selection?.summary ?: reason) + " • Stored as an inactive encrypted revision; previous active nodes preserved.",
                activeNodeCount = existingBeforeSelection.size
            )
        }
        val retainedFingerprints = retainedNodes.map { it.fingerprint }.toSet()
        val preservedFingerprints = lastKnownGood
            .filterNot { it.fingerprint in retainedFingerprints }
            .take((30 - retainedNodes.size).coerceAtLeast(0))
            .map { it.fingerprint }
            .toSet()
        val totalRetainedCount = retainedNodes.size + preservedFingerprints.size
        val selectedByFingerprint = selected.associateBy { it.node.fingerprint }

        val byteSize = rawContent.toByteArray(Charsets.UTF_8).size
        val nextVersion = (db.configurationDao().getMaxVersion(sourceId) ?: 0) + 1
        val encryptedPayload = secureStorage.encrypt(rawContent)

        db.withTransaction {
            db.configurationDao().deactivateAllForSource(sourceId)
            db.configurationDao().insert(
                ConfigurationEntity(
                    sourceId = sourceId,
                    version = nextVersion,
                    format = report.detectedFormat.name,
                    encryptedContent = encryptedPayload,
                    contentHash = report.contentHash,
                    byteSize = byteSize,
                    isActive = true,
                    summary = "${totalRetainedCount} active (${retainedNodes.size} new + ${preservedFingerprints.size} last-known-good) of ${availableNodes.size} valid; ${report.duplicateCount} dup, ${report.invalidEntries.size} invalid",
                    createdAt = now
                )
            )

            // Replace only this source's servers while preserving health metrics for matching fingerprints
            val existingThisSource = db.serverDao().getBySource(sourceId).associateBy { it.fingerprint }
            val incomingFingerprints = retainedNodes.map { it.fingerprint }.toSet() + preservedFingerprints

            for ((fp, oldServer) in existingThisSource) {
                if (fp !in incomingFingerprints) {
                    db.serverDao().deleteById(oldServer.id)
                }
            }

            for (node in retainedNodes) {
                val probe = selectedByFingerprint[node.fingerprint]
                val existing = existingThisSource[node.fingerprint]
                if (existing != null) {
                    val updated = existing.copy(
                        name = node.name,
                        host = node.host,
                        port = node.port,
                        countryCode = node.countryCode,
                        countryName = node.countryName,
                        network = node.network,
                        tlsEnabled = node.tlsEnabled,
                        encryptedRawConfig = secureStorage.encrypt(node.rawConfig),
                        selectionRationale = probe?.rationale ?: existing.selectionRationale
                    )
                    val withHealth = when {
                        probe?.wasTested == true -> updated.copy(
                            healthStatus = probe.healthStatus,
                            latencyMs = probe.latencyMs,
                            jitterMs = probe.jitterMs,
                            packetLossPct = probe.packetLossPct,
                            dnsMs = probe.dnsMs,
                            stabilityScore = probe.stabilityScore,
                            successRate = probe.successRate,
                            compositeScore = probe.stabilityScore,
                            lastTestedAt = probe.testedAt,
                            consecutiveFailures = if (probe.healthStatus == "UNREACHABLE") existing.consecutiveFailures + 1 else 0,
                            cooldownUntil = if (probe.healthStatus == "UNREACHABLE") System.currentTimeMillis() + 90_000L else 0L
                        )
                        probe != null && !probe.wasTested && !existing.isLastSuccessful -> updated.copy(
                            healthStatus = "UNKNOWN",
                            latencyMs = null,
                            jitterMs = null,
                            packetLossPct = null,
                            dnsMs = null,
                            stabilityScore = 0f,
                            compositeScore = 0f,
                            lastTestedAt = 0L
                        )
                        else -> updated
                    }
                    db.serverDao().update(withHealth)
                    if (probe?.wasTested == true) {
                        db.serverHealthDao().insert(
                            ServerHealthEntity(
                                serverId = existing.id,
                                status = probe.healthStatus,
                                latencyMs = probe.latencyMs,
                                jitterMs = probe.jitterMs,
                                packetLossPct = probe.packetLossPct,
                                dnsMs = probe.dnsMs,
                                downloadMbps = null,
                                uploadMbps = null,
                                success = probe.successRate > 0f,
                                errorReason = probe.rationale,
                                testedAt = probe.testedAt
                            )
                        )
                    }
                } else {
                    val health = probe
                    val insertedId = db.serverDao().insertIgnore(
                        ServerEntity(
                            sourceId = sourceId,
                            fingerprint = node.fingerprint,
                            name = node.name,
                            protocol = node.protocol.name,
                            host = node.host,
                            port = node.port,
                            countryCode = node.countryCode,
                            countryName = node.countryName,
                            network = node.network,
                            tlsEnabled = node.tlsEnabled,
                            encryptedRawConfig = secureStorage.encrypt(node.rawConfig),
                            isValid = true,
                            healthStatus = health?.healthStatus ?: "UNKNOWN",
                            latencyMs = health?.latencyMs,
                            jitterMs = health?.jitterMs,
                            packetLossPct = health?.packetLossPct,
                            dnsMs = health?.dnsMs,
                            stabilityScore = health?.stabilityScore ?: 0f,
                            successRate = health?.successRate ?: 0f,
                            compositeScore = health?.stabilityScore ?: 0f,
                            selectionRationale = health?.rationale.orEmpty(),
                            lastTestedAt = health?.testedAt ?: 0L
                        )
                    )
                    if (insertedId > 0 && health?.wasTested == true) {
                        db.serverHealthDao().insert(
                            ServerHealthEntity(
                                serverId = insertedId,
                                status = health.healthStatus,
                                latencyMs = health.latencyMs,
                                jitterMs = health.jitterMs,
                                packetLossPct = health.packetLossPct,
                                dnsMs = health.dnsMs,
                                downloadMbps = null,
                                uploadMbps = null,
                                success = health.successRate > 0f,
                                errorReason = health.rationale,
                                testedAt = health.testedAt
                            )
                        )
                    }
                }
            }

            val status = when {
                retainedNodes.isEmpty() -> "ERROR"
                selection?.warning != null || report.anomalyWarning != null || report.invalidEntries.isNotEmpty() -> "WARNING"
                else -> "OK"
            }

            val errorSummary = if (report.invalidEntries.isNotEmpty()) {
                LogRedactor.redact(report.invalidEntries.take(3).joinToString(" | "))
            } else null

            db.sourceDao().update(
                source.copy(
                    lastUpdatedAt = now,
                    lastStatus = status,
                    lastError = selection?.warning?.let { LogRedactor.redact(it) }?.take(240) ?: errorSummary,
                    detectedFormat = report.detectedFormat.name,
                    extractedCount = report.extractedNodes.size,
                    validCount = report.validNodes.size,
                    duplicateCount = report.duplicateCount,
                    invalidCount = report.invalidEntries.size,
                    incompleteCount = report.incompleteCount,
                    lastContentHash = report.contentHash,
                    anomalyWarning = report.anomalyWarning
                )
            )
        }

        return report.copy(
            validNodes = retainedNodes,
            selectionSummary = "Retained ${retainedNodes.size} new candidates; preserved ${preservedFingerprints.size} last-known-good node(s); ${totalRetainedCount} active in total (maximum 30 per source). " +
                (selection?.summary.orEmpty()),
            activeNodeCount = totalRetainedCount
        )
    }

    /**
     * One-time safety cap for databases created by older releases that stored every node.
     * Previously successful/healthy/low-latency entries win; each source remains <= 30.
     */
    suspend fun enforceActiveNodeLimit(maxPerSource: Int = 30): Int = withContext(Dispatchers.IO) {
        val cap = maxPerSource.coerceIn(1, 30)
        var removed = 0
        for (source in db.sourceDao().getAll()) {
            val rows = db.serverDao().getBySource(source.id)
            if (rows.size <= cap) continue
            val keep = rows.sortedWith(
                compareByDescending<ServerEntity> { it.isLastSuccessful }
                    .thenByDescending { it.healthStatus == "HEALTHY" }
                    .thenByDescending { it.compositeScore }
                    .thenBy { it.latencyMs ?: Int.MAX_VALUE }
                    .thenByDescending { it.lastTestedAt }
                    .thenBy { it.createdAt }
            ).take(cap)
            db.withTransaction {
                db.serverDao().deleteExceptIds(source.id, keep.map { it.id })
            }
            removed += rows.size - keep.size
        }
        removed
    }

    suspend fun recordSourceError(sourceId: Long, errorMessage: String) {
        val source = db.sourceDao().getById(sourceId) ?: return
        db.sourceDao().update(
            source.copy(
                lastUpdatedAt = System.currentTimeMillis(),
                lastStatus = "ERROR",
                lastError = LogRedactor.redact(errorMessage).take(240)
            )
        )
    }

    /**
     * Rolls a source back to a previously saved configuration revision.
     */
    /**
     * One-time upgrade of legacy raw/Base64 configuration rows to Android Keystore encryption.
     * Runs on IO; any Keystore failure aborts further migration and never writes plaintext.
     */
    suspend fun migrateLegacyEncryptedRecords(): Int = withContext(Dispatchers.IO) {
        var migrated = 0
        for (config in db.configurationDao().getAll()) {
            if (config.encryptedContent.isBlank() || secureStorage.isEncryptedValue(config.encryptedContent)) continue
            val raw = runCatching { secureStorage.decrypt(config.encryptedContent) }.getOrNull() ?: continue
            val encrypted = secureStorage.encrypt(raw)
            db.configurationDao().update(config.copy(encryptedContent = encrypted))
            migrated++
        }
        for (server in db.serverDao().getAll()) {
            if (server.encryptedRawConfig.isBlank() || secureStorage.isEncryptedValue(server.encryptedRawConfig)) continue
            val raw = runCatching { secureStorage.decrypt(server.encryptedRawConfig) }.getOrNull() ?: continue
            val encrypted = secureStorage.encrypt(raw)
            db.serverDao().update(server.copy(encryptedRawConfig = encrypted))
            migrated++
        }
        migrated
    }

    suspend fun rollbackToRevision(sourceId: Long, configId: Long): ParseReport? {
        val revisions = db.configurationDao().getBySource(sourceId)
        val target = revisions.firstOrNull { it.id == configId } ?: return null
        val raw = runCatching { secureStorage.decrypt(target.encryptedContent) }.getOrNull() ?: return null
        if (!secureStorage.isEncryptedValue(target.encryptedContent)) {
            val encrypted = runCatching { secureStorage.encrypt(raw) }.getOrNull() ?: return null
            db.configurationDao().update(target.copy(encryptedContent = encrypted))
        }
        val report = ingestRawConfig(sourceId, raw, allowAnomalyOverride = true)
        if (report.validNodes.isEmpty() && report.duplicateCount == 0) return null
        db.withTransaction {
            db.configurationDao().deactivateAllForSource(sourceId)
            db.configurationDao().activate(configId)
        }
        return report
    }

    suspend fun decryptNodeConfig(server: ServerEntity): String {
        return runCatching {
            val raw = secureStorage.decrypt(server.encryptedRawConfig)
            if (raw.isNotEmpty() && !secureStorage.isEncryptedValue(server.encryptedRawConfig)) {
                // Upgrade legacy reversible Base64 data before it is handed to the VPN engine.
                val encrypted = secureStorage.encrypt(raw)
                db.serverDao().update(server.copy(encryptedRawConfig = encrypted))
            }
            raw
        }.getOrDefault("")
    }

    suspend fun deleteServer(serverId: Long) {
        val server = db.serverDao().getById(serverId) ?: return
        db.serverDao().insertExcluded(
            ExcludedServerEntity(
                fingerprint = server.fingerprint,
                displayName = server.name.take(160),
                host = server.host.take(255)
            )
        )
        db.withTransaction {
            db.serverDao().deleteById(serverId)
        }
    }

    suspend fun updateServerHealth(server: ServerEntity) {
        db.serverDao().update(server)
    }

    suspend fun markLastSuccessful(serverId: Long) {
        db.withTransaction {
            db.serverDao().clearLastSuccessful()
            db.serverDao().markLastSuccessful(serverId)
        }
    }
}
