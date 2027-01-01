package com.example.storage

import androidx.room.withTransaction
import com.example.security.LogRedactor
import com.example.security.SecureStoragePort
import org.json.JSONArray
import org.json.JSONObject

/**
 * Portable JSON backup & atomic restore for Yalda VPN 2.0.
 * Optionally excludes raw secrets/tokens so users can safely export settings & source metadata.
 */
class BackupManager(
    private val db: YaldaDatabase,
    private val secureStorage: SecureStoragePort
) {

    data class RestoreResult(
        val success: Boolean,
        val restoredSources: Int,
        val settingsRestored: Boolean,
        val error: String? = null
    )

    suspend fun exportBackupJson(includeSecrets: Boolean = false): String {
        val root = JSONObject()
        root.put("app", "NETRAVPN")
        root.put("schemaVersion", 2)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("includesSecrets", includeSecrets)

        val settings = db.appSettingsDao().getSettings() ?: AppSettingsEntity()
        root.put("settings", JSONObject().apply {
            put("autoConnect", settings.autoConnect)
            put("autoReconnect", settings.autoReconnect)
            put("smartSelection", settings.smartSelection)
            put("connectionTimeoutSec", settings.connectionTimeoutSec)
            put("weightStability", settings.weightStability.toDouble())
            put("weightLatency", settings.weightLatency.toDouble())
            put("weightPacketLoss", settings.weightPacketLoss.toDouble())
            put("weightSpeed", settings.weightSpeed.toDouble())
            put("weightHistory", settings.weightHistory.toDouble())
            put("killSwitchEnabled", settings.killSwitchEnabled)
            put("dnsProtectionEnabled", settings.dnsProtectionEnabled)
            put("ipv6Policy", settings.ipv6Policy)
            put("testIntervalMinutes", settings.testIntervalMinutes)
            put("speedTestLimitMb", settings.speedTestLimitMb)
            put("backgroundMonitoring", settings.backgroundMonitoring)
            put("batteryOptimizationMode", settings.batteryOptimizationMode)
            put("themeMode", settings.themeMode)
            put("languageCode", settings.languageCode)
            put("dnsPrimary", settings.dnsPrimary)
            put("dnsSecondary", settings.dnsSecondary)
            put("routingMode", settings.routingMode)
            put("splitTunnelBypassPackages", settings.splitTunnelBypassPackages)
            put("loggingLevel", settings.loggingLevel)
            put("activeCoreId", settings.activeCoreId)
            put("socksPort", settings.socksPort)
            put("httpPort", settings.httpPort)
            put("networkProfile", settings.networkProfile)
            put("tlsClientFingerprint", settings.tlsClientFingerprint)
        })

        val sources = db.sourceDao().getAll()
        val sourcesArr = JSONArray()
        for (s in sources) {
            sourcesArr.put(JSONObject().apply {
                put("name", s.name)
                put("description", s.description)
                put("sourceType", s.sourceType)
                val sourceUrl = if (s.url.isBlank()) "" else secureStorage.decrypt(s.url)
                put("url", if (includeSecrets) sourceUrl else LogRedactor.redact(sourceUrl))
                put("enabled", s.enabled)
                put("autoUpdate", s.autoUpdate)
                put("updateIntervalHours", s.updateIntervalHours)
            })
        }
        root.put("sources", sourcesArr)
        return root.toString(2)
    }

    suspend fun restoreFromJson(jsonString: String): RestoreResult {
        return try {
            val root = JSONObject(jsonString)
            val appSig = root.optString("app")
            if (appSig != "NETRAVPN" && appSig != "YaldaVPN") {
                return RestoreResult(false, 0, false, "Invalid backup format: missing NETRAVPN signature")
            }
            var restoredSources = 0
            var settingsRestored = false

            db.withTransaction {
                root.optJSONObject("settings")?.let { st ->
                    val current = db.appSettingsDao().getSettings() ?: AppSettingsEntity()
                    db.appSettingsDao().upsert(
                        current.copy(
                            autoConnect = st.optBoolean("autoConnect", current.autoConnect),
                            autoReconnect = st.optBoolean("autoReconnect", current.autoReconnect),
                            smartSelection = st.optBoolean("smartSelection", current.smartSelection),
                            connectionTimeoutSec = st.optInt("connectionTimeoutSec", current.connectionTimeoutSec).coerceIn(5, 60),
                            weightStability = st.optDouble("weightStability", current.weightStability.toDouble()).toFloat().coerceIn(0f, 100f),
                            weightLatency = st.optDouble("weightLatency", current.weightLatency.toDouble()).toFloat().coerceIn(0f, 100f),
                            weightPacketLoss = st.optDouble("weightPacketLoss", current.weightPacketLoss.toDouble()).toFloat().coerceIn(0f, 100f),
                            weightSpeed = st.optDouble("weightSpeed", current.weightSpeed.toDouble()).toFloat().coerceIn(0f, 100f),
                            weightHistory = st.optDouble("weightHistory", current.weightHistory.toDouble()).toFloat().coerceIn(0f, 100f),
                            killSwitchEnabled = st.optBoolean("killSwitchEnabled", current.killSwitchEnabled),
                            dnsProtectionEnabled = st.optBoolean("dnsProtectionEnabled", current.dnsProtectionEnabled),
                            ipv6Policy = st.optString("ipv6Policy", current.ipv6Policy),
                            testIntervalMinutes = st.optInt("testIntervalMinutes", current.testIntervalMinutes).coerceIn(5, 240),
                            speedTestLimitMb = st.optInt("speedTestLimitMb", current.speedTestLimitMb).coerceIn(1, 20),
                            backgroundMonitoring = st.optBoolean("backgroundMonitoring", current.backgroundMonitoring),
                            batteryOptimizationMode = st.optString("batteryOptimizationMode", current.batteryOptimizationMode),
                            themeMode = st.optString("themeMode", current.themeMode),
                            languageCode = st.optString("languageCode", current.languageCode),
                            dnsPrimary = st.optString("dnsPrimary", current.dnsPrimary),
                            dnsSecondary = st.optString("dnsSecondary", current.dnsSecondary),
                            routingMode = st.optString("routingMode", current.routingMode),
                            splitTunnelBypassPackages = st.optString("splitTunnelBypassPackages", current.splitTunnelBypassPackages),
                            loggingLevel = st.optString("loggingLevel", current.loggingLevel),
                            activeCoreId = st.optString("activeCoreId", current.activeCoreId),
                            socksPort = st.optInt("socksPort", current.socksPort).coerceIn(1024, 65535),
                            httpPort = st.optInt("httpPort", current.httpPort).coerceIn(1024, 65535),
                            networkProfile = st.optString("networkProfile", current.networkProfile)
                                .uppercase().takeIf { it in setOf("AUTO", "RESTRICTED", "TCP_ONLY") }
                                ?: current.networkProfile,
                            tlsClientFingerprint = st.optString("tlsClientFingerprint", current.tlsClientFingerprint)
                                .uppercase().takeIf { it in setOf("AUTO", "CHROME", "CHROME120", "RANDOM") }
                                ?: current.tlsClientFingerprint
                        )
                    )
                    settingsRestored = true
                }

                val existingUrls = db.sourceDao().getAll().mapNotNull { row ->
                    row.url.takeIf { it.isNotBlank() }?.let { stored ->
                        runCatching { secureStorage.decrypt(stored) }.getOrNull()
                    }
                }.toSet()
                val arr = root.optJSONArray("sources") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "")
                    if (url.isNotEmpty() && existingUrls.contains(url)) continue
                    if (url.contains("[REDACTED]")) continue
                    val name = obj.optString("name", "Imported Source ${i + 1}").take(80)
                    db.sourceDao().insert(
                        SourceEntity(
                            name = name,
                            description = obj.optString("description", "").take(240),
                            sourceType = obj.optString("sourceType", if (url.isNotEmpty()) "URL" else "FILE"),
                            url = if (url.isBlank()) "" else secureStorage.encrypt(url),
                            enabled = obj.optBoolean("enabled", true),
                            autoUpdate = obj.optBoolean("autoUpdate", true),
                            updateIntervalHours = obj.optInt("updateIntervalHours", 6).coerceIn(1, 168)
                        )
                    )
                    restoredSources++
                }
            }
            RestoreResult(true, restoredSources, settingsRestored)
        } catch (t: Throwable) {
            RestoreResult(false, 0, false, LogRedactor.redact(t.message ?: "Malformed JSON backup"))
        }
    }
}
