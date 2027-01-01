package com.example.di

import android.content.Context
import com.example.configuration.ConfigRepository
import com.example.core.ConcordAdapter
import com.example.core.CoreManager
import com.example.diagnostics.DiagnosticEngine
import com.example.network.ConnectionManager
import com.example.network.HealthChecker
import com.example.network.NetworkMonitor
import com.example.security.SecureStorage
import com.example.security.SecurityCenter
import com.example.storage.BackupManager
import com.example.storage.DiagnosticsRepository
import com.example.storage.HistoryRepository
import com.example.storage.SettingsRepository
import com.example.storage.YaldaDatabase
import com.example.subscriptions.SourceFetcher
import com.example.subscriptions.SourceManager
import com.example.subscriptions.UpdateScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * Manual dependency injection container cleanly wiring all Yalda VPN 2.0 modules.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database = YaldaDatabase.getInstance(appContext)
    val secureStorage = SecureStorage(appContext)
    val settingsRepository = SettingsRepository(database.appSettingsDao())
    val historyRepository = HistoryRepository(database.connectionHistoryDao())
    val diagnosticsRepository = DiagnosticsRepository(database.diagnosticReportDao())
    val backupManager = BackupManager(database, secureStorage)

    val configRepository = ConfigRepository(database, secureStorage)
    val sourceFetcher = SourceFetcher()
    val sourceManager = SourceManager(configRepository, sourceFetcher)
    val updateScheduler = UpdateScheduler(configRepository, sourceManager, appScope)

    val concordAdapter = ConcordAdapter(File(appContext.filesDir, "concord"))
    val coreManager = CoreManager(concordAdapter)

    val networkMonitor = NetworkMonitor(appContext)
    val healthChecker = HealthChecker(database.serverHealthDao())
    val speedTester = com.example.network.SpeedTester()
    val publicIpChecker = com.example.network.PublicIpChecker()
    val connectionManager = ConnectionManager(
        context = appContext,
        coreManager = coreManager,
        configRepository = configRepository,
        historyRepository = historyRepository,
        settingsRepository = settingsRepository,
        networkMonitor = networkMonitor,
        scope = appScope
    )

    val securityCenter = SecurityCenter(appContext, secureStorage, coreManager)
    val diagnosticEngine = DiagnosticEngine(networkMonitor, coreManager, diagnosticsRepository, publicIpChecker)
}
