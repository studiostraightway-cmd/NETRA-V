package com.example

import android.app.Application
import com.example.di.AppContainer
import com.example.core.YaldaVpnService
import com.example.widget.NetraWidget
import com.example.widget.NetraWidgetSnapshot
import com.example.widget.NetraWidgetState
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class YaldaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        YaldaVpnService.setDisconnectRequestHandler {
            container.appScope.launch {
                container.connectionManager.disconnect(reason = "NOTIFICATION_DISCONNECT")
            }
        }

        // Refresh only when visible connection information changes, not on the
        // per-second telemetry ticker.
        container.appScope.launch {
            combine(
                container.connectionManager.state,
                container.settingsRepository.settings
            ) { connection, settings ->
                NetraWidgetSnapshot(
                    phase = connection.phase.name,
                    serverName = connection.activeServer?.name.orEmpty(),
                    countryName = connection.activeServer?.countryName.orEmpty(),
                    languageCode = settings.languageCode
                )
            }.distinctUntilChanged().collect { snapshot ->
                NetraWidgetState.save(this@YaldaApplication, snapshot)
                runCatching {
                    val widget = NetraWidget()
                    val ids = GlanceAppWidgetManager(this@YaldaApplication)
                        .getGlanceIds(NetraWidget::class.java)
                    if (ids.isNotEmpty()) widget.updateAll(this@YaldaApplication)
                }
            }
        }
    }
}
