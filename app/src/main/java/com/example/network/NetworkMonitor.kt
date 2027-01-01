package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TransportType {
    WIFI, CELLULAR, ETHERNET, VPN, OTHER, NONE
}

data class NetworkSnapshot(
    val isConnected: Boolean = false,
    val transport: TransportType = TransportType.NONE,
    val hasValidatedInternet: Boolean = false,
    val isMetered: Boolean = false,
    val changeTimestamp: Long = System.currentTimeMillis(),
    val isVpnActive: Boolean = false
)

/**
 * Monitors real Android network state and transport transitions (Wi-Fi <-> Mobile Data, loss/restore)
 * via ConnectivityManager.NetworkCallback.
 */
class NetworkMonitor(context: Context) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _state = MutableStateFlow(readCurrentSnapshot())
    val state: StateFlow<NetworkSnapshot> = _state.asStateFlow()

    private var registered = false
    private var onTransitionCallback: ((previous: NetworkSnapshot, current: NetworkSnapshot) -> Unit)? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = refresh()
    }

    fun start(onTransition: ((NetworkSnapshot, NetworkSnapshot) -> Unit)? = null) {
        onTransitionCallback = onTransition
        if (registered) return
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, callback)
            registered = true
        }
        _state.value = readCurrentSnapshot()
    }

    fun stop() {
        if (!registered) return
        runCatching { cm.unregisterNetworkCallback(callback) }
        registered = false
        onTransitionCallback = null
    }

    private fun refresh() {
        val prev = _state.value
        val next = readCurrentSnapshot()
        _state.value = next
        if (
            prev.isConnected != next.isConnected ||
            prev.hasValidatedInternet != next.hasValidatedInternet ||
            prev.transport != next.transport ||
            prev.isMetered != next.isMetered ||
            prev.isVpnActive != next.isVpnActive
        ) {
            onTransitionCallback?.invoke(prev, next)
        }
    }

    fun readCurrentSnapshot(): NetworkSnapshot {
        return runCatching {
            val active = cm.activeNetwork ?: return NetworkSnapshot(isConnected = false, transport = TransportType.NONE)
            val activeCaps = cm.getNetworkCapabilities(active)
                ?: return NetworkSnapshot(isConnected = false, transport = TransportType.NONE)
            val vpnActive = activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)

            // When the VPN is the default route, rank the available non-VPN network
            // underneath it. This prevents the app from mistaking its own VPN transport
            // for a physical Wi-Fi/mobile-network change and supports network-aware ranking.
            val caps = if (vpnActive) {
                cm.allNetworks.asSequence()
                    .filter { it != active }
                    .mapNotNull { network -> cm.getNetworkCapabilities(network) }
                    .filter { candidate ->
                        candidate.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                            !candidate.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    }
                    .sortedWith(
                        compareByDescending<NetworkCapabilities> {
                            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        }.thenByDescending {
                            it.hasCapability(NetworkCapabilities.TRANSPORT_WIFI)
                        }.thenBy {
                            !it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                        }
                    )
                    .firstOrNull() ?: activeCaps
            } else activeCaps

            val transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> TransportType.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> TransportType.CELLULAR
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> TransportType.ETHERNET
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> TransportType.VPN
                else -> TransportType.OTHER
            }
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            NetworkSnapshot(
                isConnected = internet,
                transport = transport,
                hasValidatedInternet = validated,
                isMetered = metered,
                isVpnActive = vpnActive
            )
        }.getOrDefault(NetworkSnapshot())
    }
}
