package com.example.configuration

/**
 * A retained node and its last real endpoint probe. UDP/QUIC entries can be retained as
 * fallbacks without being falsely labeled healthy by a TCP-only probe.
 */
data class SelectedNode(
    val node: ParsedNode,
    val wasTested: Boolean,
    val healthStatus: String = "UNKNOWN",
    val latencyMs: Int? = null,
    val jitterMs: Int? = null,
    val packetLossPct: Float? = null,
    val dnsMs: Int? = null,
    val stabilityScore: Float = 0f,
    val successRate: Float = 0f,
    val rationale: String = "Not yet tested with its native protocol",
    val testedAt: Long = 0L
)

data class NodeSelectionResult(
    val selected: List<SelectedNode>,
    val summary: String,
    val warning: String? = null
)
