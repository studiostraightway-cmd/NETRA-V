package com.example.configuration

import org.json.JSONArray
import org.json.JSONObject

/**
 * Wraps one retained Clash proxy record in a complete one-node profile for Concord.
 * It deliberately rejects URI/Sing-box records when lossless conversion is not possible.
 */
object ClashRuntimeConfigBuilder {
    sealed class Result {
        data class Success(val profileYaml: String) : Result()
        data class Failure(val reason: String) : Result()
    }

    private const val GROUP = "NETRA-PRIMARY"
    private const val MAX_RECORD = 64 * 1024

    fun build(
        rawProxyBlock: String,
        nodeName: String,
        dnsPrimary: String,
        dnsSecondary: String,
        ipv6Enabled: Boolean,
        socksPort: Int = 1080,
        httpPort: Int = 8080,
        routingMode: String = "RULE_BASED",
        tlsClientFingerprint: String = "AUTO"
    ): Result {
        val raw = rawProxyBlock.replace("\r\n", "\n").trim()
        if (raw.isEmpty() || raw.length > MAX_RECORD || '\u0000' in raw) {
            return Result.Failure("Node configuration is empty or exceeds the safe size limit.")
        }
        if (socksPort !in 1024..65535 || httpPort !in 1024..65535 || socksPort == httpPort) {
            return Result.Failure("SOCKS5 and HTTP ports must be valid and different.")
        }
        val dns1 = normalizeDns(dnsPrimary) ?: return Result.Failure("Primary DNS must be a valid IP or HTTPS DoH URL.")
        val dns2 = normalizeDns(dnsSecondary) ?: return Result.Failure("Secondary DNS must be a valid IP or HTTPS DoH URL.")
        val name = nodeName.trim().ifEmpty { "NETRA-Node" }
        val fingerprintChoice = tlsClientFingerprint.trim().uppercase()
        if (fingerprintChoice !in setOf("", "AUTO", "CHROME", "CHROME120", "RANDOM")) {
            return Result.Failure("Unsupported TLS ClientHello fingerprint choice.")
        }
        val fingerprint = normalizeClientFingerprint(fingerprintChoice)
        return when {
            raw.startsWith("{") -> buildJson(raw, name, dns1, dns2, ipv6Enabled, socksPort, httpPort, routingMode, fingerprint)
            raw.startsWith("vless://", true) ||
                raw.startsWith("vmess://", true) ||
                raw.startsWith("trojan://", true) ||
                raw.startsWith("ss://", true) ||
                raw.startsWith("hy2://", true) ||
                raw.startsWith("hysteria2://", true) ||
                raw.startsWith("tuic://", true) -> {
                val proxy = parseProxyUri(raw)
                    ?: return Result.Failure("This proxy URI is incomplete or uses an unsupported transport/security option.")
                buildJson(proxy.toString(), name, dns1, dns2, ipv6Enabled, socksPort, httpPort, routingMode, fingerprint)
            }
            else -> buildYaml(raw, name, dns1, dns2, ipv6Enabled, socksPort, httpPort, routingMode, fingerprint)
        }
    }

    private fun parseProxyUri(raw: String): JSONObject? {
        if (raw.startsWith("vmess://", true)) {
            val decoded = decodeBase64(raw.substringAfter("://").substringBefore("#")) ?: return null
            val source = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
            val host = source.optString("add", source.optString("address", "")).trim()
            val port = source.optString("port").toIntOrNull() ?: source.optInt("port", 0)
            val uuid = source.optString("id")
            if (host.isBlank() || port !in 1..65535 || uuid.isBlank()) return null
            val proxy = JSONObject()
                .put("type", "vmess")
                .put("server", host)
                .put("port", port)
                .put("uuid", uuid)
                .put("alterId", source.optInt("aid", 0))
                .put("cipher", source.optString("scy").ifBlank { "auto" })
            val network = source.optString("net").ifBlank { "tcp" }
            if (applyTransport(proxy, network, source.optString("path"), source.optString("host"), source.optString("mode")) != null) return null
            val tls = source.optString("tls").equals("tls", true)
            proxy.put("tls", tls)
            val sni = source.optString("sni").ifBlank { source.optString("host") }
            if (tls && sni.isNotBlank()) proxy.put("servername", sni)
            if (source.optString("fp").isNotBlank()) proxy.put("client-fingerprint", source.optString("fp"))
            return proxy
        }

        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return null
        val host = uri.host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val port = uri.port.takeIf { it in 1..65535 } ?: return null
        val query = parseUriQuery(uri.rawQuery)
        val userInfo = uri.userInfo.orEmpty()
        val proxy = when (uri.scheme.lowercase()) {
            "vless" -> {
                val uuid = userInfo.substringBefore(':').takeIf { it.isNotBlank() } ?: return null
                val result = JSONObject().put("type", "vless").put("server", host).put("port", port)
                    .put("uuid", uuid).put("encryption", query["encryption"] ?: "none")
                query["flow"]?.takeIf { it.isNotBlank() }?.let { result.put("flow", it) }
                val security = query["security"].orEmpty().lowercase()
                val tls = security == "tls" || security == "reality"
                result.put("tls", tls)
                query["sni"]?.takeIf { tls && it.isNotBlank() }?.let { result.put("servername", it) }
                query["fp"]?.takeIf { it.isNotBlank() }?.let { result.put("client-fingerprint", it) }
                if (security == "reality") {
                    val key = query["pbk"]?.takeIf { it.isNotBlank() } ?: return null
                    val reality = JSONObject().put("public-key", key)
                    query["sid"]?.takeIf { it.isNotBlank() }?.let { reality.put("short-id", it) }
                    result.put("reality-opts", reality)
                }
                val network = (query["type"] ?: query["net"] ?: "tcp").lowercase()
                if (security == "reality" && network !in setOf("tcp", "raw", "grpc", "xhttp")) return null
                if (applyTransport(result, network,
                        (query["servicename"] ?: query["path"]).orEmpty(), query["host"].orEmpty(), query["mode"]) != null) return null
                result
            }
            "trojan" -> {
                if (userInfo.isBlank()) return null
                val result = JSONObject().put("type", "trojan").put("server", host).put("port", port)
                    .put("password", userInfo).put("tls", true)
                query["sni"]?.takeIf { it.isNotBlank() }?.let { result.put("sni", it).put("servername", it) }
                query["fp"]?.takeIf { it.isNotBlank() }?.let { result.put("client-fingerprint", it) }
                if (query["allowinsecure"] == "1" || query["allowinsecure"] == "true") {
                    result.put("skip-cert-verify", true)
                }
                if (applyTransport(result, query["type"] ?: query["net"] ?: "tcp",
                        query["path"].orEmpty(), query["host"].orEmpty(), query["mode"]) != null) return null
                result
            }
            "ss" -> {
                val decoded = if (userInfo.contains(":")) userInfo else decodeBase64(userInfo) ?: return null
                val cipher = decoded.substringBefore(':').takeIf { it.isNotBlank() } ?: return null
                val password = decoded.substringAfter(':', "").takeIf { it.isNotBlank() } ?: return null
                if (query["plugin"].isNullOrBlank().not()) return null
                JSONObject().put("type", "ss").put("server", host).put("port", port)
                    .put("cipher", cipher).put("password", password).put("udp", true)
            }
            "hy2", "hysteria2" -> {
                val password = userInfo.takeIf { it.isNotBlank() } ?: query["password"] ?: return null
                val result = JSONObject().put("type", "hysteria2").put("server", host)
                    .put("port", port).put("password", password)
                query["sni"]?.takeIf { it.isNotBlank() }?.let { result.put("sni", it) }
                query["obfs"]?.takeIf { it.isNotBlank() }?.let { result.put("obfs", it) }
                query["obfs-password"]?.takeIf { it.isNotBlank() }?.let { result.put("obfs-password", it) }
                if (query["insecure"] == "1" || query["insecure"] == "true") {
                    result.put("skip-cert-verify", true)
                }
                query["upmbps"]?.toIntOrNull()?.let { result.put("up", "$it Mbps") }
                query["downmbps"]?.toIntOrNull()?.let { result.put("down", "$it Mbps") }
                result
            }
            "tuic" -> {
                val uuid = userInfo.substringBefore(':').takeIf { it.isNotBlank() } ?: return null
                val password = userInfo.substringAfter(':', "").takeIf { it.isNotBlank() }
                    ?: query["password"]?.takeIf { it.isNotBlank() } ?: return null
                val result = JSONObject()
                    .put("type", "tuic")
                    .put("server", host)
                    .put("port", port)
                    .put("uuid", uuid)
                    .put("password", password)
                    .put("congestion-control", query["congestion_control"] ?: query["congestion-control"] ?: "bbr")
                    .put("udp-relay-mode", query["udp_relay_mode"] ?: query["udp-relay-mode"] ?: "native")
                    .put("tls", true)
                query["sni"]?.takeIf { it.isNotBlank() }?.let { result.put("servername", it) }
                query["alpn"]?.takeIf { it.isNotBlank() }?.let {
                    result.put("alpn", org.json.JSONArray(it.split(",").map { value -> value.trim() }.filter { value -> value.isNotBlank() }))
                }
                if (query["allowinsecure"] == "1" || query["allowinsecure"] == "true") {
                    result.put("skip-cert-verify", true)
                }
                result
            }
            else -> return null
        }
        return proxy
    }

    private fun applyTransport(
        proxy: JSONObject,
        rawNetwork: String,
        path: String,
        hostHeader: String,
        xhttpMode: String? = null
    ): String? {
        val network = rawNetwork.trim().lowercase().ifBlank { "tcp" }
        return when (network) {
            "tcp", "raw" -> null
            "ws" -> {
                val options = JSONObject().put("path", path.ifBlank { "/" })
                if (hostHeader.isNotBlank()) options.put("headers", JSONObject().put("Host", hostHeader))
                proxy.put("network", "ws").put("ws-opts", options)
                null
            }
            "grpc" -> {
                val options = JSONObject().put("grpc-service-name", path.trimStart('/'))
                proxy.put("network", "grpc").put("grpc-opts", options)
                null
            }
            "httpupgrade" -> {
                val options = JSONObject().put("path", path.ifBlank { "/" }).put("v2ray-http-upgrade", true)
                if (hostHeader.isNotBlank()) options.put("headers", JSONObject().put("Host", hostHeader))
                proxy.put("network", "ws").put("ws-opts", options)
                null
            }
            "xhttp" -> {
                val options = JSONObject()
                    .put("path", path.ifBlank { "/" })
                    .put("host", hostHeader)
                xhttpMode?.takeIf { it.isNotBlank() }?.let { options.put("mode", it) }
                proxy.put("network", "xhttp").put("xhttp-opts", options)
                null
            }
            else -> "unsupported transport: $network"
        }
    }

    private fun parseUriQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split("&").mapNotNull { item ->
            val key = decodeUriPart(item.substringBefore("=")).lowercase()
            val value = decodeUriPart(item.substringAfter("=", ""))
            key.takeIf { it.isNotBlank() }?.let { it to value }
        }.toMap()
    }

    private fun decodeUriPart(value: String): String =
        runCatching { java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)

    private fun decodeBase64(raw: String): String? {
        val compact = raw.replace("\n", "").replace("\r", "").replace(" ", "")
        if (compact.isBlank()) return null
        val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
        val decoded = runCatching { android.util.Base64.decode(padded, android.util.Base64.DEFAULT) }.getOrNull()
            ?: runCatching { android.util.Base64.decode(padded, android.util.Base64.URL_SAFE) }.getOrNull()
            ?: return null
        return runCatching { String(decoded, Charsets.UTF_8) }.getOrNull()
    }

    private fun singBoxOutboundToClash(source: JSONObject): JSONObject? {
        val rawType = source.optString("type", source.optString("protocol")).lowercase()
        val type = when (rawType) {
            "shadowsocks" -> "ss"
            "socks" -> "socks5"
            else -> rawType
        }
        val host = source.optString("server", source.optString("address")).trim()
        val port = source.optInt("server_port", source.optInt("port", 0))
        if (host.isBlank() || port !in 1..65535) return null
        val result = JSONObject().put("type", type).put("server", host).put("port", port)
        for (key in listOf("uuid", "password", "flow", "method", "alter_id", "congestion_control",
                "udp_relay_mode", "up_mbps", "down_mbps", "private_key", "peer_public_key",
                "pre_shared_key", "mtu", "packet_encoding")) {
            if (source.has(key) && !source.isNull(key)) {
                val target = when (key) {
                    "method" -> "cipher"
                    "alter_id" -> "alterId"
                    "up_mbps" -> "up"
                    "down_mbps" -> "down"
                    "peer_public_key" -> "public-key"
                    "pre_shared_key" -> "preshared-key"
                    "private_key" -> "private-key"
                    "packet_encoding" -> "packet-encoding"
                    else -> key
                }
                val value = source.opt(key)
                result.put(target, if (key == "up_mbps" || key == "down_mbps") "$value Mbps" else value)
            }
        }
        if (type == "vmess" && !result.has("cipher")) result.put("cipher", "auto")
        if (type == "ss") result.put("udp", source.optBoolean("udp", true))

        val tls = source.optJSONObject("tls")
        if (tls != null) {
            val enabled = tls.optBoolean("enabled", false)
            result.put("tls", enabled)
            tls.optString("server_name").takeIf { enabled && it.isNotBlank() }?.let { result.put("servername", it) }
            if (tls.optBoolean("insecure", false)) result.put("skip-cert-verify", true)
            val utls = tls.optJSONObject("utls")
            utls?.optString("fingerprint")?.takeIf { it.isNotBlank() }?.let { result.put("client-fingerprint", it) }
            val reality = tls.optJSONObject("reality")
            if (enabled && reality?.optBoolean("enabled", false) == true) {
                val publicKey = reality.optString("public_key").takeIf { it.isNotBlank() } ?: return null
                val options = JSONObject().put("public-key", publicKey)
                reality.optString("short_id").takeIf { it.isNotBlank() }?.let { options.put("short-id", it) }
                result.put("reality-opts", options)
            }
        } else if (type == "trojan" || type == "hysteria2" || type == "tuic") {
            result.put("tls", true)
        }

        val realityEnabled = tls?.optJSONObject("reality")?.optBoolean("enabled", false) == true
        val transport = source.optJSONObject("transport")
        if (transport != null) {
            val network = transport.optString("type").ifBlank { "tcp" }.lowercase()
            if (type == "vless" && realityEnabled && network !in setOf("tcp", "raw", "grpc", "xhttp")) return null
            when (network) {
                "tcp", "raw" -> Unit
                "ws" -> {
                    val options = JSONObject().put("path", transport.optString("path", "/"))
                    val headers = transport.optJSONObject("headers")
                    headers?.optString("Host")?.takeIf { it.isNotBlank() }?.let {
                        options.put("headers", JSONObject().put("Host", it))
                    }
                    result.put("network", "ws").put("ws-opts", options)
                }
                "httpupgrade" -> {
                    val options = JSONObject().put("path", transport.optString("path", "/"))
                        .put("v2ray-http-upgrade", true)
                    val headers = transport.optJSONObject("headers")
                    headers?.optString("Host")?.takeIf { it.isNotBlank() }?.let {
                        options.put("headers", JSONObject().put("Host", it))
                    }
                    result.put("network", "ws").put("ws-opts", options)
                }
                "xhttp" -> {
                    val options = JSONObject()
                        .put("path", transport.optString("path", "/"))
                        .put("host", transport.optString("host"))
                        .put("mode", transport.optString("mode", "auto"))
                    val headers = transport.optJSONObject("headers")
                    if (headers != null) options.put("headers", headers)
                    result.put("network", "xhttp").put("xhttp-opts", options)
                }
                "grpc" -> result.put("network", "grpc")
                    .put("grpc-opts", JSONObject().put("grpc-service-name", transport.optString("service_name")))
                else -> return null
            }
        }
        return result
    }

    private fun buildJson(
        raw: String, name: String, dns1: String, dns2: String, ipv6: Boolean,
        socks: Int, http: Int, routingMode: String, fingerprint: String?
    ): Result {
        val plan = routingPlan(routingMode, ipv6)
        val source = try { JSONObject(raw) } catch (_: Throwable) {
            return Result.Failure("JSON node record is malformed.")
        }
        val proxy = if (source.has("server_port") || source.has("address")) {
            singBoxOutboundToClash(source)
                ?: return Result.Failure("Sing-box outbound is missing required fields or uses an unsupported transport.")
        } else source
        val type = proxy.optString("type").lowercase()
        val allowed = setOf("ss", "vmess", "vless", "trojan", "hysteria", "hysteria2", "tuic",
            "anytls", "socks5", "http", "wireguard", "snell", "ssr", "ssh", "mieru", "naive")
        if (type !in allowed || proxy.optString("server").isBlank() || proxy.optInt("port", -1) !in 1..65535) {
            return Result.Failure("Proxy record is incomplete or uses a protocol not supported by this runtime profile.")
        }
        val hasReality = proxy.has("reality-opts")
        val tlsEnabled = !hasReality && (
            proxy.optBoolean("tls", false) ||
                type in setOf("trojan", "hysteria", "hysteria2", "tuic", "anytls")
            )
        if (tlsEnabled && fingerprint != null) proxy.put("client-fingerprint", fingerprint)
        proxy.put("name", name)
        val profile = JSONObject()
            .put("mixed-port", 0)
            .put("socks-port", socks)
            .put("port", http)
            .put("allow-lan", false)
            .put("mode", plan.mode)
            .put("log-level", "warning")
            .put("ipv6", ipv6)
            .put("dns", JSONObject().put("enable", true).put("ipv6", ipv6)
                .put("enhanced-mode", "fake-ip").put("nameserver", JSONArray().put(dns1).put(dns2)))
            .put("proxies", JSONArray().put(proxy))
            .put("proxy-groups", JSONArray().put(JSONObject().put("name", plan.groupName).put("type", "select").put("proxies", JSONArray().put(name))))
            .apply {
                if (plan.rules.isNotEmpty()) {
                    put("rules", JSONArray().apply { plan.rules.forEach { put(it) } })
                }
            }
        return Result.Success(profile.toString())
    }

    private fun buildYaml(
        raw: String, name: String, dns1: String, dns2: String, ipv6: Boolean,
        socks: Int, http: Int, routingMode: String, fingerprint: String?
    ): Result {
        val plan = routingPlan(routingMode, ipv6)
        var lines = raw.lines().toMutableList()
        var first = lines.indexOfFirst { it.isNotBlank() }
        if (first < 0 || !lines[first].trimStart().startsWith("-")) {
            return Result.Failure("A complete single Clash YAML proxy record is required.")
        }

        // Clash feeds commonly contain inline proxy maps. Expand their top-level fields first.
        val firstText = lines[first].trim()
        if (firstText.startsWith("- {") && firstText.endsWith("}")) {
            val body = firstText.substringAfter("-").trim().removeSurrounding("{", "}")
            val fields = splitInlineFields(body)
            if (fields.isEmpty()) return Result.Failure("Inline Clash proxy record is malformed.")
            lines = (lines.take(first) + listOf("- ${fields.first()}") +
                fields.drop(1).map { "  $it" } + lines.drop(first + 1)).toMutableList()
            first = lines.indexOfFirst { it.isNotBlank() }
        }

        val entryIndent = lines[first].indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        // The parser preserves source indentation after trimming the first line. Derive the
        // actual root-field indentation rather than assuming it is always two spaces.
        val rootFieldIndent = lines.drop(first + 1)
            .filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
            .map { it.indexOfFirst { ch -> !ch.isWhitespace() }.coerceAtLeast(0) }
            .filter { it > entryIndent }
            .minOrNull() ?: (entryIndent + 2)

        fun rootKey(line: String): String? {
            val trimmed = line.trim()
            val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val value = when {
                indent == entryIndent && trimmed.startsWith("-") -> trimmed.removePrefix("-").trim()
                indent == rootFieldIndent -> trimmed
                else -> return null
            }
            return value.substringBefore(':').trim().lowercase()
        }
        val keys = lines.mapNotNull(::rootKey).toSet()
        if (!keys.containsAll(setOf("name", "type", "server", "port"))) {
            return Result.Failure("Clash YAML proxy record must contain name, type, server and port at its root.")
        }
        val proxyType = lines.firstOrNull { rootKey(it) == "type" }
            ?.substringAfter(':')?.trim()?.trim('"', '\'')?.lowercase().orEmpty()
        val proxyNetwork = lines.firstOrNull { rootKey(it) == "network" }
            ?.substringAfter(':')?.trim()?.trim('"', '\'')?.lowercase().orEmpty().ifBlank { "tcp" }
        val yamlReality = lines.any {
            val normalized = it.trim().lowercase()
            normalized.startsWith("reality-opts:") || normalized == "reality:"
        }
        if (proxyType in setOf("vless", "vmess", "trojan") &&
            proxyNetwork !in setOf("tcp", "raw", "ws", "grpc", "httpupgrade", "xhttp")) {
            return Result.Failure("Unsupported stream transport '$proxyNetwork' for $proxyType in the current Concord profile builder.")
        }
        if (proxyType == "vless" && yamlReality && proxyNetwork !in setOf("tcp", "raw", "grpc", "xhttp")) {
            return Result.Failure("VLESS REALITY supports RAW/TCP, gRPC or XHTTP in this runtime; WebSocket and other transports are rejected.")
        }
        val secondEntry = lines.drop(first + 1).any { line ->
            line.trimStart().startsWith("-") && line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0) == entryIndent
        }
        if (secondEntry) return Result.Failure("Only one selected proxy record can be connected at a time.")
        val nameIndex = lines.indexOfFirst { rootKey(it) == "name" }
        val prefix = lines[nameIndex].substringBefore("name:") + "name: "
        lines[nameIndex] = prefix + quote(name)

        // Normalize the proxy item and root fields while preserving nested option indentation.
        val indentShift = (rootFieldIndent - entryIndent - 2).coerceAtLeast(0)
        val normalizedLines = lines.map { line ->
            if (line.isBlank()) line
            else {
                val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                line.drop(indentShift.coerceAtMost(indent))
            }
        }
        val finalProxyLines = normalizedLines.toMutableList()
        val tlsEnabled = !yamlReality && (
            proxyType in setOf("trojan", "hysteria", "hysteria2", "tuic", "anytls") ||
                lines.any { line ->
                    val key = rootKey(line)
                    key == "ech-opts" || key == "shadow-tls-opts" ||
                        (key == "tls" && line.substringAfter(':').trim().equals("true", ignoreCase = true))
                }
            )
        if (tlsEnabled && fingerprint != null) {
            val existingFingerprint = lines.indexOfFirst { rootKey(it) == "client-fingerprint" }
            if (existingFingerprint >= 0) {
                finalProxyLines[existingFingerprint] =
                    finalProxyLines[existingFingerprint].substringBefore("client-fingerprint:") +
                        "client-fingerprint: $fingerprint"
            } else {
                finalProxyLines.add("  client-fingerprint: $fingerprint")
            }
        }
        val proxyBlock = finalProxyLines.joinToString("\n") { "  $it" }
        val bool = if (ipv6) "true" else "false"
        val profile = buildString {
            appendLine("mixed-port: 0")
            appendLine("socks-port: $socks")
            appendLine("port: $http")
            appendLine("allow-lan: false")
            appendLine("mode: ${plan.mode}")
            appendLine("log-level: warning")
            appendLine("ipv6: $bool")
            appendLine("unified-delay: true")
            appendLine("tcp-concurrent: true")
            appendLine("dns:")
            appendLine("  enable: true")
            appendLine("  ipv6: $bool")
            appendLine("  enhanced-mode: fake-ip")
            appendLine("  nameserver:")
            appendLine("    - ${quote(dns1)}")
            appendLine("    - ${quote(dns2)}")
            appendLine("proxies:")
            appendLine(proxyBlock)
            appendLine("proxy-groups:")
            appendLine("  - name: ${quote(plan.groupName)}")
            appendLine("    type: select")
            appendLine("    proxies:")
            appendLine("      - ${quote(name)}")
            if (plan.rules.isNotEmpty()) {
                appendLine("rules:")
                plan.rules.forEach { appendLine("  - ${quote(it)}") }
            }
        }
        return Result.Success(profile)
    }

    private data class RoutingPlan(
        val mode: String,
        val groupName: String,
        val rules: List<String>
    )

    /**
     * Applies routing choices to the actual Concord/Clash profile, not just the settings UI.
     * BYPASS_LAN sends private/local destinations directly and keeps other traffic on the chosen node.
     */
    private fun routingPlan(routingMode: String, ipv6Enabled: Boolean): RoutingPlan {
        return when (routingMode.trim().uppercase()) {
            "GLOBAL" -> RoutingPlan(
                mode = "global",
                groupName = "GLOBAL",
                rules = emptyList()
            )
            "BYPASS_LAN" -> {
                val rules = mutableListOf(
                    "IP-CIDR,10.0.0.0/8,DIRECT,no-resolve",
                    "IP-CIDR,172.16.0.0/12,DIRECT,no-resolve",
                    "IP-CIDR,192.168.0.0/16,DIRECT,no-resolve",
                    "IP-CIDR,169.254.0.0/16,DIRECT,no-resolve",
                    "IP-CIDR,127.0.0.0/8,DIRECT,no-resolve",
                    "DOMAIN-SUFFIX,local,DIRECT"
                )
                if (ipv6Enabled) {
                    rules.addAll(
                        listOf(
                            "IP-CIDR6,fc00::/7,DIRECT,no-resolve",
                            "IP-CIDR6,fe80::/10,DIRECT,no-resolve",
                            "IP-CIDR6,::1/128,DIRECT,no-resolve"
                        )
                    )
                }
                rules += "MATCH,$GROUP"
                RoutingPlan(mode = "rule", groupName = GROUP, rules = rules)
            }
            else -> RoutingPlan(
                mode = "rule",
                groupName = GROUP,
                rules = listOf("MATCH,$GROUP")
            )
        }
    }

    private fun splitInlineFields(input: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var singleQuoted = false
        var doubleQuoted = false
        var depth = 0
        var escaped = false
        for (ch in input) {
            if (escaped) {
                current.append(ch)
                escaped = false
                continue
            }
            if (ch == '\\' && doubleQuoted) {
                current.append(ch)
                escaped = true
                continue
            }
            when (ch) {
                '\'' -> if (!doubleQuoted) singleQuoted = !singleQuoted
                '"' -> if (!singleQuoted) doubleQuoted = !doubleQuoted
                '{', '[' -> if (!singleQuoted && !doubleQuoted) depth++
                '}', ']' -> if (!singleQuoted && !doubleQuoted && depth > 0) depth--
            }
            if (ch == ',' && !singleQuoted && !doubleQuoted && depth == 0) {
                if (current.isNotBlank()) fields += current.toString().trim()
                current.clear()
            } else current.append(ch)
        }
        if (current.isNotBlank()) fields += current.toString().trim()
        return fields
    }

    private fun normalizeDns(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val parts = value.split('.')
        if (parts.size == 4 && parts.all { it.isNotEmpty() && it.all(Char::isDigit) && (it.toIntOrNull()?.let { n -> n in 0..255 } == true) }) return value
        if (value.contains(':') && value.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
            return runCatching { if (java.net.InetAddress.getByName(value) is java.net.Inet6Address) value else null }.getOrNull()
        }
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return null
        return value.takeIf { uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null }
    }

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ") + "\""
    private fun normalizeClientFingerprint(raw: String): String? = when (raw) {
        "", "AUTO" -> null
        "CHROME" -> "chrome"
        "CHROME120" -> "chrome120"
        "RANDOM" -> "random"
        else -> null
    }

}
