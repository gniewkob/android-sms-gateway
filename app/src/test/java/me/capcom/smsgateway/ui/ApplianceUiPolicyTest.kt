package me.capcom.smsgateway.ui

import org.junit.Assert.*
import org.junit.Test

class ApplianceUiPolicyTest {
    private val policy = ApplianceUiPolicy

    @Test fun missingStoredAndRegisteredAreDistinct() {
        assertEquals(ApplianceUiPolicy.Credentials.Missing, policy.credentials({ null }, { false }))
        assertEquals(ApplianceUiPolicy.Credentials.Stored, policy.credentials({ "synthetic" }, { false }))
        assertEquals(ApplianceUiPolicy.Credentials.Registered, policy.credentials({ "synthetic" }, { true }))
    }

    @Test fun unavailableIsNotTreatedAsUnconfigured() {
        assertEquals(ApplianceUiPolicy.Credentials.Unavailable,
            policy.credentials({ error("fixture") }, { false }))
        assertEquals(ApplianceUiPolicy.Credentials.Unavailable,
            policy.credentials({ null }, { error("fixture") }))
    }

    @Test fun tokenEditRequiresExplicitStopAndInactiveGateway() {
        for (credentials in ApplianceUiPolicy.Credentials.values()) {
            for (stopped in listOf(false, true)) {
                for (enabled in listOf(false, true)) {
                    for (active in listOf(null, false, true)) {
                        val expected = stopped && !enabled && active == false &&
                            credentials in listOf(ApplianceUiPolicy.Credentials.Missing,
                                ApplianceUiPolicy.Credentials.Stored)
                        assertEquals(expected, policy.mayEditCredentials(stopped, enabled, active, credentials))
                    }
                }
            }
        }
    }

    @Test fun tokenValidationRejectsWhitespaceControlsAndExcessLength() {
        assertTrue(policy.validToken("a".repeat(32)))
        assertTrue(policy.validToken("a".repeat(512)))
        assertFalse(policy.validToken("a".repeat(31)))
        assertFalse(policy.validToken("a".repeat(513)))
        assertFalse(policy.validToken("a".repeat(32) + "\n"))
        assertFalse(policy.validToken("a".repeat(32) + " "))
        assertFalse(policy.validToken("a".repeat(32) + "ą"))
    }
}
