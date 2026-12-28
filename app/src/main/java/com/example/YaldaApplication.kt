package com.example

import android.app.Application
import com.example.di.AppContainer
import com.example.core.YaldaVpnService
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
    }
}
