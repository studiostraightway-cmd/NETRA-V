package com.example.subscriptions

import com.example.configuration.ConfigRepository
import com.example.configuration.ParseReport
import com.example.storage.SourceEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Manages unlimited subscription sources with isolated per-source fault tolerance:
 * one failing source never interrupts or corrupts processing of the remaining sources.
 */
class SourceManager(
    private val configRepository: ConfigRepository,
    private val fetcher: SourceFetcher = SourceFetcher(),
    private val nodeSelector: FastNodeSelector = FastNodeSelector()
) {

    data class SourceSyncResult(
        val sourceId: Long,
        val sourceName: String,
        val success: Boolean,
        val report: ParseReport? = null,
        val error: String? = null
    )

    suspend fun refreshSource(source: SourceEntity): SourceSyncResult {
        if (!source.enabled) {
            return SourceSyncResult(source.id, source.name, false, error = "Source is disabled")
        }
        if (source.sourceType != "URL") {
            return SourceSyncResult(source.id, source.name, false, error = "Local source cannot be fetched over network")
        }
        if (source.url.isBlank()) {
            return SourceSyncResult(
                source.id,
                source.name,
                false,
                error = source.lastError ?: "Source URL is unavailable; secure storage could not unlock it."
            )
        }

        return when (val result = fetcher.fetch(source.url)) {
            is SourceFetcher.FetchResult.Success -> {
                try {
                    val report = configRepository.ingestRawConfig(source.id, result.body, nodeSelector = nodeSelector::select)
                    SourceSyncResult(
                        sourceId = source.id,
                        sourceName = source.name,
                        success = report.anomalyWarning == null &&
                            (report.validNodes.isNotEmpty() || report.duplicateCount > 0),
                        report = report,
                        error = report.anomalyWarning ?: if (report.validNodes.isEmpty() && report.duplicateCount == 0) {
                            report.selectionSummary ?: report.invalidEntries.firstOrNull() ?: "No valid nodes extracted"
                        } else null
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Exception) {
                    val msg = t.message ?: "Processing error"
                    configRepository.recordSourceError(source.id, msg)
                    SourceSyncResult(source.id, source.name, false, error = msg)
                }
            }
            is SourceFetcher.FetchResult.Failure -> {
                configRepository.recordSourceError(source.id, result.reason)
                SourceSyncResult(source.id, source.name, false, error = result.reason)
            }
        }
    }

    suspend fun refreshAllEnabled(maxConcurrency: Int = 2): List<SourceSyncResult> = coroutineScope {
        // Each source scan uses bounded parallel probes. Limit simultaneous source scans too.
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 3))
        val sources = configRepository.getAllSources().filter { it.enabled && it.sourceType == "URL" }
        sources.map { source ->
            async {
                semaphore.withPermit {
                    try {
                        refreshSource(source)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (t: Exception) {
                        val msg = t.message ?: "Unexpected failure"
                        configRepository.recordSourceError(source.id, msg)
                        SourceSyncResult(source.id, source.name, false, error = msg)
                    }
                }
            }
        }.awaitAll()
    }

    suspend fun importTextSource(
        name: String,
        description: String,
        sourceType: String, // "CLIPBOARD" or "FILE"
        content: String
    ): SourceSyncResult {
        val sourceId = configRepository.addSource(
            name = name,
            description = description,
            sourceType = sourceType,
            url = "",
            autoUpdate = false
        )
        return try {
            val report = configRepository.ingestRawConfig(sourceId, content, nodeSelector = nodeSelector::select)
            SourceSyncResult(
                sourceId = sourceId,
                sourceName = name,
                success = report.anomalyWarning == null &&
                    (report.validNodes.isNotEmpty() || report.duplicateCount > 0),
                report = report,
                error = report.anomalyWarning ?: if (report.validNodes.isEmpty() && report.duplicateCount == 0) {
                    report.selectionSummary ?: report.invalidEntries.firstOrNull() ?: "No valid nodes found"
                } else null
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Exception) {
            val msg = t.message ?: "Import failed"
            configRepository.recordSourceError(sourceId, msg)
            SourceSyncResult(sourceId, name, false, error = msg)
        }
    }
}
