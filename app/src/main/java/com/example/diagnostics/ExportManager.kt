package com.example.diagnostics

import com.example.security.LogRedactor
import com.example.storage.ConnectionHistoryEntity
import com.example.storage.DiagnosticReportEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates sanitized CSV, JSON, and shareable text reports with PII/secrets redacted by default.
 */
object ExportManager {

    fun historyToCsv(entries: List<ConnectionHistoryEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("id,serverName,protocol,countryCode,startedAt,endedAt,durationSec,attemptCount,reconnectCount,endReason,avgQualityScore,bytesDownloaded,bytesUploaded")
        for (e in entries) {
            sb.appendLine(
                listOf(
                    e.id,
                    escapeCsv(LogRedactor.redact(e.serverName)),
                    e.protocol,
                    e.countryCode,
                    e.startedAt,
                    e.endedAt ?: "",
                    e.durationSec,
                    e.attemptCount,
                    e.reconnectCount,
                    e.endReason,
                    "%.1f".format(e.avgQualityScore),
                    e.bytesDownloaded,
                    e.bytesUploaded
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    fun historyToJson(entries: List<ConnectionHistoryEntity>): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("serverName", LogRedactor.redact(e.serverName))
                put("protocol", e.protocol)
                put("countryCode", e.countryCode)
                put("startedAt", e.startedAt)
                put("endedAt", e.endedAt ?: JSONObject.NULL)
                put("durationSec", e.durationSec)
                put("attemptCount", e.attemptCount)
                put("reconnectCount", e.reconnectCount)
                put("endReason", e.endReason)
                put("avgQualityScore", e.avgQualityScore.toDouble())
                put("bytesDownloaded", e.bytesDownloaded)
                put("bytesUploaded", e.bytesUploaded)
            })
        }
        return JSONObject().put("exportedAt", System.currentTimeMillis()).put("history", arr).toString(2)
    }

    fun buildShareableDiagnosticReport(
        report: DiagnosticReportEntity,
        coreLogs: List<String>,
        redactIp: Boolean = true
    ): String {
        val sb = StringBuilder()
        sb.appendLine("=== NETRA VPN Diagnostic Report (Redacted) ===")
        sb.appendLine("Overall: ${report.overallStatus}")
        sb.appendLine("DNS: ${report.dnsStatus} | IPv4: ${report.ipv4Status} | IPv6: ${report.ipv6Status}")
        sb.appendLine("Internet: ${report.internetStatus} | Tunnel: ${report.tunnelStatus} | Core: ${report.coreStatus}")
        sb.appendLine("--- Details ---")
        sb.appendLine(LogRedactor.redact(report.detailsJson, redactIp = redactIp))
        if (coreLogs.isNotEmpty()) {
            sb.appendLine("--- Recent Core Logs ---")
            coreLogs.takeLast(20).forEach { sb.appendLine(LogRedactor.redact(it, redactIp = redactIp)) }
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
