package com.example.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.security.KillSwitchPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Real Android VpnService establishing a local TUN interface with:
 * - Explicit IPv4 / IPv6 route control (`BLOCK`, `TUNNEL`, `ALLOW`)
 * - Forced tunnel DNS servers when DNS protection is enabled
 * - Split-tunnel bypass packages
 * - Fail-closed Kill Switch sinkhole mode during recovery
 * - Foreground service notification complying with API 34+ `specialUse` policy
 */
class YaldaVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val action = intent?.action ?: ACTION_DISCONNECT
        when (action) {
            ACTION_START -> {
                val nodeName = intent?.getStringExtra(EXTRA_NODE_NAME) ?: "Node"
                val dns = intent?.getStringExtra(EXTRA_DNS) ?: "1.1.1.1"
                val ipv6Policy = intent?.getStringExtra(EXTRA_IPV6_POLICY) ?: "BLOCK"
                val bypassRaw = intent?.getStringExtra(EXTRA_BYPASS_PACKAGES).orEmpty()
                val killSwitch = intent?.getBooleanExtra(EXTRA_KILL_SWITCH, true) ?: true

                promoteForeground(
                    getString(R.string.vpn_notification_connecting),
                    showDisconnect = true
                )
                establishTun(nodeName, dns, ipv6Policy, bypassRaw, killSwitch, isBlockMode = false)
            }
            ACTION_HOLD_KILL_SWITCH -> {
                promoteForeground(
                    getString(R.string.vpn_notification_killswitch),
                    showDisconnect = true
                )
                establishTun("KillSwitch", "1.1.1.1", "BLOCK", "", true, isBlockMode = true)
            }
            ACTION_DISCONNECT -> {
                teardownTun()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        teardownTun()
        _serviceState.value = TunnelServiceState(isRunning = false, lastError = "VPN permission revoked by system")
        super.onRevoke()
    }

    override fun onDestroy() {
        teardownTun()
        super.onDestroy()
    }

    private fun establishTun(
        nodeName: String,
        dnsIp: String,
        ipv6Policy: String,
        bypassRaw: String,
        killSwitch: Boolean,
        isBlockMode: Boolean
    ) {
        try {
            teardownTun()
            val builder = Builder()
                .setSession("NETRA VPN - $nodeName")
                .setMtu(1500)
                .addAddress("10.88.0.2", 30)
                .addRoute("0.0.0.0", 0)
                .setBlocking(false)

            // IPv6 handling: BLOCK routes all IPv6 into the tunnel to prevent leakage outside the TUN.
            when (ipv6Policy.uppercase()) {
                "BLOCK", "TUNNEL" -> {
                    builder.addAddress("fd00:88::2", 126)
                    builder.addRoute("::", 0)
                }
            }

            // Force clean DNS IP into tunnel interface (extract IP if DoH URL was passed)
            val resolvedDns = when {
                dnsIp.contains("1.1.1.1") -> "1.1.1.1"
                dnsIp.contains("8.8.8.8") -> "8.8.8.8"
                dnsIp.contains("9.9.9.9") -> "9.9.9.9"
                dnsIp.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$""")) -> dnsIp
                else -> "1.1.1.1"
            }
            builder.addDnsServer(resolvedDns)

            // Exclude our own app so health checks / core outbound sockets never loop infinitely
            runCatching { builder.addDisallowedApplication(packageName) }

            if (!isBlockMode) {
                KillSwitchPolicy.parseBypassPackages(bypassRaw).forEach { pkg ->
                    runCatching { builder.addDisallowedApplication(pkg) }
                }
            }

            val pfd = builder.establish()
            if (pfd != null) {
                tunInterface = pfd
                _serviceState.value = TunnelServiceState(
                    isRunning = true,
                    tunFd = pfd.fd,
                    killSwitchHoldMode = isBlockMode,
                    ipv6Routed = ipv6Policy.uppercase() in setOf("BLOCK", "TUNNEL"),
                    dnsServer = resolvedDns,
                    activeNodeName = if (isBlockMode) null else nodeName,
                    lastError = null
                )
                val statusText = if (isBlockMode) {
                    getString(R.string.vpn_notification_killswitch)
                } else {
                    "${getString(R.string.vpn_notification_connected)} ($nodeName)"
                }
                updateNotification(statusText, showDisconnect = true)
            } else {
                _serviceState.value = TunnelServiceState(
                    isRunning = false,
                    lastError = "Android VpnService.Builder.establish() returned null"
                )
                stopSelf()
            }
        } catch (t: Throwable) {
            _serviceState.value = TunnelServiceState(
                isRunning = false,
                lastError = t.message ?: t.javaClass.simpleName
            )
            if (!killSwitch) stopSelf()
        }
    }

    private fun teardownTun() {
        runCatching { tunInterface?.close() }
        tunInterface = null
        _serviceState.value = TunnelServiceState(isRunning = false, tunFd = -1)
    }

    private fun promoteForeground(text: String, showDisconnect: Boolean) {
        val notification = buildNotification(text, showDisconnect)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String, showDisconnect: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text, showDisconnect))
    }

    private fun buildNotification(text: String, showDisconnect: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.vpn_notification_title))
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (showDisconnect) {
            val stopIntent = Intent(this, YaldaVpnService::class.java).apply { action = ACTION_DISCONNECT }
            val stopPending = PendingIntent.getService(
                this,
                1,
                stopIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, getString(R.string.vpn_action_disconnect), stopPending)
        }
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    data class TunnelServiceState(
        val isRunning: Boolean = false,
        val tunFd: Int = -1,
        val killSwitchHoldMode: Boolean = false,
        val ipv6Routed: Boolean = false,
        val dnsServer: String? = null,
        val activeNodeName: String? = null,
        val lastError: String? = null
    )

    companion object {
        const val ACTION_START = "com.example.yalda.VPN_START"
        const val ACTION_DISCONNECT = "com.example.yalda.VPN_DISCONNECT"
        const val ACTION_HOLD_KILL_SWITCH = "com.example.yalda.VPN_KILL_SWITCH_HOLD"

        const val EXTRA_NODE_NAME = "extra_node_name"
        const val EXTRA_DNS = "extra_dns"
        const val EXTRA_IPV6_POLICY = "extra_ipv6_policy"
        const val EXTRA_BYPASS_PACKAGES = "extra_bypass_packages"
        const val EXTRA_KILL_SWITCH = "extra_kill_switch"

        private const val CHANNEL_ID = "yalda_vpn_tunnel_channel"
        private const val NOTIFICATION_ID = 2001

        private val _serviceState = MutableStateFlow(TunnelServiceState())
        val serviceState: StateFlow<TunnelServiceState> = _serviceState.asStateFlow()

        fun startTunnelIntent(
            context: Context,
            nodeName: String,
            dns: String,
            ipv6Policy: String,
            bypassPackages: String,
            killSwitch: Boolean
        ): Intent = Intent(context, YaldaVpnService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_NODE_NAME, nodeName)
            putExtra(EXTRA_DNS, dns)
            putExtra(EXTRA_IPV6_POLICY, ipv6Policy)
            putExtra(EXTRA_BYPASS_PACKAGES, bypassPackages)
            putExtra(EXTRA_KILL_SWITCH, killSwitch)
        }

        fun holdKillSwitchIntent(context: Context): Intent =
            Intent(context, YaldaVpnService::class.java).apply { action = ACTION_HOLD_KILL_SWITCH }

        fun stopTunnelIntent(context: Context): Intent =
            Intent(context, YaldaVpnService::class.java).apply { action = ACTION_DISCONNECT }

        fun forceClearState() {
            _serviceState.value = TunnelServiceState(isRunning = false, tunFd = -1)
        }
    }
}
