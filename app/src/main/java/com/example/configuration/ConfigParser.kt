package com.example.configuration

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/**
 * Deduplicates normalized nodes while preserving attribution to the first healthy source.
 */
object ConfigDeduplicator {
    data class DeduplicationResult(
        val uniqueNodes: List<ParsedNode>,
        val duplicateCount: Int
    )

    fun deduplicate(nodes: List<ParsedNode>, existingFingerprints: Set<String> = emptySet()): DeduplicationResult {
        val seen = existingFingerprints.toMutableSet()
        val unique = mutableListOf<ParsedNode>()
        var duplicates = 0
        for (node in nodes) {
            val fp = node.fingerprint.ifEmpty { ConfigNormalizer.normalize(node).fingerprint }
            if (seen.add(fp)) {
                unique.add(node.copy(fingerprint = fp))
            } else {
                duplicates++
            }
        }
        return DeduplicationResult(unique, duplicates)
    }
}

/**
 * Multi-format configuration parser supporting:
 * - Clash / Concord YAML (`proxies:` flow maps and multi-line block sequences)
 * - URI lists (`vless://`, `vmess://`, `trojan://`, `ss://`, `hy2://`, `hysteria2://`, `wg://`)
 * - Base64-encoded subscription payloads
 * - Sing-box / JSON outbound arrays
 */
object ConfigParser {

    fun detectFormat(raw: String): ConfigFormat {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ConfigFormat.UNKNOWN
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return ConfigFormat.JSON
        if (trimmed.contains(Regex("""(?m)^\s*proxies\s*:""")) ||
            (trimmed.contains("server:") && trimmed.contains("port:") && trimmed.contains("type:"))
        ) {
            return ConfigFormat.CLASH_YAML
        }
        if (containsKnownScheme(trimmed)) return ConfigFormat.URI_LIST
        val decoded = tryDecodeBase64(trimmed)
        if (decoded != null && containsKnownScheme(decoded)) return ConfigFormat.BASE64_URI_LIST
        return ConfigFormat.UNKNOWN
    }

    fun parse(
        raw: String,
        existingFingerprints: Set<String> = emptySet(),
        previousValidCount: Int = 0,
        previousBytes: Int = 0
    ): ParseReport {
        val hash = ConfigNormalizer.sha256Hex(raw)
        val format = detectFormat(raw)
        val invalidEntries = mutableListOf<String>()
        val extracted = mutableListOf<ParsedNode>()

        when (format) {
            ConfigFormat.CLASH_YAML -> parseClashYaml(raw, extracted, invalidEntries)
            ConfigFormat.URI_LIST -> parseUriLines(raw, extracted, invalidEntries)
            ConfigFormat.BASE64_URI_LIST -> {
                val decoded = tryDecodeBase64(raw.trim()).orEmpty()
                parseUriLines(decoded, extracted, invalidEntries)
            }
            ConfigFormat.JSON -> parseJsonOutbounds(raw, extracted, invalidEntries)
            ConfigFormat.UNKNOWN -> {
                invalidEntries.add("Unrecognized configuration format (expected Clash YAML, proxy URI list, Base64 subscription, or JSON outbounds)")
            }
        }

        val normalized = extracted.map { ConfigNormalizer.normalize(it) }
        val validCandidates = mutableListOf<ParsedNode>()
        var incompleteCount = 0

        for (node in normalized) {
            val res = ConfigValidator.validate(node)
            if (res.isIncomplete) incompleteCount++
            if (res.isValid) {
                validCandidates.add(node)
            } else {
                invalidEntries.add("${node.name}: ${res.issues.joinToString("; ")}")
            }
        }

        val dedup = ConfigDeduplicator.deduplicate(validCandidates, existingFingerprints)
        val anomaly = ConfigValidator.detectAnomaly(
            previousCount = previousValidCount,
            newValidCount = dedup.uniqueNodes.size + dedup.duplicateCount,
            previousBytes = previousBytes,
            newBytes = raw.toByteArray(Charsets.UTF_8).size
        )

        return ParseReport(
            detectedFormat = format,
            extractedNodes = normalized,
            validNodes = dedup.uniqueNodes,
            invalidEntries = invalidEntries,
            incompleteCount = incompleteCount,
            duplicateCount = dedup.duplicateCount,
            contentHash = hash,
            anomalyWarning = anomaly
        )
    }

    private fun containsKnownScheme(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("vless://", "vmess://", "trojan://", "ss://", "hy2://", "hysteria2://", "wg://", "wireguard://")
            .any { lower.contains(it) }
    }

    private fun parseUriLines(text: String, out: MutableList<ParsedNode>, errors: MutableList<String>) {
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
            .forEachIndexed { idx, line ->
                val node = parseSingleUri(line)
                if (node != null) {
                    out.add(node)
                } else {
                    errors.add("Line ${idx + 1}: unable to parse proxy URI")
                }
            }
    }

    private fun parseSingleUri(line: String): ParsedNode? {
        return try {
            val lower = line.lowercase()
            when {
                lower.startsWith("vmess://") -> parseVmess(line)
                lower.startsWith("vless://") -> parseGenericUri(line, ProtocolType.VLESS)
                lower.startsWith("trojan://") -> parseGenericUri(line, ProtocolType.TROJAN)
                lower.startsWith("hy2://") || lower.startsWith("hysteria2://") -> parseGenericUri(line, ProtocolType.HYSTERIA2)
                lower.startsWith("wg://") || lower.startsWith("wireguard://") -> parseGenericUri(line, ProtocolType.WIREGUARD)
                lower.startsWith("ss://") -> parseShadowsocks(line)
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseVmess(line: String): ParsedNode? {
        val payload = line.substringAfter("://").substringBefore("#").trim()
        val jsonText = tryDecodeBase64(payload) ?: return null
        val obj = JSONObject(jsonText)
        val name = obj.optString("ps", obj.optString("add", "VMess Node"))
        val host = obj.optString("add", "")
        val port = obj.optInt("port", obj.optString("port", "0").toIntOrNull() ?: 0)
        val uuid = obj.optString("id", "")
        val net = obj.optString("net", "tcp")
        val tls = obj.optString("tls", "").equals("tls", ignoreCase = true)
        return ParsedNode(
            name = name,
            protocol = ProtocolType.VMESS,
            host = host,
            port = port,
            credential = uuid,
            network = net,
            tlsEnabled = tls,
            rawConfig = line
        )
    }

    private fun parseGenericUri(line: String, protocol: ProtocolType): ParsedNode? {
        val uri = URI(line.replace(" ", "%20"))
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val credential = uri.userInfo.orEmpty()
        val fragment = uri.rawFragment?.let { safeUrlDecode(it) }.orEmpty()
        val params = parseQuery(uri.rawQuery)
        val network = params["type"] ?: params["net"] ?: "tcp"
        val security = params["security"] ?: ""
        val tls = security.equals("tls", true) || security.equals("reality", true) ||
            protocol == ProtocolType.TROJAN || protocol == ProtocolType.HYSTERIA2
        return ParsedNode(
            name = fragment.ifEmpty { "${protocol.displayName} $host:$port" },
            protocol = protocol,
            host = host,
            port = port,
            credential = credential,
            network = network,
            tlsEnabled = tls,
            rawConfig = line
        )
    }

    private fun parseShadowsocks(line: String): ParsedNode? {
        val withoutScheme = line.substringAfter("://")
        val fragment = if (withoutScheme.contains("#")) safeUrlDecode(withoutScheme.substringAfter("#")) else ""
        val body = withoutScheme.substringBefore("#").substringBefore("?")
        if (body.contains("@")) {
            // SIP002 format: base64(method:password)@host:port
            val credPart = body.substringBefore("@")
            val hostPort = body.substringAfter("@")
            val host = hostPort.substringBeforeLast(":").removePrefix("[").removeSuffix("]")
            val port = hostPort.substringAfterLast(":").toIntOrNull() ?: 0
            val decodedCred = tryDecodeBase64(credPart) ?: credPart
            return ParsedNode(
                name = fragment.ifEmpty { "SS $host:$port" },
                protocol = ProtocolType.SHADOWSOCKS,
                host = host,
                port = port,
                credential = decodedCred,
                network = "tcp",
                tlsEnabled = false,
                rawConfig = line
            )
        } else {
            // Legacy format: base64(method:password@host:port)
            val decoded = tryDecodeBase64(body) ?: return null
            val credPart = decoded.substringBefore("@", "")
            val hostPort = decoded.substringAfter("@", "")
            if (hostPort.isEmpty()) return null
            val host = hostPort.substringBeforeLast(":").removePrefix("[").removeSuffix("]")
            val port = hostPort.substringAfterLast(":").toIntOrNull() ?: 0
            return ParsedNode(
                name = fragment.ifEmpty { "SS $host:$port" },
                protocol = ProtocolType.SHADOWSOCKS,
                host = host,
                port = port,
                credential = credPart,
                network = "tcp",
                tlsEnabled = false,
                rawConfig = line
            )
        }
    }

    private fun parseClashYaml(raw: String, out: MutableList<ParsedNode>, errors: MutableList<String>) {
        val lines = raw.lines()
        var inProxies = false
        var proxySectionIndent = -1
        var currentMap: MutableMap<String, String>? = null
        var currentRaw = StringBuilder()

        fun flushCurrent() {
            val map = currentMap ?: return
            if (map.isNotEmpty()) {
                val node = mapToNode(map, currentRaw.toString().trim())
                if (node != null) out.add(node) else errors.add("YAML proxy entry missing required fields: ${map["name"] ?: "unnamed"}")
            }
            currentMap = null
            currentRaw = StringBuilder()
        }

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)

            if (!inProxies) {
                if (trimmed.startsWith("proxies:") || trimmed == "proxies :") {
                    inProxies = true
                    proxySectionIndent = indent
                }
                continue
            }

            // Leaving proxies section if a top-level key appears
            if (indent <= proxySectionIndent && !trimmed.startsWith("-")) {
                flushCurrent()
                inProxies = false
                continue
            }

            if (trimmed.startsWith("-")) {
                flushCurrent()
                val afterDash = trimmed.removePrefix("-").trim()
                if (afterDash.startsWith("{") && afterDash.endsWith("}")) {
                    val map = parseInlineYamlMap(afterDash.removeSurrounding("{", "}"))
                    val node = mapToNode(map, trimmed)
                    if (node != null) out.add(node) else errors.add("Inline YAML proxy malformed: ${afterDash.take(40)}")
                } else {
                    currentMap = mutableMapOf()
                    currentRaw.appendLine(rawLine)
                    if (afterDash.contains(":")) {
                        val k = afterDash.substringBefore(":").trim().lowercase()
                        val v = unquote(afterDash.substringAfter(":").trim())
                        currentMap?.put(k, v)
                    }
                }
            } else if (currentMap != null && trimmed.contains(":")) {
                currentRaw.appendLine(rawLine)
                val k = trimmed.substringBefore(":").trim().lowercase()
                val v = unquote(trimmed.substringAfter(":").trim())
                currentMap?.put(k, v)
            }
        }
        flushCurrent()

        if (out.isEmpty() && errors.isEmpty()) {
            errors.add("No proxy entries found inside YAML configuration")
        }
    }

    private fun parseInlineYamlMap(inner: String): MutableMap<String, String> {
        val map = mutableMapOf<String, String>()
        val tokens = splitRespectingQuotes(inner, ',')
        for (token in tokens) {
            if (!token.contains(":")) continue
            val k = token.substringBefore(":").trim().lowercase()
            val v = unquote(token.substringAfter(":").trim())
            map[k] = v
        }
        return map
    }

    private fun splitRespectingQuotes(input: String, delimiter: Char): List<String> {
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        var inSingle = false
        var inDouble = false
        var braceDepth = 0
        for (ch in input) {
            when (ch) {
                '\'' -> if (!inDouble) inSingle = !inSingle
                '"' -> if (!inSingle) inDouble = !inDouble
                '{' -> if (!inSingle && !inDouble) braceDepth++
                '}' -> if (!inSingle && !inDouble && braceDepth > 0) braceDepth--
            }
            if (ch == delimiter && !inSingle && !inDouble && braceDepth == 0) {
                parts.add(sb.toString())
                sb.clear()
            } else {
                sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) parts.add(sb.toString())
        return parts
    }

    private fun mapToNode(map: Map<String, String>, raw: String): ParsedNode? {
        val typeStr = map["type"] ?: return null
        val protocol = ProtocolType.fromString(typeStr)
        val host = map["server"] ?: map["host"] ?: ""
        val port = map["port"]?.toIntOrNull() ?: 0
        val name = map["name"] ?: "${protocol.displayName} $host"
        val cred = when (protocol) {
            ProtocolType.VLESS, ProtocolType.VMESS -> map["uuid"].orEmpty()
            ProtocolType.TROJAN, ProtocolType.HYSTERIA2 -> map["password"].orEmpty()
            ProtocolType.SHADOWSOCKS -> listOfNotNull(map["cipher"], map["password"]).joinToString(":")
            ProtocolType.WIREGUARD -> map["private-key"] ?: map["public-key"].orEmpty()
            else -> map["password"] ?: map["uuid"].orEmpty()
        }
        val tls = map["tls"].equals("true", true) ||
            map["security"].equals("tls", true) ||
            map["security"].equals("reality", true) ||
            protocol == ProtocolType.TROJAN ||
            protocol == ProtocolType.HYSTERIA2
        return ParsedNode(
            name = name,
            protocol = protocol,
            host = host,
            port = port,
            credential = cred,
            network = map["network"] ?: "tcp",
            tlsEnabled = tls,
            rawConfig = raw
        )
    }

    private fun parseJsonOutbounds(raw: String, out: MutableList<ParsedNode>, errors: MutableList<String>) {
        try {
            val arr: JSONArray = if (raw.trim().startsWith("[")) {
                JSONArray(raw)
            } else {
                val root = JSONObject(raw)
                root.optJSONArray("outbounds") ?: root.optJSONArray("proxies") ?: JSONArray()
            }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val type = obj.optString("type", obj.optString("protocol", ""))
                if (type.lowercase() in setOf("direct", "block", "dns", "selector", "urltest")) continue
                val protocol = ProtocolType.fromString(type)
                val host = obj.optString("server", obj.optString("address", ""))
                val port = obj.optInt("server_port", obj.optInt("port", 0))
                val name = obj.optString("tag", obj.optString("name", "${protocol.displayName}-$i"))
                val cred = obj.optString("uuid", obj.optString("password", obj.optString("private_key", "")))
                val tlsObj = obj.optJSONObject("tls")
                val tls = tlsObj?.optBoolean("enabled", false) ?: obj.optBoolean("tls", false)
                out.add(
                    ParsedNode(
                        name = name,
                        protocol = protocol,
                        host = host,
                        port = port,
                        credential = cred,
                        network = obj.optString("network", "tcp"),
                        tlsEnabled = tls,
                        rawConfig = obj.toString()
                    )
                )
            }
        } catch (t: Throwable) {
            errors.add("JSON parse error: ${t.message ?: "invalid syntax"}")
        }
    }

    private fun parseQuery(query: String?): Map<String, String> {
        if (query.isNullOrBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val k = pair.substringBefore("=").trim().lowercase()
            val v = pair.substringAfter("=", "").let { safeUrlDecode(it) }
            if (k.isNotEmpty()) k to v else null
        }.toMap()
    }

    private fun safeUrlDecode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun unquote(value: String): String =
        value.trim().removeSurrounding("\"").removeSurrounding("'")

    private fun tryDecodeBase64(input: String): String? {
        val compact = input.replace("\n", "").replace("\r", "").replace(" ", "")
        if (compact.length < 12) return null
        val normalized = compact.replace('-', '+').replace('_', '/').let {
            val rem = it.length % 4
            if (rem == 0) it else it + "=".repeat(4 - rem)
        }
        return runCatching {
            val bytes = Base64.decode(normalized, Base64.DEFAULT)
            String(bytes, Charsets.UTF_8)
        }.getOrNull()
    }
}
