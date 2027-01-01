package com.example.network

/**
 * Pure eligibility gate for automatic VPN start.
 * User intent, a disconnected tunnel, and Android-validated internet are all required.
 */
object AutoConnectPolicy {
    fun shouldStart(
        autoConnectEnabled: Boolean,
        phase: ConnectionPhase,
        hasValidatedInternet: Boolean
    ): Boolean = autoConnectEnabled &&
        phase == ConnectionPhase.DISCONNECTED &&
        hasValidatedInternet
}
