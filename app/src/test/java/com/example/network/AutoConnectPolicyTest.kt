package com.example.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoConnectPolicyTest {
    @Test
    fun startsOnlyWhenUserEnabledItAndInternetIsValidated() {
        assertTrue(
            AutoConnectPolicy.shouldStart(
                autoConnectEnabled = true,
                phase = ConnectionPhase.DISCONNECTED,
                hasValidatedInternet = true
            )
        )
    }

    @Test
    fun doesNotStartWithoutValidatedInternet() {
        assertFalse(
            AutoConnectPolicy.shouldStart(
                autoConnectEnabled = true,
                phase = ConnectionPhase.DISCONNECTED,
                hasValidatedInternet = false
            )
        )
    }

    @Test
    fun doesNotOverrideAnExistingConnectionOrRecovery() {
        assertFalse(
            AutoConnectPolicy.shouldStart(
                autoConnectEnabled = true,
                phase = ConnectionPhase.CONNECTED,
                hasValidatedInternet = true
            )
        )
        assertFalse(
            AutoConnectPolicy.shouldStart(
                autoConnectEnabled = true,
                phase = ConnectionPhase.RECOVERING,
                hasValidatedInternet = true
            )
        )
    }

    @Test
    fun doesNotStartWhenUserDisabledAutoConnect() {
        assertFalse(
            AutoConnectPolicy.shouldStart(
                autoConnectEnabled = false,
                phase = ConnectionPhase.DISCONNECTED,
                hasValidatedInternet = true
            )
        )
    }
}
