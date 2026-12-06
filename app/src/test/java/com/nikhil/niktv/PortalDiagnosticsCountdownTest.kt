package com.nikhil.niktv

import com.nikhil.niktv.model.portalDiagnosticsCountdown
import com.nikhil.niktv.model.portalCooldownMessage
import org.junit.Assert.*
import org.junit.Test

class PortalDiagnosticsCountdownTest {
    @Test fun ticksAgainstTheSameDeadlineAndPreservesTheMessage() {
        val message = "Portal protection is active. Wait 1h 0m 0s before making another server request."
        assertEquals(portalCooldownMessage(3600, false), portalDiagnosticsCountdown(message, 3_600_000, 0))
        assertEquals(portalCooldownMessage(3599, false),
            portalDiagnosticsCountdown(message, 3_600_000, 1000))
        assertEquals(portalCooldownMessage(1799, false),
            portalDiagnosticsCountdown(message, 3_600_000, 1_801_000))
    }

    @Test fun expiryAllowsRetryWithoutNegativeOrStaleWaits() {
        val message = "Portal requests are paused for 2s (provider retry delay)"
        assertEquals(portalCooldownMessage(1), portalDiagnosticsCountdown(message, 2000, 1001))
        assertEquals("The provider’s requested wait has ended. You can try again.", portalDiagnosticsCountdown(message, 2000, 3000))
    }

    @Test fun unrelatedDiagnosticsAndUnknownDeadlinesRemainUnchanged() {
        val message = "HTTP response body: retry_after=3600"
        assertEquals(message, portalDiagnosticsCountdown(message, 2000, 1000))
        val pause = "Portal requests are paused for 3600 seconds"
        assertEquals(pause, portalDiagnosticsCountdown(pause, null, 0))
        assertEquals(portalCooldownMessage(3599), portalDiagnosticsCountdown(pause, 3_600_000, 1000))
    }
    @Test fun newMessageIncludesHttpCodeAndTicksWithoutExposingBackoffJargon() {
        val message = portalCooldownMessage(3600)
        assertEquals("The provider's request limit has been reached (HTTP 429). Try again in 1h 0m 0s.", message)
        assertEquals(portalCooldownMessage(3599), portalDiagnosticsCountdown(message, 3_600_000, 1000))
        assertFalse(message.contains("provider retry delay"))
    }
}
