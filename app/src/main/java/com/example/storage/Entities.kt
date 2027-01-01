package com.example.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sources",
    indices = [Index(value = ["url"], unique = false)]
)
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val sourceType: String, // "URL", "CLIPBOARD", "FILE"
    val url: String = "",
    val enabled: Boolean = true,
    val autoUpdate: Boolean = true,
    val updateIntervalHours: Int = 6,
    val lastUpdatedAt: Long = 0L,
    val lastStatus: String = "PENDING", // "OK", "WARNING", "ERROR", "PENDING"
    val lastError: String? = null,
    val detectedFormat: String = "UNKNOWN",
    val extractedCount: Int = 0,
    val validCount: Int = 0,
    val duplicateCount: Int = 0,
    val invalidCount: Int = 0,
    val incompleteCount: Int = 0,
    val lastContentHash: String = "",
    val anomalyWarning: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "configurations",
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sourceId"])]
)
data class ConfigurationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val version: Int,
    val format: String, // "CLASH_YAML", "URI_LIST", "BASE64_URI_LIST", "JSON"
    val encryptedContent: String,
    val contentHash: String,
    val byteSize: Int,
    val isActive: Boolean = true,
    val summary: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "servers",
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["sourceId"]),
        Index(value = ["fingerprint"], unique = true)
    ]
)
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val fingerprint: String,
    val name: String,
    val protocol: String, // VLESS, VMESS, TROJAN, SHADOWSOCKS, HYSTERIA2, WIREGUARD, UNKNOWN
    val host: String,
    val port: Int,
    val countryCode: String = "UN",
    val countryName: String = "Unknown",
    val network: String = "tcp",
    val tlsEnabled: Boolean = false,
    val encryptedRawConfig: String,
    val isValid: Boolean = true,
    val validationIssues: String = "",
    // Latest health snapshot for fast sorting/filtering
    val healthStatus: String = "UNKNOWN", // "UNKNOWN", "HEALTHY", "DEGRADED", "UNREACHABLE"
    val latencyMs: Int? = null,
    val jitterMs: Int? = null,
    val packetLossPct: Float? = null,
    val dnsMs: Int? = null,
    val downloadMbps: Float? = null,
    val uploadMbps: Float? = null,
    val stabilityScore: Float = 0f,
    val successRate: Float = 0f,
    val compositeScore: Float = 0f,
    val selectionRationale: String = "",
    val lastTestedAt: Long = 0L,
    val cooldownUntil: Long = 0L,
    val isLastSuccessful: Boolean = false,
    val consecutiveFailures: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "server_health",
    foreignKeys = [
        ForeignKey(
            entity = ServerEntity::class,
            parentColumns = ["id"],
            childColumns = ["serverId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["serverId"]), Index(value = ["testedAt"])]
)
data class ServerHealthEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: Long,
    val status: String, // "UNKNOWN", "HEALTHY", "DEGRADED", "UNREACHABLE"
    val latencyMs: Int?,
    val jitterMs: Int?,
    val packetLossPct: Float?,
    val dnsMs: Int?,
    val downloadMbps: Float?,
    val uploadMbps: Float?,
    val success: Boolean,
    val errorReason: String? = null,
    val testedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "connection_history",
    indices = [Index(value = ["startedAt"]), Index(value = ["serverId"])]
)
data class ConnectionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: Long?,
    val serverName: String,
    val protocol: String,
    val countryCode: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val durationSec: Long = 0L,
    val attemptCount: Int = 1,
    val reconnectCount: Int = 0,
    val endReason: String = "ACTIVE", // "USER_DISCONNECT", "CORE_UNAVAILABLE", "SERVER_FAILURE", "NETWORK_LOST", "CANCELLED"
    val avgQualityScore: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val bytesUploaded: Long = 0L,
    val healthResultSummary: String = ""
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    // Connection
    val autoConnect: Boolean = false,
    val autoReconnect: Boolean = true,
    val smartSelection: Boolean = true,
    val connectionTimeoutSec: Int = 15,
    val selectedServerId: Long? = null,
    // Smart Selector Weights (normalized dynamically to 100%)
    val weightStability: Float = 30f,
    val weightLatency: Float = 25f,
    val weightPacketLoss: Float = 20f,
    val weightSpeed: Float = 15f,
    val weightHistory: Float = 10f,
    // Security
    val killSwitchEnabled: Boolean = true,
    val dnsProtectionEnabled: Boolean = true,
    val ipv6Policy: String = "BLOCK", // "BLOCK", "TUNNEL", "ALLOW"
    val secureStorageEnabled: Boolean = true,
    // Performance
    val testIntervalMinutes: Int = 15,
    val speedTestLimitMb: Int = 5,
    val speedTestUserConsent: Boolean = false,
    val backgroundMonitoring: Boolean = true,
    val batteryOptimizationMode: String = "BALANCED", // "PERFORMANCE", "BALANCED", "SAVER"
    // Appearance
    val themeMode: String = "DARK", // "DARK", "LIGHT", "SYSTEM"
    val languageCode: String = "fa", // "fa" (RTL), "en" (LTR)
    // Advanced
    val dnsPrimary: String = "https://1.1.1.1/dns-query",
    val dnsSecondary: String = "https://8.8.8.8/dns-query",
    val routingMode: String = "RULE_BASED", // "RULE_BASED", "GLOBAL", "BYPASS_LAN"
    val splitTunnelBypassPackages: String = "",
    val loggingLevel: String = "INFO", // "ERROR", "WARN", "INFO", "DEBUG"
    @ColumnInfo(defaultValue = "concord")
    val activeCoreId: String = "concord",
    @ColumnInfo(defaultValue = "1080")
    val socksPort: Int = 1080,
    @ColumnInfo(defaultValue = "8080")
    val httpPort: Int = 8080,
    @ColumnInfo(defaultValue = "'AUTO'")
    val networkProfile: String = "AUTO", // AUTO, RESTRICTED, TCP_ONLY
    @ColumnInfo(defaultValue = "'AUTO'")
    val tlsClientFingerprint: String = "AUTO" // AUTO, CHROME, CHROME120, RANDOM
)

@Entity(
    tableName = "diagnostic_reports",
    indices = [Index(value = ["createdAt"])]
)
data class DiagnosticReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val overallStatus: String, // "PASS", "WARN", "FAIL"
    val dnsStatus: String,
    val ipv4Status: String,
    val ipv6Status: String,
    val internetStatus: String,
    val tunnelStatus: String,
    val coreStatus: String,
    val detailsJson: String,
    val createdAt: Long = System.currentTimeMillis()
)


/**
 * Per-device suppression list for nodes explicitly removed by the user.
 * Fingerprints remain blocked when a subscription refreshes the same node.
 */
@Entity(tableName = "excluded_servers")
data class ExcludedServerEntity(
    @PrimaryKey val fingerprint: String,
    val removedAt: Long = System.currentTimeMillis(),
    val displayName: String = "",
    val host: String = ""
)
