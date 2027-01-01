package com.example.core

import android.os.Build
import android.os.ParcelFileDescriptor
import com.example.security.LogRedactor
import com.yalda.vpn.Mobile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Production adapter for the upstream Concord Android C ABI and matching JNI layer.
 * The tunnel is only reported as RUNNING after config.apply, engine.start and tun.start succeed.
 */
class ConcordAdapter(private val workDir: File) : CoreInterface {
    override val coreId = "concord"
    override val displayName = "Concord (Rust Core)"
    override val capabilities = CoreCapabilities(true, true, true, true, true, false)

    private val logs = ArrayDeque<String>(200)
    private val lifecycleLock = Any()

    @Volatile private var currentState = CoreState.UNINITIALIZED
    @Volatile private var activeNodeName: String? = null
    @Volatile private var lastError: String? = null
    @Volatile private var coreVersion = "Concord"
    @Volatile private var startedAtMs = 0L
    @Volatile private var session: ConcordSession? = null
    @Volatile private var engineStarted = false
    @Volatile private var tunStarted = false
    @Volatile private var trafficSubscription = -1L
    @Volatile private var trafficJson = "{}"
    @Volatile private var hasTrafficSnapshot = false

    private fun log(level: String, message: String) {
        val safe = LogRedactor.redact(message)
        synchronized(logs) {
            if (logs.size >= 200) logs.removeFirst()
            logs.addLast("[$level] $safe")
        }
    }

    override suspend fun initialize(): CoreStatus = withContext(Dispatchers.IO) {
        val alreadyUsable = synchronized(lifecycleLock) {
            if (currentState in setOf(CoreState.READY, CoreState.RUNNING) && session?.isActive == true) true
            else { currentState = CoreState.INITIALIZING; false }
        }
        if (alreadyUsable) return@withContext getStatus()

        val previousSession = synchronized(lifecycleLock) {
            val previous = session
            session = null
            previous
        }
        runCatching { previousSession?.close() }
        engineStarted = false
        tunStarted = false
        if (!workDir.exists() && !workDir.mkdirs()) {
            currentState = CoreState.ERROR
            lastError = "Cannot create Concord work directory"
            log("ERROR", lastError.orEmpty())
            return@withContext getStatus()
        }
        if (!ConcordNativeBridge.ensureLoaded()) {
            currentState = CoreState.NATIVE_LIBRARY_MISSING
            lastError = ConcordNativeBridge.getLoadError() ?: "Matching Concord Android JNI libraries are missing"
            log("ERROR", lastError.orEmpty())
            return@withContext getStatus()
        }

        var candidateSession: ConcordSession? = null
        try {
            val newSession = ConcordSession()
            candidateSession = newSession
            val hello = newSession.start(workDir.canonicalPath, Build.VERSION.SDK_INT)
            val server = hello.optJSONObject("server")
            val implementation = server?.optString("implementation").orEmpty()
            val version = server?.optString("version").orEmpty()
            coreVersion = listOf(implementation, version).filter { it.isNotBlank() }.joinToString(" ")
                .ifBlank { "Concord Android runtime" }
            synchronized(lifecycleLock) {
                session = newSession
                currentState = CoreState.READY
                lastError = null
            }
            log("INFO", "Concord core initialized: $coreVersion")
        } catch (t: Throwable) {
            runCatching { candidateSession?.close() }
            currentState = CoreState.ERROR
            lastError = LogRedactor.redact(t.message ?: t.javaClass.simpleName)
            log("ERROR", "Concord initialization failed: $lastError")
        }
        getStatus()
    }

    override suspend fun start(request: CoreStartRequest): CoreStatus = withContext(Dispatchers.IO) {
        if (!ConcordNativeBridge.ensureLoaded()) {
            currentState = CoreState.NATIVE_LIBRARY_MISSING
            lastError = ConcordNativeBridge.getLoadError() ?: "Concord JNI libraries are unavailable"
            return@withContext getStatus()
        }
        val core = session?.takeIf { it.isActive }
        if (core == null) {
            currentState = CoreState.ERROR
            lastError = "Concord session is not initialized; initialize the core before connecting"
            return@withContext getStatus()
        }

        currentState = CoreState.STARTING
        activeNodeName = request.nodeName
        var detachedFd = -1
        var adoptedByCore = false
        var appliedEngine = false
        var appliedTun = false
        try {
            if (!workDir.exists() && !workDir.mkdirs()) throw IOException("Cannot create Concord home directory")
            val profileExtension = if (request.nodeConfigRaw.trimStart().startsWith("{")) "json" else "yaml"
            val profile = File(workDir, "netra-runtime.$profileExtension").canonicalFile
            profile.writeText(request.nodeConfigRaw, Charsets.UTF_8)

            // Concord must protect its outbound sockets so they do not re-enter this VPN.
            Mobile.setPlatformHost(YaldaVpnService.platformHostOrThrow())
            val applyParams = JSONObject().put(
                "source", JSONObject().put("whole", JSONObject().put("path", profile.absolutePath))
            )
            val applied = core.call("config.apply", applyParams, 120_000L)
            val warnings = applied.optJSONArray("warnings")
            if (warnings != null && warnings.length() > 0) {
                log("WARN", "Concord accepted the profile with ${warnings.length()} warning(s)")
            }

            core.call("config.patch", JSONObject().put("allowLan", false).put("logLevel", "warning"), 15_000L)
            core.call("network.update", JSONObject().put("interfaceChanged", true), 15_000L)
            core.call("engine.start", JSONObject(), 45_000L)
            appliedEngine = true
            engineStarted = true

            // Never report a live tunnel for a node that Concord quarantined or refused.
            val selectedGroup = if (request.routingMode.equals("GLOBAL", ignoreCase = true)) "GLOBAL" else "NETRA-PRIMARY"
            val groupsResult = core.call("proxy.groups", JSONObject(), 15_000L)
            val groups = groupsResult.optJSONArray("groups") ?: JSONArray()
            val hasSelectedGroup = (0 until groups.length()).any { index ->
                groups.optJSONObject(index)?.optString("name") == selectedGroup
            }
            if (!hasSelectedGroup) {
                throw IOException("Concord did not accept the selected node into $selectedGroup")
            }
            val nodes = groupsResult.optJSONArray("nodes") ?: JSONArray()
            val nodeAvailable = (0 until nodes.length()).any { index ->
                nodes.optJSONObject(index)?.optString("name") == request.nodeName
            }
            if (!nodeAvailable) {
                throw IOException("Concord quarantined or does not support node '${request.nodeName}'")
            }
            core.call(
                "proxy.select",
                JSONObject().put("group", selectedGroup).put("proxy", request.nodeName),
                15_000L
            )

            // A preflight URL is only a diagnostic, never a hard gate for VPN startup.
            // Some networks block Google/Cloudflare probe hosts even when the selected node
            // can carry the user's actual traffic. Refusing to install TUN here made the app
            // report "not connected" before Android routing was ever activated.
            val reachability = testSelectedProxy(core, request.nodeName)
            if (reachability.first) {
                log("INFO", "Selected proxy preflight passed via ${reachability.second}")
            } else {
                log("WARN", "Selected proxy preflight was inconclusive; continuing with TUN startup: ${reachability.second}")
            }

            // The VPN service created a detached duplicate; transfer its ownership to Concord once.
            detachedFd = YaldaVpnService.consumePendingNativeTunFd(request.tunFd)
            if (detachedFd < 0) throw IOException("Android TUN descriptor was already consumed or service ended")
            val tunHandle = try {
                Mobile.adoptFd(detachedFd)
            } catch (t: Throwable) {
                closeDetachedFd(detachedFd)
                detachedFd = -1
                throw t
            }
            if (tunHandle == 0L) {
                closeDetachedFd(detachedFd)
                detachedFd = -1
                throw IOException("Concord could not adopt the Android TUN descriptor")
            }
            adoptedByCore = true
            detachedFd = -1 // Native Concord now owns the duplicate descriptor.

            val tunDns = YaldaVpnService.serviceState.value.dnsServer
                ?: throw IOException("Android VPN DNS endpoint is missing")
            val addresses = JSONArray().put("10.88.0.2/30")
            if (request.ipv6Policy.uppercase() in setOf("BLOCK", "TUNNEL")) {
                addresses.put("fd00:88::2/126")
            }
            val tunParams = JSONObject()
                .put("source", JSONObject().put("kind", "inherited").put("handle", tunHandle))
                .put("mtu", 1400)
                .put("address", addresses)
                .put("dns", JSONArray().put(tunDns))
            core.call("tun.start", tunParams, 60_000L)
            appliedTun = true
            tunStarted = true

            startTrafficWatch(core)
            startedAtMs = System.currentTimeMillis()
            currentState = CoreState.RUNNING
            lastError = null
            log("INFO", "Concord engine and Android TUN started for '${request.nodeName}' (${request.protocol})")
        } catch (t: Throwable) {
            val detail = LogRedactor.redact(t.message ?: t.javaClass.simpleName)
            lastError = detail
            currentState = CoreState.ERROR
            log("ERROR", "Concord start failed: $detail")
            if (detachedFd >= 0) closeDetachedFd(detachedFd)
            if (appliedTun || adoptedByCore) runCatching { core.call("tun.stop", JSONObject(), 10_000L) }
            if (appliedEngine || engineStarted) runCatching { core.call("engine.stop", JSONObject(), 15_000L) }
            runCatching { Mobile.setPlatformHost(null) }
            runCatching { core.close() }
            synchronized(lifecycleLock) { if (session === core) session = null }
            engineStarted = false
            tunStarted = false
            trafficSubscription = -1L
            hasTrafficSnapshot = false
            trafficJson = "{}"
        }
        getStatus()
    }

    private suspend fun testSelectedProxy(core: ConcordSession, nodeName: String): Pair<Boolean, String> {
        val targets = listOf(
            "https://www.gstatic.com/generate_204",
            "https://cp.cloudflare.com/generate_204",
            "https://www.google.com/generate_204"
        )
        val failures = mutableListOf<String>()
        for (url in targets) {
            try {
                val result = core.call(
                    "delay.test",
                    JSONObject()
                        .put("proxy", nodeName)
                        .put("url", url)
                        .put("expected", "204")
                        .put("timeout", 8_000),
                    12_000L
                )
                val delayMs = result.optInt("value", -2)
                if (delayMs > 0) return true to url
                failures += "${url.substringAfter("://").substringBefore('/')} (${delayMs})"
            } catch (t: Throwable) {
                failures += "${url.substringAfter("://").substringBefore('/')} (${t.javaClass.simpleName})"
            }
        }
        return false to failures.joinToString(", ").ifBlank { "no HTTPS probe completed" }
    }

    private fun startTrafficWatch(core: ConcordSession) {
        trafficSubscription = -1L
        hasTrafficSnapshot = false
        trafficJson = "{}"
        core.onEvent = { subscriptionId, event ->
            if (subscriptionId == trafficSubscription) {
                trafficJson = event.toString()
                hasTrafficSnapshot = event.has("up") && event.has("down")
            }
        }
        try {
            val result = core.call("traffic.watch", JSONObject().put("intervalMs", 1_000).put("credit", 1), 15_000L)
            trafficSubscription = result.optLong("sub", -1L)
            val snapshot = result.optJSONObject("snapshot")
            if (snapshot != null) {
                trafficJson = snapshot.toString()
                hasTrafficSnapshot = snapshot.has("up") && snapshot.has("down")
            }
            if (trafficSubscription <= 0L) log("WARN", "Concord traffic stream returned no subscription id")
        } catch (t: Throwable) {
            log("WARN", "Live traffic stream could not start: ${t.message}")
        }
    }

    override suspend fun stop(): CoreStatus = withContext(Dispatchers.IO) {
        val core = session
        if (core == null) {
            activeNodeName = null
            startedAtMs = 0L
            engineStarted = false
            tunStarted = false
            trafficSubscription = -1L
            hasTrafficSnapshot = false
            trafficJson = "{}"
            currentState = if (ConcordNativeBridge.ensureLoaded()) CoreState.STOPPED else CoreState.NATIVE_LIBRARY_MISSING
            return@withContext getStatus()
        }
        currentState = CoreState.STOPPING
        try {
            if (core.isActive && tunStarted) runCatching { core.call("tun.stop", JSONObject(), 15_000L) }
            if (core.isActive && engineStarted) runCatching { core.call("engine.stop", JSONObject(), 20_000L) }
            runCatching { Mobile.setPlatformHost(null) }
            core.close()
            synchronized(lifecycleLock) { if (session === core) session = null }
            activeNodeName = null
            startedAtMs = 0L
            engineStarted = false
            tunStarted = false
            trafficSubscription = -1L
            hasTrafficSnapshot = false
            trafficJson = "{}"
            currentState = CoreState.STOPPED
            lastError = null
            log("INFO", "Concord core stopped")
        } catch (t: Throwable) {
            currentState = CoreState.ERROR
            lastError = LogRedactor.redact(t.message ?: t.javaClass.simpleName)
            log("ERROR", "Concord stop failed: $lastError")
        }
        getStatus()
    }

    override suspend fun restart(request: CoreStartRequest): CoreStatus {
        stop()
        val ready = initialize()
        if (ready.state != CoreState.READY) return ready
        return start(request)
    }

    override fun getStatus(): CoreStatus {
        val message = when (currentState) {
            CoreState.RUNNING -> "Active native tunnel via ${activeNodeName ?: "selected node"}"
            CoreState.READY -> "Concord Android core ready"
            CoreState.NATIVE_LIBRARY_MISSING -> "Concord Android native core/JNI libraries are missing or incompatible"
            CoreState.STOPPED -> "Tunnel stopped"
            CoreState.ERROR -> lastError ?: "Concord runtime error"
            else -> currentState.name
        }
        return CoreStatus(coreId, displayName, coreVersion, currentState,
            ConcordNativeBridge.isNativeAvailable(), activeNodeName, message, lastError)
    }

    override fun getStatistics(): CoreStatistics {
        if (currentState != CoreState.RUNNING || !hasTrafficSnapshot) return CoreStatistics(isRealTelemetry = false)
        return runCatching {
            val data = JSONObject(trafficJson)
            CoreStatistics(
                downloadBytesPerSec = data.optLong("down", 0L).coerceAtLeast(0L),
                uploadBytesPerSec = data.optLong("up", 0L).coerceAtLeast(0L),
                totalDownloadedBytes = data.optLong("totalDown", 0L).coerceAtLeast(0L),
                totalUploadedBytes = data.optLong("totalUp", 0L).coerceAtLeast(0L),
                uptimeSec = if (startedAtMs > 0L) (System.currentTimeMillis() - startedAtMs) / 1000L else 0L,
                isRealTelemetry = true
            )
        }.getOrDefault(CoreStatistics(isRealTelemetry = false))
    }

    override suspend fun validateConfig(rawConfig: String, protocol: String): CoreConfigValidation = withContext(Dispatchers.IO) {
        if (rawConfig.isBlank()) return@withContext CoreConfigValidation(true, false, "Configuration is empty")
        if (!ConcordNativeBridge.ensureLoaded()) {
            return@withContext CoreConfigValidation(false, false,
                ConcordNativeBridge.getLoadError() ?: "Concord native validator is unavailable")
        }
        val core = session?.takeIf { it.isActive }
            ?: return@withContext CoreConfigValidation(false, false, "Concord session is not initialized")
        try {
            if (!workDir.exists() && !workDir.mkdirs()) throw IOException("Cannot create Concord home directory")
            val extension = if (rawConfig.trimStart().startsWith("{")) "json" else "yaml"
            val file = File(workDir, "netra-validate-${System.currentTimeMillis()}.$extension")
            file.writeText(rawConfig, Charsets.UTF_8)
            try {
                val result = core.call("config.validate",
                    JSONObject().put("profile", JSONObject().put("path", file.canonicalPath)), 45_000L)
                val issues = result.optJSONArray("issues") ?: JSONArray()
                if (issues.length() == 0) CoreConfigValidation(true, true, "Validated by the running Concord core")
                else {
                    val messages = (0 until issues.length()).mapNotNull { index ->
                        issues.optJSONObject(index)?.optString("message")?.takeIf { it.isNotBlank() }
                    }
                    CoreConfigValidation(true, false, messages.joinToString("; ").ifBlank { "Concord rejected the profile" })
                }
            } finally { runCatching { file.delete() } }
        } catch (t: Throwable) {
            CoreConfigValidation(true, false, LogRedactor.redact(t.message ?: "Concord validation failed"))
        }
    }

    override fun getLogs(limit: Int): List<String> =
        synchronized(logs) { logs.toList().takeLast(limit.coerceIn(1, 200)) }

    override fun clearLogs() { synchronized(logs) { logs.clear() } }

    override suspend fun healthCheck(): CoreHealthResult {
        val available = ConcordNativeBridge.ensureLoaded()
        return if (!available) CoreHealthResult(false, CoreState.NATIVE_LIBRARY_MISSING,
            ConcordNativeBridge.getLoadError() ?: "Native libraries unavailable")
        else if (currentState in setOf(CoreState.READY, CoreState.RUNNING, CoreState.STOPPED))
            CoreHealthResult(true, currentState, "Concord JNI session is operational")
        else CoreHealthResult(false, currentState, lastError ?: "Concord runtime is not ready")
    }

    private fun closeDetachedFd(fd: Int) {
        runCatching { ParcelFileDescriptor.adoptFd(fd).close() }
    }
}
