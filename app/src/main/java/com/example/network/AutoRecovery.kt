package com.example.network

import kotlin.math.min
import kotlin.math.pow

/**
 * Auto Recovery policy with exponential backoff, max retry cap (loop prevention),
 * and explicit Kill Switch preservation metadata.
 */
class AutoRecoveryPolicy(
    private val maxAttempts: Int = 5,
    private val baseDelayMs: Long = 2_000L,
    private val maxDelayMs: Long = 60_000L
) {
    data class RecoveryState(
        val isRecovering: Boolean = false,
        val attempt: Int = 0,
        val maxAttempts: Int = 5,
        val nextRetryDelayMs: Long = 0L,
        val reason: String? = null,
        val switchedToFallback: Boolean = false,
        val killSwitchHeld: Boolean = false
    )

    fun nextDelayMs(attempt: Int): Long {
        if (attempt <= 0) return baseDelayMs
        val raw = baseDelayMs * 2.0.pow((attempt - 1).coerceAtMost(8)).toLong()
        return min(raw, maxDelayMs)
    }

    fun shouldRetry(attempt: Int): Boolean = attempt < maxAttempts
}
