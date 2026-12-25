package com.example.diagnostics

import com.example.core.CoreManager
import com.example.core.CoreState
import com.example.core.YaldaVpnService
import com.example.network.NetworkMonitor
import com.example.security.LogRedactor
import com.example.storage.DiagnosticReportEntity
import com.example.storage.DiagnosticsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Runs genuine, reproducible diagnostics against DNS, IPv4, IPv6, internet reachability,
 * TUN tunnel state, and Concord core health — saving each run to Room.
 */
class DiagnosticEngine(
    private val networkMonitor: NetworkMonitor,
    private val coreManager: CoreManager,
    private val repository: DiagnosticsRepository
) {
    data class DiagnosticSnapshot(
        val report: DiagnosticReportEntity,
        val details: Map<String, String>
    )

    suspend fun runFullDiagnostics(): DiagnosticSnapshot = withContext(Dispatchers.IO) {
        val details = linkedMapOf<String, String>()

        // 1. DNS Resolution Check
        val dnsStart = System.nanoTime()
        val dnsAddresses = runCatching { InetAddress.getAllByName("one.one.one.one") }.getOrNull()
        val dnsMs = ((System.nanoTime() - dnsStart) / 1_000_000L).toInt()
        val dnsStatus = if (!dnsAddresses.isNullOrEmpty()) "PASS" else "FAIL"
        details["dns"] = if (dnsStatus == "PASS") {
            "Resolved one.one.one.one in ${dnsMs}ms (${dnsAddresses!!.size} record(s))"
        } else {
            "DNS lookup failed for one.one.one.one"
        }

        // 2. IPv4 reachability
        val hasV4Record = dnsAddresses?.any { it is Inet4Address } == true
        val ipv4Reach = probeSocket("1.1.1.1", 443, 2500)
        val ipv4Status = when {
            ipv4Reach.first -> "PASS"
            hasV4Record -> "WARN"
            else -> "FAIL"
        }
        details["ipv4"] = if (ipv4Reach.first) {
            "TCP 1.1.1.1:443 reachable in ${ipv4Reach.second}ms"
        } else {
            "TCP 1.1.1.1:443 unreachable (${ipv4Reach.third ?: "timeout"})"
        }

        // 3. IPv6 resolution / reachability
        val ipv6Addr = dnsAddresses?.firstOrNull { it is Inet6Address }
        val ipv6Status = if (ipv6Addr != null) {
            val v6Probe = probeSocket(ipv6Addr.hostAddress ?: "2606:4700:4700::1111", 443, 2000)
            details["ipv6"] = if (v6Probe.first) "IPv6 route reachable (${v6Probe.second}ms)" else "IPv6 record resolved; direct route blocked/unreachable"
            if (v6Probe.first) "PASS" else "WARN"
        } else {
            details["ipv6"] = "No IPv6 DNS record or IPv6 disabled"
            "WARN"
        }

        // 4. Internet / NetworkMonitor status
        val netSnap = networkMonitor.readCurrentSnapshot()
        val internetStatus = when {
            netSnap.hasValidatedInternet -> "PASS"
            netSnap.isConnected -> "WARN"
            else -> "FAIL"
        }
        details["internet"] = "Transport=${netSnap.transport}, connected=${netSnap.isConnected}, validated=${netSnap.hasValidatedInternet}, metered=${netSnap.isMetered}"

        // 5. Tunnel status
        val tun = YaldaVpnService.serviceState.value
        val tunnelStatus = when {
            tun.isRunning && !tun.killSwitchHoldMode -> "PASS"
            tun.killSwitchHoldMode -> "WARN"
            else -> "WARN"
        }
        details["tunnel"] = when {
            tun.isRunning && !tun.killSwitchHoldMode -> "TUN active (fd=${tun.tunFd}, dns=${tun.dnsServer}, ipv6Routed=${tun.ipv6Routed})"
            tun.killSwitchHoldMode -> "Kill Switch hold mode active"
            else -> "No active Android TUN interface"
        }

        // 6. Core status
        val coreHealth = coreManager.healthCheck()
        val coreStatus = when (coreHealth.state) {
            CoreState.RUNNING, CoreState.READY -> "PASS"
            CoreState.NATIVE_LIBRARY_MISSING -> "WARN"
            else -> "FAIL"
        }
        details["core"] = LogRedactor.redact(coreHealth.details)

        val statuses = listOf(dnsStatus, ipv4Status, internetStatus, coreStatus)
        val overall = when {
            statuses.any { it == "FAIL" } -> "FAIL"
            statuses.any { it == "WARN" } || tunnelStatus == "WARN" -> "WARN"
            else -> "PASS"
        }

        val json = JSONObject()
        details.forEach { (k, v) -> json.put(k, LogRedactor.redact(v)) }

        val report = DiagnosticReportEntity(
            title = "Diagnostic Run (${netSnap.transport})",
            overallStatus = overall,
            dnsStatus = dnsStatus,
            ipv4Status = ipv4Status,
            ipv6Status = ipv6Status,
            internetStatus = internetStatus,
            tunnelStatus = tunnelStatus,
            coreStatus = coreStatus,
            detailsJson = json.toString(2)
        )
        val id = repository.insert(report)
        DiagnosticSnapshot(report.copy(id = id), details)
    }

    private fun probeSocket(host: String, port: Int, timeoutMs: Int): Triple<Boolean, Int, String?> {
        val sock = Socket()
        return try {
            val start = System.nanoTime()
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            val ms = ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
            Triple(true, ms, null)
        } catch (t: Throwable) {
            Triple(false, -1, t.javaClass.simpleName)
        } finally {
            runCatching { sock.close() }
        }
    }
}
