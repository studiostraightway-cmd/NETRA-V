package com.example.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Registry and lifecycle controller for pluggable VPN cores.
 * Default active core is ConcordAdapter; future engines can be registered without modifying callers.
 */
class CoreManager(defaultCore: CoreInterface) {

    private val cores = linkedMapOf<String, CoreInterface>(defaultCore.coreId to defaultCore)
    private val mutex = Mutex()

    @Volatile
    private var activeCoreId: String = defaultCore.coreId

    private val _status = MutableStateFlow(defaultCore.getStatus())
    val status: StateFlow<CoreStatus> = _status.asStateFlow()

    fun registerCore(adapter: CoreInterface) {
        cores[adapter.coreId] = adapter
    }

    fun availableCores(): List<CoreInterface> = cores.values.toList()

    fun activeCore(): CoreInterface = cores[activeCoreId] ?: cores.values.first()

    suspend fun selectCore(coreId: String): Boolean = mutex.withLock {
        val target = cores[coreId] ?: return@withLock false
        if (activeCoreId != coreId) {
            activeCore().stop()
            activeCoreId = coreId
            _status.value = target.initialize()
        }
        true
    }

    suspend fun initialize(): CoreStatus = mutex.withLock {
        activeCore().initialize().also { _status.value = it }
    }

    suspend fun start(request: CoreStartRequest): CoreStatus = mutex.withLock {
        activeCore().start(request).also { _status.value = it }
    }

    suspend fun stop(): CoreStatus = mutex.withLock {
        activeCore().stop().also { _status.value = it }
    }

    suspend fun restart(request: CoreStartRequest): CoreStatus = mutex.withLock {
        activeCore().restart(request).also { _status.value = it }
    }

    fun getStatistics(): CoreStatistics = activeCore().getStatistics()

    fun getLogs(limit: Int = 100): List<String> = activeCore().getLogs(limit)

    fun clearLogs() = activeCore().clearLogs()

    fun validateConfig(raw: String, protocol: String): CoreConfigValidation =
        activeCore().validateConfig(raw, protocol)

    suspend fun healthCheck(): CoreHealthResult = activeCore().healthCheck()
}
