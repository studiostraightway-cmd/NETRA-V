package com.example.configuration

/**
 * Decides whether a fetched/imported revision may replace the last known-good source state.
 * Suspicious drops are quarantined instead of deleting the previously working nodes.
 */
object SourceUpdatePolicy {

    data class Decision(
        val accepted: Boolean,
        val reason: String? = null
    )

    fun evaluate(
        report: ParseReport,
        previousValidCount: Int,
        allowAnomalyOverride: Boolean = false
    ): Decision {
        if (previousValidCount < 0) {
            return Decision(false, "Invalid source state; update was rejected.")
        }
        if (report.validNodes.isEmpty() && report.duplicateCount == 0) {
            return Decision(
                accepted = false,
                reason = "No usable proxy nodes were extracted; the previous working configuration was preserved."
            )
        }
        if (!allowAnomalyOverride) {
            report.anomalyWarning?.let { warning ->
                return Decision(
                    accepted = false,
                    reason = "Update requires review: $warning The previous working configuration was preserved."
                )
            }
        }
        return Decision(accepted = true)
    }
}
