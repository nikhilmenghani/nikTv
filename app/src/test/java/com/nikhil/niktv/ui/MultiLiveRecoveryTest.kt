package com.nikhil.niktv.ui

import androidx.media3.common.PlaybackException
import com.nikhil.niktv.ui.MultiLiveRecovery.Action.*
import org.junit.Assert.*
import org.junit.Test

class MultiLiveRecoveryTest {
    private val pane = MultiLiveRecovery().apply { started(0) }

    @Test fun onlyRecoverHttpFailuresAfterPlaybackAndNeverRetryRejections() {
        val http = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        for (status in listOf(404, 410, 500, 502, 503, 504)) {
            assertTrue(canRecoverMultiLive(true, http, status, false))
            assertFalse(canRecoverMultiLive(false, http, status, false))
        }
        for (status in listOf(400, 401, 403, 429)) {
            assertFalse(canRecoverMultiLive(true, http, status, false))
        }
        assertTrue(canRecoverMultiLive(true, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW, null, false))
        assertTrue(canRecoverMultiLive(true, PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null, true))
        assertFalse(canRecoverMultiLive(true, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, null, false))
    }

    @Test fun onePlaylistRejoinThenOneRenewalEvenAcrossPlayerRecreation() {
        assertEquals(WAIT, checkAt(1_999))
        assertEquals(REJOIN, checkAt(2_000))
        assertEquals(WAIT, checkAt(7_999, returning = true))
        assertEquals(RENEW, checkAt(8_000))
        pane.started(10_000)
        assertEquals(STOP, checkAt(16_000))
        assertEquals(STOP, checkAt(90_000, returning = true))
    }

    @Test fun onGridReturnOnlyStalledBackgroundPanesNeedAttention() {
        assertEquals(WAIT, checkAt(4_000, stopped = false, returning = true))
        assertEquals(WAIT, checkAt(6_000, stopped = false))
        assertEquals(REJOIN, checkAt(6_000, stopped = false, returning = true))
        assertEquals(WAIT, checkAt(20_000, playing = true, returning = true))
        assertEquals(WAIT, checkAt(50_000, blocked = true, returning = true))
        assertEquals(WAIT, checkAt(52_000, stopped = false))
        assertEquals(1, pane.attempts)
    }

    @Test fun silentStartupTimeoutAndProviderCooldown() {
        assertEquals(WAIT, checkAt(29_999, stopped = false))
        assertEquals(REJOIN, checkAt(30_000, stopped = false))
        assertEquals(STOP, checkAt(60_000, stopped = false, paused = true))
        assertEquals(1, pane.attempts)
    }

    @Test fun pausedTimeAndBriefPlaybackDoNotRestoreBudget() {
        assertEquals(REJOIN, checkAt(2_000))
        checkAt(4_000, playing = true)
        checkAt(63_000, playing = true)
        checkAt(64_000, blocked = true)
        checkAt(130_000, blocked = true)
        assertEquals(RENEW, checkAt(136_000))
        for (t in 138_000L..198_000L step 2_000L) checkAt(t, playing = true)
        assertEquals(REJOIN, checkAt(200_000))
    }

    @Test fun automaticRenewalsAreSpacedAcrossTheWholeGrid() {
        val gate = MultiLiveRenewalGate()
        assertEquals(0L, gate.remaining(0))
        gate.record(0)
        assertEquals(9_999L, gate.remaining(1))
        assertEquals(0L, gate.remaining(10_000))
        gate.record(10_001)
        assertEquals(1L, gate.remaining(20_000))
    }

    private fun checkAt(now: Long, playing: Boolean = false, stopped: Boolean = !playing,
                        blocked: Boolean = false, returning: Boolean = false, paused: Boolean = false) =
        pane.check(now, now, playing, stopped, blocked, returning, paused)
}
