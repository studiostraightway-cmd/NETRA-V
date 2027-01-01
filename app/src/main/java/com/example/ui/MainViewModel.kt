package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.CoreStatus
import com.example.di.AppContainer
import com.example.diagnostics.ExportManager
import com.example.network.ConnectionPhase
import com.example.network.ConnectionUiState
import com.example.network.NetworkSnapshot
import com.example.network.SmartSelector
import com.example.network.BestLocationAdvisor
import com.example.network.BestLocationRecommendation
import com.example.security.SecurityCheckItem
import com.example.storage.AppSettingsEntity
import com.example.storage.ConfigurationEntity
import com.example.storage.ConnectionHistoryEntity
import com.example.storage.DiagnosticReportEntity
import com.example.storage.ServerEntity
import com.example.storage.ServerHealthEntity
import com.example.storage.SourceEntity
import com.example.subscriptions.SourceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

enum class AppDestination {
    DASHBOARD, SERVERS, SOURCES, DIAGNOSTICS, REPORTS, SETTINGS, HELP
}

data class PublicIpUiState(
    val currentIp: String? = null,
    val previousIp: String? = null,
    val isLoading: Boolean = false,
    val viaVpn: Boolean = false,
    val error: String? = null,
    val lastUpdatedAt: Long = 0L
)

class MainViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettingsEntity> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettingsEntity())

    val sources: StateFlow<List<SourceEntity>> = container.configRepository.sources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val servers: StateFlow<List<ServerEntity>> = container.configRepository.servers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<ConnectionHistoryEntity>> = container.historyRepository.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val diagnosticReports: StateFlow<List<DiagnosticReportEntity>> = container.diagnosticsRepository.reports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connectionState: StateFlow<ConnectionUiState> = container.connectionManager.state
    val coreStatus: StateFlow<CoreStatus> = container.coreManager.status
    val networkState: StateFlow<NetworkSnapshot> = container.networkMonitor.state

    private val _publicIpState = MutableStateFlow(PublicIpUiState(isLoading = true))
    val publicIpState: StateFlow<PublicIpUiState> = _publicIpState.asStateFlow()

    private var probeJob: Job? = null

    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    private val _probeProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val probeProgress: StateFlow<Pair<Int, Int>?> = _probeProgress.asStateFlow()

    private val _isRefreshingSources = MutableStateFlow(false)
    val isRefreshingSources: StateFlow<Boolean> = _isRefreshingSources.asStateFlow()

    private val _isRunningDiagnostics = MutableStateFlow(false)
    val isRunningDiagnostics: StateFlow<Boolean> = _isRunningDiagnostics.asStateFlow()

    private val _securityChecks = MutableStateFlow<List<SecurityCheckItem>>(emptyList())
    val securityChecks: StateFlow<List<SecurityCheckItem>> = _securityChecks.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _revisionsForSource = MutableStateFlow<List<ConfigurationEntity>>(emptyList())
    val revisionsForSource: StateFlow<List<ConfigurationEntity>> = _revisionsForSource.asStateFlow()

    private val _coreLogs = MutableStateFlow<List<String>>(emptyList())
    val coreLogs: StateFlow<List<String>> = _coreLogs.asStateFlow()

    private val _serverHealthHistory = MutableStateFlow<List<ServerHealthEntity>>(emptyList())
    val serverHealthHistory: StateFlow<List<ServerHealthEntity>> = _serverHealthHistory.asStateFlow()

    private val _isProbingSingle = MutableStateFlow(false)
    val isProbingSingle: StateFlow<Boolean> = _isProbingSingle.asStateFlow()

    private val _isRunningSpeedTest = MutableStateFlow(false)
    val isRunningSpeedTest: StateFlow<Boolean> = _isRunningSpeedTest.asStateFlow()

    private val _speedTestStage = MutableStateFlow<String?>(null)
    val speedTestStage: StateFlow<String?> = _speedTestStage.asStateFlow()

    private val _lastBatchSyncResults = MutableStateFlow<List<SourceManager.SourceSyncResult>?>(null)
    val lastBatchSyncResults: StateFlow<List<SourceManager.SourceSyncResult>?> = _lastBatchSyncResults.asStateFlow()

    init {
        viewModelScope.launch {
            container.coreManager.initialize()
            try {
                container.configRepository.ensureDefaultSourcesIfEmpty()
                container.configRepository.ensureNetraSelectSources()
                val migrated = container.configRepository.migrateLegacyEncryptedRecords()
                val pruned = container.configRepository.enforceActiveNodeLimit(30)
                if (migrated > 0) {
                    postMessage("$migrated سابقهٔ قدیمی با Android Keystore رمزنگاری مجدد شد.")
                }
                if (pruned > 0) {
                    postMessage("$pruned نود اضافی از فهرست فعال حذف شد؛ اطلاعات منابع و نسخه‌های قبلی حفظ شدند.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                postMessage("منابع پیش‌فرض ذخیره نشدند؛ Android Keystore در دسترس نیست: ${error.message ?: "خطای ذخیره امن"}")
            }
            val currentSettings = container.settingsRepository.get()
            container.updateScheduler.start(currentSettings.backgroundMonitoring)
            container.connectionManager.startNetworkObserver { container.settingsRepository.get() }
            refreshSecurityAudit()
            refreshLogs()
        }
        viewModelScope.launch {
            refreshPublicIpState(viaVpn = false, clearPrevious = true)
            var previousPhase = connectionState.value.phase
            connectionState.collect { snapshot ->
                val phase = snapshot.phase
                if (phase == ConnectionPhase.CONNECTING && previousPhase != ConnectionPhase.CONNECTING) {
                    val baseline = _publicIpState.value.currentIp
                        ?: container.publicIpChecker.fetch(proxyPort = null)
                    _publicIpState.value = _publicIpState.value.copy(
                        currentIp = baseline,
                        previousIp = baseline,
                        viaVpn = false,
                        isLoading = false,
                        error = null,
                        lastUpdatedAt = if (baseline != null) System.currentTimeMillis() else _publicIpState.value.lastUpdatedAt
                    )
                } else if (phase == ConnectionPhase.CONNECTED && previousPhase != ConnectionPhase.CONNECTED) {
                    kotlinx.coroutines.delay(900L)
                    refreshPublicIpState(viaVpn = true)
                } else if (phase == ConnectionPhase.DISCONNECTED && previousPhase != ConnectionPhase.DISCONNECTED) {
                    refreshPublicIpState(viaVpn = false, clearPrevious = true)
                } else if (phase == ConnectionPhase.ERROR && previousPhase != ConnectionPhase.ERROR) {
                    refreshPublicIpState(viaVpn = false, clearPrevious = true)
                }
                previousPhase = phase
            }
        }
    }

    fun refreshLogs() {
        _coreLogs.value = container.coreManager.getLogs(120)
    }

    fun clearLogs() {
        container.coreManager.clearLogs()
        _coreLogs.value = emptyList()
        postMessage("Logs cleared")
    }

    fun restoreDefaultSources() {
        viewModelScope.launch {
            try {
                val added = container.configRepository.restoreDefaultSources()
                postMessage(
                    if (added > 0) "$added preset source(s) added"
                    else "All ${com.example.subscriptions.DefaultSources.presets.size} preset sources are already configured"
                )
                refreshSecurityAudit()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                postMessage("ذخیرهٔ منابع پیش‌فرض به‌دلیل در دسترس نبودن رمزنگاری امن انجام نشد: ${error.message ?: "خطای Android Keystore"}")
            }
        }
    }

    fun dismissBatchSyncReport() {
        _lastBatchSyncResults.value = null
    }

    fun loadHealthHistory(serverId: Long) {
        viewModelScope.launch {
            _serverHealthHistory.value = container.database.serverHealthDao().getRecentForServer(serverId, limit = 25)
        }
    }

    fun probeSingleServer(server: ServerEntity) {
        if (_isProbingSingle.value) return
        if (!supportsTcpPreflight(server)) {
            postMessage("این نود UDP/QUIC/WireGuard است؛ آزمون TCP برای آن معتبر نیست. برای بررسی، اتصال واقعی VPN را امتحان کنید.")
            return
        }
        viewModelScope.launch {
            _isProbingSingle.value = true
            val weights = SmartSelector.Weights.fromSettings(container.settingsRepository.get())
            val m = container.healthChecker.probeServer(server)
            val fails = if (m.status == "UNREACHABLE") server.consecutiveFailures + 1 else 0
            val updatedBase = server.copy(
                healthStatus = m.status,
                latencyMs = m.latencyMs,
                jitterMs = m.jitterMs,
                packetLossPct = m.packetLossPct,
                dnsMs = m.dnsMs,
                stabilityScore = m.stabilityScore,
                successRate = m.successRate,
                lastTestedAt = System.currentTimeMillis(),
                consecutiveFailures = fails,
                cooldownUntil = if (fails > 0) SmartSelector.cooldownForFailures(fails) else 0L
            )
            val scored = SmartSelector.scoreServer(updatedBase, weights)
            container.configRepository.updateServerHealth(
                updatedBase.copy(compositeScore = scored.score, selectionRationale = "TCP-only preflight • ${scored.rationale}")
            )
            _serverHealthHistory.value = container.database.serverHealthDao().getRecentForServer(server.id, limit = 25)
            _isProbingSingle.value = false
            postMessage("Probed ${server.name}: ${m.status}" + (m.latencyMs?.let { " (${it}ms)" } ?: ""))
        }
    }

    fun runBoundedSpeedTest(server: ServerEntity, userConsented: Boolean) {
        if (_isRunningSpeedTest.value) return
        viewModelScope.launch {
            val st = container.settingsRepository.get()
            if (!userConsented) {
                postMessage("Speed test cancelled: consent required")
                return@launch
            }
            val active = connectionState.value.activeServer
            if (connectionState.value.phase != ConnectionPhase.CONNECTED || active?.id != server.id) {
                postMessage("برای سنجش سرعت واقعی، ابتدا همین سرور را انتخاب و به آن متصل شوید.")
                return@launch
            }
            _isRunningSpeedTest.value = true
            _speedTestStage.value = "Starting bounded VPN-routed test (max ${st.speedTestLimitMb} MB)…"
            val res = container.speedTester.runBoundedTest(
                limitMb = st.speedTestLimitMb,
                userConsented = true,
                proxyPort = st.socksPort,
                onStage = { stage -> _speedTestStage.value = stage }
            )
            if (res.success) {
                val weights = SmartSelector.Weights.fromSettings(st)
                val latestServer = container.configRepository.getServerById(server.id) ?: server
                val updated = latestServer.copy(
                    downloadMbps = res.downloadMbps ?: latestServer.downloadMbps,
                    uploadMbps = res.uploadMbps ?: latestServer.uploadMbps,
                    lastTestedAt = System.currentTimeMillis()
                )
                val scored = SmartSelector.scoreServer(updated, weights)
                container.configRepository.updateServerHealth(
                    updated.copy(
                        compositeScore = scored.score,
                        selectionRationale = "Native VPN speed test through Concord SOCKS • ${scored.rationale}"
                    )
                )
                postMessage(
                    "Speed test: ↓ ${res.downloadMbps?.let { "%.1f".format(it) } ?: "—"} / ↑ ${res.uploadMbps?.let { "%.1f".format(it) } ?: "—"} Mbps (${res.bytesTransferred / 1024} KB used)"
                )
            } else {
                postMessage("Speed test failed: ${res.error}")
            }
            _speedTestStage.value = null
            _isRunningSpeedTest.value = false
        }
    }

    fun refreshPublicIpNow() {
        viewModelScope.launch {
            val viaVpn = connectionState.value.phase == ConnectionPhase.CONNECTED
            refreshPublicIpState(viaVpn = viaVpn)
        }
    }

    private suspend fun refreshPublicIpState(viaVpn: Boolean, clearPrevious: Boolean = false) {
        val prior = _publicIpState.value
        _publicIpState.value = prior.copy(isLoading = true, viaVpn = viaVpn, error = null)
        val port = if (viaVpn) container.settingsRepository.get().socksPort else null
        val ip = container.publicIpChecker.fetch(proxyPort = port)
        _publicIpState.value = _publicIpState.value.copy(
            currentIp = ip,
            previousIp = if (clearPrevious) null else prior.previousIp,
            isLoading = false,
            viaVpn = viaVpn,
            error = if (ip == null) {
                if (viaVpn) "از طریق سرور انتخاب‌شده پاسخ IP دریافت نشد."
                else "سرویس نمایش IP در دسترس نیست."
            } else null,
            lastUpdatedAt = if (ip != null) System.currentTimeMillis() else prior.lastUpdatedAt
        )
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun postMessage(msg: String) {
        _bannerMessage.value = msg
    }

    fun toggleConnect() {
        viewModelScope.launch {
            val phase = connectionState.value.phase
            when (phase) {
                ConnectionPhase.CONNECTED, ConnectionPhase.CONNECTING, ConnectionPhase.RECOVERING -> {
                    container.connectionManager.disconnect()
                }
                ConnectionPhase.ERROR -> {
                    container.connectionManager.disconnect(reason = "RETRY_AFTER_ERROR")
                    val st = container.settingsRepository.get()
                    val chosen = st.selectedServerId?.let { id -> container.configRepository.getServerById(id) }
                    container.connectionManager.connect(chosen, st)
                }
                ConnectionPhase.DISCONNECTED -> {
                    val st = container.settingsRepository.get()
                    val chosen = st.selectedServerId?.let { id -> container.configRepository.getServerById(id) }
                    container.connectionManager.connect(chosen, st)
                }
                ConnectionPhase.DISCONNECTING -> { /* Wait for active teardown */ }
            }
            refreshSecurityAudit()
        }
    }

    fun deleteServer(server: ServerEntity) {
        viewModelScope.launch {
            val active = connectionState.value.activeServer
            val phase = connectionState.value.phase
            if (phase in setOf(ConnectionPhase.CONNECTED, ConnectionPhase.CONNECTING, ConnectionPhase.RECOVERING) &&
                active?.id == server.id
            ) {
                postMessage("برای حذف سرور در حال استفاده، ابتدا اتصال را قطع کنید.")
                return@launch
            }
            container.configRepository.deleteServer(server.id)
            val st = container.settingsRepository.get()
            if (st.selectedServerId == server.id) {
                container.settingsRepository.update { it.copy(selectedServerId = null) }
            }
            postMessage("کانفیگ «${server.name}» از فهرست این دستگاه حذف شد.")
        }
    }

    fun selectServer(server: ServerEntity) {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(selectedServerId = server.id) }
            postMessage("${server.name} selected")
        }
    }

    fun runSmartSelection() {
        // Fast-scan all TCP candidates, then confirm only the strongest few.
        if (_isProbing.value) return
        probeAllServers(selectBestAfter = true)
    }

    fun probeAllServers() = probeAllServers(selectBestAfter = false)

    fun cancelProbeAllServers() {
        probeJob?.cancel()
    }

    private fun supportsTcpPreflight(server: ServerEntity): Boolean {
        val protocol = server.protocol.uppercase()
        val network = server.network.lowercase()
        return protocol !in setOf("HYSTERIA2", "TUIC", "WIREGUARD") &&
            !network.contains("udp") && !network.contains("quic")
    }

    private suspend fun applyProbeResults(
        servers: List<ServerEntity>,
        results: Map<Long, com.example.network.HealthChecker.HealthMeasurement>,
        weights: SmartSelector.Weights
    ) {
        for (server in servers) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val measurement = results[server.id] ?: continue
            val failures = if (measurement.status == "UNREACHABLE") server.consecutiveFailures + 1 else 0
            val updated = server.copy(
                healthStatus = measurement.status,
                latencyMs = measurement.latencyMs,
                jitterMs = measurement.jitterMs,
                packetLossPct = measurement.packetLossPct,
                dnsMs = measurement.dnsMs,
                stabilityScore = measurement.stabilityScore,
                successRate = measurement.successRate,
                lastTestedAt = System.currentTimeMillis(),
                consecutiveFailures = failures,
                cooldownUntil = if (failures > 0) SmartSelector.cooldownForFailures(failures) else 0L
            )
            val scored = SmartSelector.scoreServer(updated, weights)
            container.configRepository.updateServerHealth(
                updated.copy(compositeScore = scored.score, selectionRationale = "TCP-only preflight • ${scored.rationale}")
            )
        }
    }

    private fun probeAllServers(selectBestAfter: Boolean) {
        if (_isProbing.value) return
        probeJob = viewModelScope.launch {
            _isProbing.value = true
            var cancelled = false
            try {
                val allServers = container.configRepository.getAllServers()
                if (allServers.isEmpty()) {
                    postMessage("هیچ سروری برای آزمایش وجود ندارد.")
                    return@launch
                }
                val tcpServers = allServers.filter(::supportsTcpPreflight)
                val udpServers = allServers.size - tcpServers.size
                val currentSettings = container.settingsRepository.get()
                val currentNetwork = container.networkMonitor.readCurrentSnapshot()
                val weights = BestLocationAdvisor.weightsFor(currentSettings, currentNetwork)

                // Stage 1: one fast real TCP connect per TCP-capable node, highly parallel.
                val quickResults: Map<Long, com.example.network.HealthChecker.HealthMeasurement> =
                    if (tcpServers.isEmpty()) emptyMap() else {
                    container.healthChecker.probeBatch(
                        servers = tcpServers,
                        maxConcurrency = 24,
                        samples = 1,
                        timeoutMs = 1_400
                    ) { done, total ->
                        _probeProgress.value = done to (total + if (selectBestAfter) 8 else 0)
                    }
                }
                applyProbeResults(tcpServers, quickResults, weights)

                var confirmedCount = 0
                if (selectBestAfter) {
                    // Stage 2: only recheck the top eight eligible TCP candidates with two samples.
                    val latestAfterQuick = container.configRepository.getAllServers()
                    val confirmationList = latestAfterQuick
                        .filter(::supportsTcpPreflight)
                        .map { SmartSelector.scoreServer(it, weights) }
                        .filter { it.eligible }
                        .sortedByDescending { it.score }
                        .take(8)
                        .map { it.server }

                    if (confirmationList.isNotEmpty()) {
                        val confirmResults = container.healthChecker.probeBatch(
                            servers = confirmationList,
                            maxConcurrency = 8,
                            samples = 2,
                            timeoutMs = 1_700
                        ) { done, total ->
                            _probeProgress.value = (tcpServers.size + done) to (tcpServers.size + total)
                        }
                        applyProbeResults(confirmationList, confirmResults, weights)
                        confirmedCount = confirmResults.count { it.value.status == "HEALTHY" }
                    }

                    val latest = container.configRepository.getAllServers()
                    val settings = container.settingsRepository.get()
                    val best = BestLocationAdvisor.recommend(
                        servers = latest,
                        settings = settings,
                        network = container.networkMonitor.readCurrentSnapshot()
                    )
                    if (best != null) {
                        container.configRepository.updateServerHealth(best.server)
                        container.settingsRepository.update { it.copy(selectedServerId = best.server.id) }
                        val evidenceHint = when (best.evidence) {
                            BestLocationRecommendation.Evidence.PREVIOUSLY_CONNECTED -> " • اتصال موفق قبلی"
                            BestLocationRecommendation.Evidence.TCP_REACHABLE -> " • پاسخ‌گویی TCP؛ تونل باید جداگانه تأیید شود"
                        }
                        postMessage("بهترین مسیر برای شبکه فعلی: ${best.server.countryName} • ${best.server.name} • ${best.server.latencyMs ?: "—"} ms$evidenceHint")
                    } else {
                        postMessage("هیچ نود قابل‌رتبه‌بندی پیدا نشد؛ نودهای UDP نیاز به اتصال بومی موفق دارند.")
                    }
                    postMessage("تأیید نهایی: $confirmedCount گزینه از حداکثر ۸ نامزد برتر سالم بود؛ $udpServers نود UDP/QUIC از تست TCP کنار گذاشته شد.")
                } else {
                    val healthyCount = quickResults.values.count { it.status == "HEALTHY" }
                    val unknownCount = quickResults.values.count { it.status == "UNKNOWN" }
                    postMessage("آزمایش سریع پایان یافت: $healthyCount سالم، $unknownCount نامشخص از ${tcpServers.size} نود TCP؛ $udpServers نود UDP/QUIC با تست TCP سنجیده نشد.")
                }
            } catch (cancel: CancellationException) {
                cancelled = true
                throw cancel
            } catch (t: Throwable) {
                postMessage("خطا در آزمایش سرورها: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                _probeProgress.value = null
                _isProbing.value = false
                probeJob = null
                if (cancelled) postMessage("آزمایش سرورها متوقف شد.")
            }
        }
    }

    fun addUrlSource(name: String, description: String, url: String) {
        viewModelScope.launch {
            try {
                val validationError = container.sourceFetcher.validateUrl(url)
                if (validationError != null) {
                    postMessage("Blocked: $validationError")
                    return@launch
                }
                val id = container.configRepository.addSource(name, description, "URL", url)
                val src = container.configRepository.getSourceById(id)
                if (src == null) {
                    postMessage("منبع ذخیره نشد؛ دوباره تلاش کنید.")
                    return@launch
                }
                if (src.url.isBlank()) {
                    postMessage(src.lastError ?: "ذخیرهٔ امن لینک اشتراک ناموفق بود؛ اتصال شبکه انجام نشد.")
                    return@launch
                }
                _isRefreshingSources.value = true
                val res = try {
                    container.sourceManager.refreshSource(src)
                } finally {
                    _isRefreshingSources.value = false
                }
                if (res.success) {
                    val scanSummary = res.report?.selectionSummary?.let { " • $it" }.orEmpty()
                    postMessage("Added '${res.sourceName}': ${res.report?.activeNodeCount ?: res.report?.validNodes?.size ?: 0} active, ${res.report?.duplicateCount ?: 0} dup$scanSummary")
                } else {
                    postMessage("Source saved with error: ${res.error}")
                }
                refreshSecurityAudit()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _isRefreshingSources.value = false
                postMessage("ذخیرهٔ امن لینک اشتراک انجام نشد: ${error.message ?: "خطای Android Keystore"}")
            }
        }
    }

    fun updateSource(source: SourceEntity, name: String, description: String, url: String) {
        viewModelScope.launch {
            try {
                if (source.sourceType == "URL") {
                    val err = container.sourceFetcher.validateUrl(url)
                    if (err != null) {
                        postMessage("Blocked: $err")
                        return@launch
                    }
                }
                container.configRepository.updateSourceMetadata(
                    source.copy(name = name.trim().take(80), description = description.trim().take(240), url = url.trim())
                )
                postMessage("Source updated")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                postMessage("به‌روزرسانی منبع انجام نشد: ${error.message ?: "خطای Android Keystore"}")
            }
        }
    }

    fun importTextSource(name: String, description: String, sourceType: String, content: String) {
        viewModelScope.launch {
            if (content.isBlank()) {
                postMessage("Input content is empty")
                return@launch
            }
            val res = container.sourceManager.importTextSource(name, description, sourceType, content)
            if (res.success) {
                postMessage("Imported '${res.sourceName}': ${res.report?.validNodes?.size ?: 0} valid, ${res.report?.duplicateCount ?: 0} dup, ${res.report?.invalidEntries?.size ?: 0} invalid")
            } else {
                postMessage("Import error: ${res.error}")
            }
            refreshSecurityAudit()
        }
    }

    fun toggleSourceEnabled(source: SourceEntity, enabled: Boolean) {
        viewModelScope.launch {
            container.configRepository.setSourceEnabled(source.id, enabled)
        }
    }

    fun deleteSource(source: SourceEntity) {
        viewModelScope.launch {
            container.configRepository.deleteSource(source.id)
            postMessage("Deleted source '${source.name}'")
            refreshSecurityAudit()
        }
    }

    fun refreshSource(source: SourceEntity) {
        viewModelScope.launch {
            _isRefreshingSources.value = true
            val res = container.sourceManager.refreshSource(source)
            _isRefreshingSources.value = false
            val scanSummary = res.report?.selectionSummary?.let { " • $it" }.orEmpty()
            postMessage(
                if (res.success) "Refreshed '${res.sourceName}': ${res.report?.activeNodeCount ?: res.report?.validNodes?.size ?: 0} active$scanSummary"
                else "Error refreshing '${res.sourceName}': ${res.error ?: res.report?.selectionSummary}"
            )
            refreshSecurityAudit()
        }
    }

    fun refreshAllSources() {
        viewModelScope.launch {
            _isRefreshingSources.value = true
            val results = container.sourceManager.refreshAllEnabled()
            _isRefreshingSources.value = false
            _lastBatchSyncResults.value = results
            val ok = results.count { it.success }
            val retained = results.sumOf { it.report?.activeNodeCount ?: it.report?.validNodes?.size ?: 0 }
            postMessage("Synced $ok / ${results.size} sources; $retained active nodes retained (max 30 per source)")
            refreshSecurityAudit()
        }
    }

    fun loadRevisions(sourceId: Long) {
        viewModelScope.launch {
            _revisionsForSource.value = container.database.configurationDao().getBySource(sourceId)
        }
    }

    fun rollbackSource(sourceId: Long, configId: Long) {
        viewModelScope.launch {
            val res = container.configRepository.rollbackToRevision(sourceId, configId)
            loadRevisions(sourceId)
            postMessage(if (res != null) "Rolled back (${res.validNodes.size} valid nodes)" else "Rollback failed")
        }
    }

    fun runDiagnostics() {
        if (_isRunningDiagnostics.value) return
        viewModelScope.launch {
            _isRunningDiagnostics.value = true
            val settings = container.settingsRepository.get()
            val snap = container.diagnosticEngine.runFullDiagnostics(settings.socksPort)
            refreshSecurityAudit()
            _isRunningDiagnostics.value = false
            postMessage("Diagnostics complete: ${snap.report.overallStatus}")
        }
    }

    fun refreshSecurityAudit() {
        viewModelScope.launch {
            val st = container.settingsRepository.get()
            val srcs = container.configRepository.getAllSources()
            _securityChecks.value = container.securityCenter.runAudit(st, srcs)
        }
    }

    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        viewModelScope.launch {
            val previous = container.settingsRepository.get()
            val updated = container.settingsRepository.update(transform)
            container.updateScheduler.start(updated.backgroundMonitoring)
            if (!previous.autoConnect && updated.autoConnect) {
                container.connectionManager.onAutoConnectEnabled(updated)
            }
            refreshSecurityAudit()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            container.historyRepository.clearAll()
            postMessage("Connection history cleared")
        }
    }

    suspend fun exportHistoryCsv(): String = ExportManager.historyToCsv(container.historyRepository.getAll())

    suspend fun exportHistoryJson(): String = ExportManager.historyToJson(container.historyRepository.getAll())

    suspend fun buildShareableReport(): String? {
        val latest = container.diagnosticsRepository.getAll().firstOrNull() ?: return null
        return ExportManager.buildShareableDiagnosticReport(latest, container.coreManager.getLogs(30), redactIp = true)
    }

    suspend fun exportBackupJson(): String = container.backupManager.exportBackupJson(includeSecrets = false)

    fun restoreBackupJson(json: String) {
        viewModelScope.launch {
            val res = container.backupManager.restoreFromJson(json)
            postMessage(
                if (res.success) "Restored ${res.restoredSources} source(s) and settings"
                else "Restore failed: ${res.error}"
            )
            refreshSecurityAudit()
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
