package com.example.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.yalda.vpn.PlatformHost
import java.lang.ref.WeakReference
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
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
    /** Detached duplicate transferred once to Concord using adoptFd(). */
    private var pendingNativeTunFd: Int = -1
    private val packageCache = ConcurrentHashMap<Int, String>()
    private val platformHost = object : PlatformHost {
        override fun protect(fd: Int): Boolean =
            runCatching { this@YaldaVpnService.protect(fd) }.getOrDefault(false)

        override fun resolveUid(protocol: Int, source: String, target: String): Int {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1
            return try {
                val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val local = parseSocketAddress(source) ?: return -1
                val remote = parseSocketAddress(target) ?: return -1
                manager.getConnectionOwnerUid(protocol, local, remote)
            } catch (_: Throwable) {
                -1
            }
        }

        override fun resolvePackage(uid: Int): String {
            packageCache[uid]?.let { return it }
            val name = runCatching { packageManager.getPackagesForUid(uid)?.firstOrNull().orEmpty() }
                .getOrDefault("")
            if (name.isNotEmpty()) packageCache[uid] = name
            return name
        }
    }

    override fun onCreate() {
        super.onCreate()
        synchronized(instanceLock) { activeInstance = WeakReference(this) }
    }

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
            ACTION_ENGINE_CONNECTED -> {
                val nodeName = intent?.getStringExtra(EXTRA_NODE_NAME) ?: "Selected node"
                val current = _serviceState.value
                if (tunInterface != null && current.isRunning && current.tunFd >= 0 && !current.killSwitchHoldMode) {
                    _serviceState.value = current.copy(engineConnected = true, activeNodeName = nodeName, lastError = null)
                    updateNotification("${getString(R.string.vpn_notification_connected)} ($nodeName)", showDisconnect = true)
                } else {
                    _serviceState.value = current.copy(
                        engineConnected = false,
                        lastError = "Native engine reported RUNNING without an active TUN interface."
                    )
                }
            }
            ACTION_REQUEST_DISCONNECT -> {
                val handler = disconnectRequestHandler
                if (handler != null) handler.invoke() else {
                    teardownTun()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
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
        runCatching { disconnectRequestHandler?.invoke() }
        teardownTun()
        _serviceState.value = TunnelServiceState(
            isRunning = false, tunFd = -1, engineConnected = false,
            lastError = "VPN permission revoked by system"
        )
        super.onRevoke()
    }

    override fun onDestroy() {
        teardownTun()
        synchronized(instanceLock) {
            if (activeInstance?.get() === this) activeInstance = null
        }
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
                .setMtu(1400)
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

            val resolvedDns = resolveAndroidDnsAddress(dnsIp)
            if (resolvedDns == null) {
                _serviceState.value = TunnelServiceState(
                    isRunning = false, engineConnected = false,
                    lastError = "Unsupported Android VPN DNS endpoint. Use a valid IP or supported DoH provider."
                )
                stopSelf()
                return
            }
            builder.addDnsServer(resolvedDns)

            // Exclude our own app so native core sockets cannot loop into the VPN.
            runCatching { builder.addDisallowedApplication(packageName) }

            if (!isBlockMode) {
                KillSwitchPolicy.parseBypassPackages(bypassRaw).forEach { pkg ->
                    runCatching { builder.addDisallowedApplication(pkg) }
                }
            }

            val pfd = builder.establish()
            if (pfd != null) {
                // Keep Android's descriptor and pass a duplicate to Concord; ownership is explicit.
                val detachedNativeFd = ParcelFileDescriptor.dup(pfd.fileDescriptor).detachFd()
                if (detachedNativeFd < 0) {
                    pfd.close()
                    throw IllegalStateException("Could not duplicate Android TUN descriptor")
                }
                tunInterface = pfd
                pendingNativeTunFd = detachedNativeFd
                _serviceState.value = TunnelServiceState(
                    isRunning = true,
                    tunFd = detachedNativeFd,
                    engineConnected = false,
                    killSwitchHoldMode = isBlockMode,
                    ipv6Routed = ipv6Policy.uppercase() in setOf("BLOCK", "TUNNEL"),
                    dnsServer = resolvedDns,
                    activeNodeName = if (isBlockMode) null else nodeName,
                    lastError = null
                )
                val statusText = if (isBlockMode) getString(R.string.vpn_notification_killswitch)
                    else getString(R.string.vpn_notification_connecting)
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

    private fun resolveAndroidDnsAddress(endpoint: String): String? {
        val value = endpoint.trim()
        if (value.isEmpty()) return null
        val ipv4 = value.split('.')
        if (ipv4.size == 4 && ipv4.all { part ->
                part.isNotEmpty() && part.all(Char::isDigit) && (part.toIntOrNull()?.let { it in 0..255 } == true)
            }) return value
        if (value.contains(':') && value.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
            return runCatching {
                val address = InetAddress.getByName(value)
                if (address is Inet6Address) address.hostAddress else null
            }.getOrNull()
        }
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null || uri.fragment != null) return null
        return when (uri.host.lowercase()) {
            "1.1.1.1", "one.one.one.one", "cloudflare-dns.com" -> "1.1.1.1"
            "8.8.8.8", "dns.google" -> "8.8.8.8"
            "9.9.9.9", "dns.quad9.net" -> "9.9.9.9"
            else -> null
        }
    }

    private fun parseSocketAddress(raw: String): InetSocketAddress? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val host: String
        val port: Int
        if (text.startsWith("[")) {
            val close = text.indexOf(']')
            if (close <= 1 || close + 2 >= text.length || text[close + 1] != ':') return null
            host = text.substring(1, close)
            port = text.substring(close + 2).toIntOrNull() ?: return null
        } else {
            val colon = text.lastIndexOf(':')
            if (colon <= 0 || colon == text.lastIndex) return null
            host = text.substring(0, colon)
            port = text.substring(colon + 1).toIntOrNull() ?: return null
        }
        if (port !in 1..65535) return null
        return InetSocketAddress(InetAddress.getByName(host), port)
    }

    @Synchronized
    private fun teardownTun() {
        val pending = pendingNativeTunFd
        pendingNativeTunFd = -1
        if (pending >= 0) runCatching { ParcelFileDescriptor.adoptFd(pending).close() }
        runCatching { tunInterface?.close() }
        tunInterface = null
        _serviceState.value = TunnelServiceState(isRunning = false, tunFd = -1, engineConnected = false)
    }

    @Synchronized
    private fun consumePendingNativeTunFd(expectedFd: Int): Int {
        if (expectedFd < 0 || expectedFd != pendingNativeTunFd) return -1
        val result = pendingNativeTunFd
        pendingNativeTunFd = -1
        return result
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
            val stopIntent = Intent(this, YaldaVpnService::class.java).apply { action = ACTION_REQUEST_DISCONNECT }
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
        val engineConnected: Boolean = false,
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
        const val ACTION_ENGINE_CONNECTED = "com.example.yalda.VPN_ENGINE_CONNECTED"
        const val ACTION_REQUEST_DISCONNECT = "com.example.yalda.VPN_REQUEST_DISCONNECT"

        const val EXTRA_NODE_NAME = "extra_node_name"
        const val EXTRA_DNS = "extra_dns"
        const val EXTRA_IPV6_POLICY = "extra_ipv6_policy"
        const val EXTRA_BYPASS_PACKAGES = "extra_bypass_packages"
        const val EXTRA_KILL_SWITCH = "extra_kill_switch"

        private const val CHANNEL_ID = "yalda_vpn_tunnel_channel"
        private const val NOTIFICATION_ID = 2001

        private val _serviceState = MutableStateFlow(TunnelServiceState())
        val serviceState: StateFlow<TunnelServiceState> = _serviceState.asStateFlow()
        private val instanceLock = Any()
        private var activeInstance: WeakReference<YaldaVpnService>? = null
        @Volatile private var disconnectRequestHandler: (() -> Unit)? = null

        fun setDisconnectRequestHandler(handler: (() -> Unit)?) {
            disconnectRequestHandler = handler
        }

        fun platformHostOrThrow(): PlatformHost = synchronized(instanceLock) {
            activeInstance?.get()?.platformHost
                ?: throw IllegalStateException("VPN service is not active; cannot register Concord platform host")
        }

        fun consumePendingNativeTunFd(expectedFd: Int): Int = synchronized(instanceLock) {
            activeInstance?.get()?.consumePendingNativeTunFd(expectedFd) ?: -1
        }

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

        fun markEngineConnectedIntent(context: Context, nodeName: String): Intent =
            Intent(context, YaldaVpnService::class.java).apply {
                action = ACTION_ENGINE_CONNECTED
                putExtra(EXTRA_NODE_NAME, nodeName)
            }

        fun stopTunnelIntent(context: Context): Intent =
            Intent(context, YaldaVpnService::class.java).apply { action = ACTION_DISCONNECT }

        fun forceClearState() {
            _serviceState.value = TunnelServiceState(isRunning = false, tunFd = -1, engineConnected = false)
        }
    }
}
