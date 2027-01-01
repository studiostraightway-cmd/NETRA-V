package com.example.network

import android.content.Context
import android.net.VpnService
import android.os.Build
import com.example.configuration.ClashRuntimeConfigBuilder
import com.example.configuration.ConfigRepository
import com.example.core.CoreManager
import com.example.core.CoreStartRequest
import com.example.core.CoreState
import com.example.core.YaldaVpnService
import com.example.security.KillSwitchConfig
import com.example.security.KillSwitchPolicy
import com.example.security.KillSwitchState
import com.example.security.LogRedactor
import com.example.storage.AppSettingsEntity
import com.example.storage.ConnectionHistoryEntity
import com.example.storage.HistoryRepository
import com.example.storage.ServerEntity
import com.example.storage.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ConnectionPhase {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECOVERING,
    DISCONNECTING,
    ERROR
}

data class ConnectionUiState(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val activeServer: ServerEntity? = null,
    val connectedSinceMs: Long = 0L,
    val durationSec: Long = 0L,
    val downloadBps: Long = 0L,
    val uploadBps: Long = 0L,
    val totalDownBytes: Long = 0L,
    val totalUpBytes: Long = 0L,
    val isRealTelemetry: Boolean = false,
    val statusMessage: String = "",
    val lastError: String? = null,
    val recovery: AutoRecoveryPolicy.RecoveryState = AutoRecoveryPolicy.RecoveryState(),
    val killSwitchState: KillSwitchState = KillSwitchState(false, false, true, true, "")
)

/**
 * Mutex-guarded VPN connection orchestrator preventing concurrent connect/disconnect races.
 * Coordinates CoreManager, YaldaVpnService, SmartSelector, AutoRecoveryPolicy, and HistoryRepository.
 */
class ConnectionManager(
    private val context: Context,
    private val coreManager: CoreManager,
    private val configRepository: ConfigRepository,
    private val historyRepository: HistoryRepository,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val scope: CoroutineScope
) {
    private val mutex = Mutex()
    private val recoveryPolicy = AutoRecoveryPolicy(maxAttempts = 5)
    private var tickerJob: Job? = null
    private var recoveryJob: Job? = null
    private var activeHistoryId: Long? = null
    private var lastSettings: AppSettingsEntity = AppSettingsEntity()
    @Volatile private var cancelConnectRequested = false

    private val _state = MutableStateFlow(ConnectionUiState())
    val state: StateFlow<ConnectionUiState> = _state.asStateFlow()

    fun startNetworkObserver(settingsProvider: suspend () -> AppSettingsEntity) {
        networkMonitor.start { prev, curr ->
            scope.launch {
                val settings = settingsProvider()
                lastSettings = settings
                val currentPhase = _state.value.phase

                // Windscribe-like Auto-Secure: connect on a newly available, validated
                // internet path only after Android VPN permission has already been granted.
                if (
                    !prev.hasValidatedInternet &&
                    AutoConnectPolicy.shouldStart(
                        autoConnectEnabled = settings.autoConnect,
                        phase = currentPhase,
                        hasValidatedInternet = curr.hasValidatedInternet
                    )
                ) {
                    if (VpnService.prepare(context) == null) {
                        connect(requestedServer = null, settings = settings)
                    } else {
                        _state.value = _state.value.copy(
                            statusMessage = if (settings.languageCode.equals("fa", true)) {
                                "برای اتصال خودکار، ابتدا یک بار اتصال دستی را تأیید کنید."
                            } else {
                                "Approve Android VPN permission once with a manual connection to enable Auto Connect."
                            }
                        )
                    }
                    return@launch
                }

                if (!settings.autoReconnect) return@launch
                if (currentPhase == ConnectionPhase.CONNECTED && !curr.isConnected) {
                    triggerRecovery("Network lost (${prev.transport} -> NONE)", settings)
                } else if (currentPhase == ConnectionPhase.RECOVERING && curr.isConnected) {
                    triggerRecovery("Network restored (${curr.transport}) — re-establishing tunnel", settings)
                } else if (currentPhase == ConnectionPhase.CONNECTED && prev.transport != curr.transport && curr.isConnected) {
                    triggerRecovery("Network switched (${prev.transport} -> ${curr.transport})", settings)
                }
            }
        }

        // Apply Auto Connect when the app starts with a validated internet connection,
        // provided the one-time Android VPN approval has already been granted.
        scope.launch {
            val initialSettings = settingsProvider()
            val initialNetwork = networkMonitor.readCurrentSnapshot()
            if (AutoConnectPolicy.shouldStart(
                    autoConnectEnabled = initialSettings.autoConnect,
                    phase = _state.value.phase,
                    hasValidatedInternet = initialNetwork.hasValidatedInternet
                )
            ) {
                if (VpnService.prepare(context) == null) {
                    connect(requestedServer = null, settings = initialSettings)
                } else {
                    _state.value = _state.value.copy(
                        statusMessage = if (initialSettings.languageCode.equals("fa", true)) {
                            "برای اتصال خودکار، ابتدا یک بار اتصال دستی را تأیید کنید."
                        } else {
                            "Approve Android VPN permission once with a manual connection to enable Auto Connect."
                        }
                    )
                }
            }
        }
    }

    /**
     * Called when the user enables Auto Connect while already online.
     * Only starts after Android's VPN permission was granted previously.
     */
    fun onAutoConnectEnabled(settings: AppSettingsEntity) {
        val network = networkMonitor.readCurrentSnapshot()
        if (!AutoConnectPolicy.shouldStart(
                autoConnectEnabled = settings.autoConnect,
                phase = _state.value.phase,
                hasValidatedInternet = network.hasValidatedInternet
            )
        ) return

        if (VpnService.prepare(context) == null) {
            scope.launch { connect(requestedServer = null, settings = settings) }
        } else {
            _state.value = _state.value.copy(
                statusMessage = if (settings.languageCode.equals("fa", true)) {
                    "برای اتصال خودکار، ابتدا یک بار اتصال دستی را تأیید کنید."
                } else {
                    "Approve Android VPN permission once with a manual connection to enable Auto Connect."
                }
            )
        }
    }

    suspend fun connect(
        requestedServer: ServerEntity?,
        settings: AppSettingsEntity,
        attempt: Int = 1,
        isRecovery: Boolean = false
    ) = mutex.withLock {
        if (cancelConnectRequested) return@withLock
        if (!isRecovery) cancelConnectRequested = false
        lastSettings = settings
        if (_state.value.phase == ConnectionPhase.CONNECTING && !isRecovery) return@withLock
        if (!isRecovery) {
            recoveryJob?.cancel()
            recoveryJob = null
        }

        val isFa = settings.languageCode.equals("fa", ignoreCase = true)
        val allServers = configRepository.getAllServers()
        val chosen = if (requestedServer != null) {
            requestedServer
        } else if (settings.smartSelection) {
            BestLocationAdvisor.recommend(
                servers = allServers,
                settings = settings,
                network = networkMonitor.readCurrentSnapshot()
            )?.server ?: allServers
                .asSequence()
                .filter { it.isValid && it.healthStatus != "UNREACHABLE" && it.cooldownUntil <= System.currentTimeMillis() }
                .filter { SmartSelector.isAllowedForNetworkProfile(it, settings.networkProfile) }
                .sortedWith(
                    compareByDescending<ServerEntity> { it.isLastSuccessful }
                        .thenByDescending { it.lastTestedAt }
                        .thenBy { it.latencyMs ?: Int.MAX_VALUE }
                )
                .firstOrNull()
        } else {
            val selected = allServers.firstOrNull { it.id == settings.selectedServerId }
            val selectedStillEligible = selected?.takeIf {
                it.isValid &&
                    it.cooldownUntil <= System.currentTimeMillis() &&
                    (it.healthStatus != "UNREACHABLE" || it.isLastSuccessful)
            }
            selectedStillEligible ?: allServers.asSequence()
                .filter {
                    it.isValid &&
                        it.cooldownUntil <= System.currentTimeMillis() &&
                        (it.healthStatus != "UNREACHABLE" || it.isLastSuccessful) &&
                        SmartSelector.isAllowedForNetworkProfile(it, settings.networkProfile)
                }
                .sortedWith(
                    compareByDescending<ServerEntity> { it.isLastSuccessful }
                        .thenByDescending { it.compositeScore }
                        .thenBy { it.latencyMs ?: Int.MAX_VALUE }
                )
                .firstOrNull()
        }

        val ksConfig = KillSwitchConfig(
            killSwitchEnabled = settings.killSwitchEnabled,
            dnsProtectionEnabled = settings.dnsProtectionEnabled,
            ipv6Policy = settings.ipv6Policy,
            routingMode = settings.routingMode,
            bypassPackages = KillSwitchPolicy.parseBypassPackages(settings.splitTunnelBypassPackages)
        )

        if (chosen == null) {
            val msg = if (isFa) {
                "هیچ سرور معتبری انتخاب نشده است. ابتدا در بخش «منابع» اشتراک‌ها را به‌روزرسانی کنید یا از «سرورها» یک نود انتخاب نمایید."
            } else {
                "No valid server available. Refresh your Sources or select a node in Servers first."
            }
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                statusMessage = msg,
                lastError = msg,
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
            )
            return@withLock
        }

        if (!SmartSelector.isAllowedForNetworkProfile(chosen, settings.networkProfile)) {
            val message = if (isFa) {
                "این سرور از UDP/QUIC استفاده می‌کند و با حالت «فقط TCP» سازگار نیست. حالت شبکه را روی خودکار/محدود بگذارید یا سرور TCP انتخاب کنید."
            } else {
                "This server uses UDP/QUIC and is incompatible with TCP-only mode. Switch to Auto/Restricted or select a TCP-based server."
            }
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                activeServer = chosen,
                statusMessage = message,
                lastError = message,
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
            )
            return@withLock
        }

        _state.value = _state.value.copy(
            phase = if (isRecovery) ConnectionPhase.RECOVERING else ConnectionPhase.CONNECTING,
            activeServer = chosen,
            statusMessage = if (isRecovery) "Recovering via ${chosen.name}…" else "Connecting to ${chosen.name}…",
            lastError = null,
            killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = isRecovery)
        )

        val now = System.currentTimeMillis()
        val historyId = if (!isRecovery || activeHistoryId == null) {
            historyRepository.insert(
                ConnectionHistoryEntity(
                    serverId = chosen.id,
                    serverName = chosen.name,
                    protocol = chosen.protocol,
                    countryCode = chosen.countryCode,
                    startedAt = now,
                    attemptCount = attempt,
                    endReason = "ACTIVE",
                    avgQualityScore = chosen.compositeScore
                )
            ).also { activeHistoryId = it }
        } else activeHistoryId

        // Ensure core is initialized and genuinely check native availability
        val initStatus = coreManager.initialize()
        if (cancelConnectRequested) return@withLock
        if (initStatus.state == CoreState.NATIVE_LIBRARY_MISSING) {
            val honestError = if (isFa) {
                "هسته بومی Rust (فایل libconcord.so) در این نسخه از APK وجود ندارد؛ بنابراین تونل رمزنگاری‌شده واقعی نمی‌تواند برقرار شود. مدیریت سرورها، تست واقعی TCP/DNS، انتخاب هوشمند و گزارش‌ها کاملاً فعال هستند."
            } else {
                "Native Concord engine (libconcord.so) is not bundled in this APK build, so live encrypted tunneling cannot start. Server probing, smart selection, sources, and reports remain fully active."
            }
            historyId?.let { id ->
                historyRepository.update(
                    ConnectionHistoryEntity(
                        id = id,
                        serverId = chosen.id,
                        serverName = chosen.name,
                        protocol = chosen.protocol,
                        countryCode = chosen.countryCode,
                        startedAt = now,
                        endedAt = System.currentTimeMillis(),
                        durationSec = 0L,
                        attemptCount = attempt,
                        endReason = "CORE_UNAVAILABLE",
                        avgQualityScore = chosen.compositeScore,
                        healthResultSummary = honestError
                    )
                )
            }
            activeHistoryId = null
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                activeServer = chosen,
                statusMessage = honestError,
                lastError = honestError,
                recovery = AutoRecoveryPolicy.RecoveryState(isRecovering = false, reason = "CORE_UNAVAILABLE"),
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
            )
            return@withLock
        }

        // Start real Android VpnService and wait cleanly for TUN fd instead of racing at -1
        val startIntent = YaldaVpnService.startTunnelIntent(
            context = context,
            nodeName = chosen.name,
            dns = settings.dnsPrimary,
            ipv6Policy = settings.ipv6Policy,
            bypassPackages = settings.splitTunnelBypassPackages,
            killSwitch = settings.killSwitchEnabled
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(startIntent)
            } else {
                context.startService(startIntent)
            }
        }.onFailure { err ->
            val msg = LogRedactor.redact(err.message ?: "Unable to launch VPN service")
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                statusMessage = msg,
                lastError = msg,
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
            )
            return@withLock
        }

        val tunState = kotlinx.coroutines.withTimeoutOrNull(
            (settings.connectionTimeoutSec.coerceIn(5, 15) * 1000L)
        ) {
            var current = YaldaVpnService.serviceState.value
            while (!(current.isRunning && current.tunFd >= 0) && current.lastError == null && !cancelConnectRequested) {
                delay(100L)
                current = YaldaVpnService.serviceState.value
            }
            current
        }

        val tunFd = tunState?.tunFd ?: -1
        if (cancelConnectRequested) {
            runCatching { context.startService(YaldaVpnService.stopTunnelIntent(context)) }
            return@withLock
        }
        if (tunFd < 0) {
            val errMsg = tunState?.lastError ?: if (isFa) {
                "راه‌اندازی رابط شبکه تونل (TUN) ناموفق بود. لطفاً مجوز VPN را بررسی کنید و دوباره تلاش نمایید."
            } else {
                "Failed to establish TUN interface. Please check VPN permission and retry."
            }
            runCatching { context.stopService(YaldaVpnService.stopTunnelIntent(context)) }
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                statusMessage = errMsg,
                lastError = errMsg,
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
            )
            return@withLock
        }

        val rawNodeConfig = configRepository.decryptNodeConfig(chosen)
        val runtimeConfig = when (val built = ClashRuntimeConfigBuilder.build(
            rawProxyBlock = rawNodeConfig,
            nodeName = chosen.name,
            dnsPrimary = settings.dnsPrimary,
            dnsSecondary = settings.dnsSecondary,
            ipv6Enabled = settings.ipv6Policy.equals("TUNNEL", ignoreCase = true),
            socksPort = settings.socksPort,
            httpPort = settings.httpPort,
            routingMode = settings.routingMode,
            tlsClientFingerprint = settings.tlsClientFingerprint
        )) {
            is ClashRuntimeConfigBuilder.Result.Success -> built.profileYaml
            is ClashRuntimeConfigBuilder.Result.Failure -> {
                val error = built.reason
                runCatching { context.startService(YaldaVpnService.stopTunnelIntent(context)) }
                _state.value = _state.value.copy(
                    phase = ConnectionPhase.ERROR,
                    statusMessage = error,
                    lastError = error,
                    killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
                )
                return@withLock
            }
        }

        val validation = coreManager.validateConfig(runtimeConfig, chosen.protocol)
        if (cancelConnectRequested) {
            runCatching { context.startService(YaldaVpnService.stopTunnelIntent(context)) }
            return@withLock
        }
        if (!validation.valid) {
            val error = LogRedactor.redact(validation.message)
            runCatching { context.startService(YaldaVpnService.stopTunnelIntent(context)) }
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                statusMessage = error,
                lastError = error,
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
            )
            return@withLock
        }

        val coreResult = coreManager.start(
            CoreStartRequest(
                nodeConfigRaw = runtimeConfig,
                nodeName = chosen.name,
                protocol = chosen.protocol,
                tunFd = tunFd,
                dnsPrimary = settings.dnsPrimary,
                dnsSecondary = settings.dnsSecondary,
                ipv6Policy = settings.ipv6Policy,
                routingMode = settings.routingMode,
                killSwitchEnabled = settings.killSwitchEnabled
            )
        )

        if (cancelConnectRequested) {
            runCatching { coreManager.stop() }
            runCatching { context.startService(YaldaVpnService.stopTunnelIntent(context)) }
            return@withLock
        }
        if (coreResult.state == CoreState.RUNNING) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startService(YaldaVpnService.markEngineConnectedIntent(context, chosen.name))
                } else {
                    context.startService(YaldaVpnService.markEngineConnectedIntent(context, chosen.name))
                }
            }
            val engineConfirmed = kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                var current = YaldaVpnService.serviceState.value
                while (!current.engineConnected && current.lastError == null) {
                    delay(50L)
                    current = YaldaVpnService.serviceState.value
                }
                current.engineConnected
            } == true

            if (!engineConfirmed) {
                coreManager.stop()
                runCatching { context.startService(YaldaVpnService.stopTunnelIntent(context)) }
                val error = YaldaVpnService.serviceState.value.lastError
                    ?: "Android VPN service did not confirm the Concord tunnel."
                _state.value = _state.value.copy(
                    phase = ConnectionPhase.ERROR,
                    statusMessage = error,
                    lastError = error,
                    killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
                )
                return@withLock
            }

            if (cancelConnectRequested) {
                runCatching { coreManager.stop() }
                runCatching { context.startService(YaldaVpnService.stopTunnelIntent(context)) }
                return@withLock
            }

            configRepository.markLastSuccessful(chosen.id)
            // Persist successful automatic failover so the next launch/reconnect does not
            // keep pointing at the previously failed manually selected node.
            settingsRepository.update { it.copy(selectedServerId = chosen.id) }
            configRepository.updateServerHealth(chosen.copy(consecutiveFailures = 0, cooldownUntil = 0L))
            _state.value = ConnectionUiState(
                phase = ConnectionPhase.CONNECTED,
                activeServer = chosen,
                connectedSinceMs = now,
                statusMessage = "Connected to ${chosen.name}",
                recovery = AutoRecoveryPolicy.RecoveryState(),
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = true, isRecovering = false)
            )
            startTelemetryTicker()
        } else {
            runCatching { context.stopService(YaldaVpnService.stopTunnelIntent(context)) }
            val fails = chosen.consecutiveFailures + 1
            configRepository.updateServerHealth(
                chosen.copy(
                    consecutiveFailures = fails,
                    cooldownUntil = SmartSelector.cooldownForFailures(fails)
                )
            )
            val err = LogRedactor.redact(coreResult.lastError ?: "Failed to start Concord tunnel")
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                statusMessage = err,
                lastError = err,
                killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = settings.killSwitchEnabled && isRecovery)
            )
            if (!cancelConnectRequested && settings.autoReconnect &&
                coreResult.state != CoreState.NATIVE_LIBRARY_MISSING &&
                recoveryPolicy.shouldRetry(attempt)
            ) {
                triggerRecovery(err, settings, nextAttempt = attempt + 1)
            }
        }
    }

    suspend fun disconnect(reason: String = "USER_DISCONNECT") {
        if (_state.value.phase in setOf(ConnectionPhase.CONNECTING, ConnectionPhase.RECOVERING)) {
            cancelConnectRequested = true
            _state.value = _state.value.copy(
                phase = ConnectionPhase.DISCONNECTING,
                statusMessage = "Cancelling connection…",
                lastError = null
            )
        }
        mutex.withLock {
        recoveryJob?.cancel()
        recoveryJob = null
        tickerJob?.cancel()
        tickerJob = null

        val prev = _state.value
        _state.value = prev.copy(phase = ConnectionPhase.DISCONNECTING, statusMessage = "Disconnecting…", lastError = null)
        coreManager.stop()
        runCatching {
            val stopIntent = YaldaVpnService.stopTunnelIntent(context)
            context.startService(stopIntent)
        }.onFailure {
            runCatching { context.stopService(YaldaVpnService.stopTunnelIntent(context)) }
        }
        YaldaVpnService.forceClearState()

        activeHistoryId?.let { id ->
            val end = System.currentTimeMillis()
            val server = prev.activeServer
            historyRepository.update(
                ConnectionHistoryEntity(
                    id = id,
                    serverId = server?.id,
                    serverName = server?.name ?: "Unknown",
                    protocol = server?.protocol ?: "UNKNOWN",
                    countryCode = server?.countryCode ?: "UN",
                    startedAt = if (prev.connectedSinceMs > 0L) prev.connectedSinceMs else end,
                    endedAt = end,
                    durationSec = prev.durationSec,
                    endReason = reason,
                    avgQualityScore = server?.compositeScore ?: 0f,
                    bytesDownloaded = prev.totalDownBytes,
                    bytesUploaded = prev.totalUpBytes
                )
            )
        }
        activeHistoryId = null

        val ksConfig = KillSwitchConfig(
            killSwitchEnabled = lastSettings.killSwitchEnabled,
            dnsProtectionEnabled = lastSettings.dnsProtectionEnabled,
            ipv6Policy = lastSettings.ipv6Policy,
            routingMode = lastSettings.routingMode
        )
        _state.value = ConnectionUiState(
            phase = ConnectionPhase.DISCONNECTED,
            activeServer = prev.activeServer,
            statusMessage = "Disconnected",
            killSwitchState = KillSwitchPolicy.evaluate(ksConfig, tunnelActive = false, isRecovering = false)
        )
        cancelConnectRequested = false
        }
    }

    fun triggerRecovery(reason: String, settings: AppSettingsEntity, nextAttempt: Int = 1) {
        if (!recoveryPolicy.shouldRetry(nextAttempt - 1)) {
            _state.value = _state.value.copy(
                phase = ConnectionPhase.ERROR,
                lastError = "Auto-recovery stopped after max attempts to prevent loop: $reason",
                recovery = AutoRecoveryPolicy.RecoveryState(isRecovering = false, attempt = nextAttempt - 1, reason = reason)
            )
            return
        }
        recoveryJob?.cancel()
        val delayMs = recoveryPolicy.nextDelayMs(nextAttempt)
        if (settings.killSwitchEnabled) {
            runCatching { context.startService(YaldaVpnService.holdKillSwitchIntent(context)) }
        }
        _state.value = _state.value.copy(
            phase = ConnectionPhase.RECOVERING,
            statusMessage = "Recovery attempt #$nextAttempt in ${delayMs / 1000}s",
            recovery = AutoRecoveryPolicy.RecoveryState(
                isRecovering = true,
                attempt = nextAttempt,
                nextRetryDelayMs = delayMs,
                reason = LogRedactor.redact(reason),
                killSwitchHeld = settings.killSwitchEnabled
            )
        )
        recoveryJob = scope.launch {
            delay(delayMs)
            connect(requestedServer = null, settings = settings, attempt = nextAttempt, isRecovery = true)
        }
    }

    private fun startTelemetryTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (_state.value.phase == ConnectionPhase.CONNECTED) {
                val stats = coreManager.getStatistics()
                val since = _state.value.connectedSinceMs
                val dur = if (since > 0L) (System.currentTimeMillis() - since) / 1000L else 0L
                _state.value = _state.value.copy(
                    durationSec = dur,
                    downloadBps = stats.downloadBytesPerSec,
                    uploadBps = stats.uploadBytesPerSec,
                    totalDownBytes = stats.totalDownloadedBytes,
                    totalUpBytes = stats.totalUploadedBytes,
                    isRealTelemetry = stats.isRealTelemetry
                )
                delay(1000L)
            }
        }
    }
}
