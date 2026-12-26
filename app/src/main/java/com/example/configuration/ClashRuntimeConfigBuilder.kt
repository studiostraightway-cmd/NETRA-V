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
        httpPort: Int = 8080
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
        return if (raw.startsWith("{")) {
            buildJson(raw, name, dns1, dns2, ipv6Enabled, socksPort, httpPort)
        } else {
            buildYaml(raw, name, dns1, dns2, ipv6Enabled, socksPort, httpPort)
        }
    }

    private fun buildJson(raw: String, name: String, dns1: String, dns2: String, ipv6: Boolean, socks: Int, http: Int): Result {
        val proxy = try { JSONObject(raw) } catch (_: Throwable) {
            return Result.Failure("JSON node record is malformed.")
        }
        val type = proxy.optString("type").lowercase()
        val allowed = setOf("ss", "vmess", "vless", "trojan", "hysteria", "hysteria2", "tuic",
            "anytls", "socks5", "http", "wireguard", "snell", "ssr", "ssh", "mieru", "naive")
        if (type !in allowed || proxy.optString("server").isBlank() || proxy.optInt("port", -1) !in 1..65535 ||
            proxy.has("server_port")) {
            return Result.Failure("Only complete Clash Proxy JSON records can be safely converted; reduced URI or Sing-box records are not accepted.")
        }
        proxy.put("name", name)
        val profile = JSONObject()
            .put("mixed-port", 0)
            .put("socks-port", socks)
            .put("port", http)
            .put("allow-lan", false)
            .put("mode", "rule")
            .put("log-level", "warning")
            .put("ipv6", ipv6)
            .put("dns", JSONObject().put("enable", true).put("ipv6", ipv6)
                .put("enhanced-mode", "fake-ip").put("nameserver", JSONArray().put(dns1).put(dns2)))
            .put("proxies", JSONArray().put(proxy))
            .put("proxy-groups", JSONArray().put(JSONObject().put("name", GROUP).put("type", "select").put("proxies", JSONArray().put(name))))
            .put("rules", JSONArray().put("MATCH,$GROUP"))
        return Result.Success(profile.toString())
    }

    private fun buildYaml(raw: String, name: String, dns1: String, dns2: String, ipv6: Boolean, socks: Int, http: Int): Result {
        val lines = raw.lines().toMutableList()
        val first = lines.indexOfFirst { it.isNotBlank() }
        if (first < 0 || !lines[first].trimStart().startsWith("-")) {
            return Result.Failure("A complete single Clash YAML proxy record is required.")
        }
        val entryIndent = lines[first].indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        fun rootKey(line: String): String? {
            val trimmed = line.trim()
            val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val value = when {
                indent == entryIndent && trimmed.startsWith("-") -> trimmed.removePrefix("-").trim()
                indent == entryIndent + 2 -> trimmed
                else -> return null
            }
            return value.substringBefore(':').trim().lowercase()
        }
        val keys = lines.mapNotNull(::rootKey).toSet()
        if (!keys.containsAll(setOf("name", "type", "server", "port"))) {
            return Result.Failure("Clash YAML proxy record must contain name, type, server and port at its root.")
        }
        val secondEntry = lines.drop(first + 1).any { line ->
            line.trimStart().startsWith("-") && line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0) == entryIndent
        }
        if (secondEntry) return Result.Failure("Only one selected proxy record can be connected at a time.")
        val nameIndex = lines.indexOfFirst { rootKey(it) == "name" }
        val prefix = lines[nameIndex].substringBefore("name:") + "name: "
        lines[nameIndex] = prefix + quote(name)
        val proxyBlock = lines.joinToString("\n") { "  $it" }
        val bool = if (ipv6) "true" else "false"
        val profile = buildString {
            appendLine("mixed-port: 0")
            appendLine("socks-port: $socks")
            appendLine("port: $http")
            appendLine("allow-lan: false")
            appendLine("mode: rule")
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
            appendLine("  - name: ${quote(GROUP)}")
            appendLine("    type: select")
            appendLine("    proxies:")
            appendLine("      - ${quote(name)}")
            appendLine("rules:")
            appendLine("  - ${quote("MATCH,$GROUP")}")
        }
        return Result.Success(profile)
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
}
