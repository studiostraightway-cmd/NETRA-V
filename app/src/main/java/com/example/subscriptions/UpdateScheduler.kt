package com.example.subscriptions

import com.example.configuration.ConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight coroutine-based scheduler that refreshes stale auto-update sources
 * without leaking memory or running when background monitoring is disabled.
 */
class UpdateScheduler(
    private val configRepository: ConfigRepository,
    private val sourceManager: SourceManager,
    private val scope: CoroutineScope
) {
    private var loopJob: Job? = null

    fun start(enabled: Boolean) {
        stop()
        if (!enabled) return
        loopJob = scope.launch {
            while (isActive) {
                refreshStaleSources()
                delay(CHECK_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
    }

    suspend fun refreshStaleSources(nowMs: Long = System.currentTimeMillis()): List<SourceManager.SourceSyncResult> {
        val stale = configRepository.getAllSources().filter { source ->
            source.enabled &&
                source.autoUpdate &&
                source.sourceType == "URL" &&
                (nowMs - source.lastUpdatedAt) >= source.updateIntervalHours * 3_600_000L
        }
        return stale.map { sourceManager.refreshSource(it) }
    }

    companion object {
        private const val CHECK_INTERVAL_MS = 15 * 60_000L // 15 minutes
    }
}
