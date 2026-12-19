package com.nikhil.niktv.ui

import androidx.media3.common.PlaybackException
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.PlaybackEngine
import org.junit.Assert.*
import org.junit.Test

class AutomaticPlayerFallbackTest {
    @Test fun timeoutsChangeEngineOnceOnlyInAuto() {
        for ((first, next) in listOf(PlaybackEngine.MEDIA3 to PlaybackEngine.VLC, PlaybackEngine.VLC to PlaybackEngine.MEDIA3)) {
            for (choice in PlaybackEngine.entries) {
                val policy = AutomaticPlayerFallback()
                assertNull(policy.onTimeout(choice, first, false))
                assertEquals(next.takeIf { choice == PlaybackEngine.AUTO }, policy.onTimeout(choice, first, true))
                assertNull(policy.onTimeout(choice, next, true))
                assertFalse(policy.claimContainer(choice, true, unsupported, null))
            }
        }
    }

    @Test fun previousContainerOrDecoderFallbackCannotBounceBack() {
        val policy = AutomaticPlayerFallback()
        assertTrue(policy.claimContainer(PlaybackEngine.AUTO, true, unsupported, null))
        assertNull(policy.onTimeout(PlaybackEngine.AUTO, PlaybackEngine.VLC, true))
        val decoder = AutomaticPlayerFallback()
        assertTrue(decoder.claimSwitch(PlaybackEngine.AUTO, true))
        assertNull(decoder.onTimeout(PlaybackEngine.AUTO, PlaybackEngine.VLC, true))
    }

    private val unsupported = PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
    @Test fun onlyAutoClaimsCompatibleUnsupportedFormatsOnce() {
        for (engine in PlaybackEngine.entries) {
            val policy = AutomaticPlayerFallback()
            assertEquals(engine == PlaybackEngine.AUTO, policy.claimContainer(engine, true, unsupported, null))
            assertFalse(policy.claimContainer(engine, true, unsupported, null))
        }
        assertTrue(AutomaticPlayerFallback().claimContainer(PlaybackEngine.AUTO, true,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED, null))
    }
    @Test fun networkAuthLimitsMalformedAndIncompatibleInputsDoNotSwitchEngines() {
        for (code in listOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_DECODING_FAILED)) {
            assertFalse(AutomaticPlayerFallback().claimContainer(PlaybackEngine.AUTO, true, code, null))
        }
        for (status in listOf(401, 403, 429, 500))
            assertFalse(AutomaticPlayerFallback().claimContainer(PlaybackEngine.AUTO, true, unsupported, status))
        val policy = AutomaticPlayerFallback()
        assertFalse(policy.claimContainer(PlaybackEngine.AUTO, false, unsupported, null))
        assertTrue("An ineligible failure must not spend the one compatible handoff", policy.claimContainer(PlaybackEngine.AUTO, true, unsupported, null))
    }
    @Test fun startupRetainsPendingResumeAndRunningOrPausedClockWinsAfterReady() {
        for (type in listOf(CatalogType.MOVIES, CatalogType.SERIES)) {
            assertEquals(47000L, containerFallbackPosition(type, 0, 47000, false))
            assertEquals(48000L, containerFallbackPosition(type, 48000, 47000, false))
            assertEquals(12000L, containerFallbackPosition(type, 12000, 47000, true))
            assertEquals(0L, containerFallbackPosition(type, 0, 47000, true))
        }
        assertEquals(0L, containerFallbackPosition(CatalogType.LIVE_TV, 47000, 47000, false))
    }
}
