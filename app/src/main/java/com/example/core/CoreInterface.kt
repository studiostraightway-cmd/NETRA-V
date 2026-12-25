package com.example.core

/**
 * Pluggable Core Adapter contract enabling Concord as the primary engine
 * while allowing future cores (e.g., sing-box, Xray) without modifying UI or ConnectionManager.
 */
enum class CoreState {
    UNINITIALIZED,
    INITIALIZING,
    READY,
    STARTING,
    RUNNING,
    STOPPING,
    STOPPED,
    ERROR,
    NATIVE_LIBRARY_MISSING
}

data class CoreCapabilities(
    val supportsTunFd: Boolean,
    val supportsRuleRouting: Boolean,
    val supportsSplitTunnel: Boolean,
    val supportsIpv6Policy: Boolean,
    val supportsLiveTrafficStats: Boolean,
    val supportsHotReload: Boolean
)

data class CoreStatus(
    val coreId: String,
    val coreName: String,
    val coreVersion: String,
    val state: CoreState,
    val nativeLoaded: Boolean,
    val activeNodeName: String? = null,
    val message: String = "",
    val lastError: String? = null
)

data class CoreStatistics(
    val downloadBytesPerSec: Long = 0L,
    val uploadBytesPerSec: Long = 0L,
    val totalDownloadedBytes: Long = 0L,
    val totalUploadedBytes: Long = 0L,
    val uptimeSec: Long = 0L,
    val isRealTelemetry: Boolean = false
)

data class CoreConfigValidation(
    val supported: Boolean,
    val valid: Boolean,
    val message: String
)

data class CoreHealthResult(
    val healthy: Boolean,
    val state: CoreState,
    val details: String
)

data class CoreStartRequest(
    val nodeConfigRaw: String,
    val nodeName: String,
    val protocol: String,
    val tunFd: Int,
    val dnsPrimary: String,
    val dnsSecondary: String,
    val ipv6Policy: String,
    val routingMode: String,
    val killSwitchEnabled: Boolean
)

interface CoreInterface {
    val coreId: String
    val displayName: String
    val capabilities: CoreCapabilities

    suspend fun initialize(): CoreStatus
    suspend fun start(request: CoreStartRequest): CoreStatus
    suspend fun stop(): CoreStatus
    suspend fun restart(request: CoreStartRequest): CoreStatus
    fun getStatus(): CoreStatus
    fun getStatistics(): CoreStatistics
    fun validateConfig(rawConfig: String, protocol: String): CoreConfigValidation
    fun getLogs(limit: Int = 100): List<String>
    fun clearLogs()
    suspend fun healthCheck(): CoreHealthResult
}
