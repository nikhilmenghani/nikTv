package com.nikhil.niktv.ui

import androidx.media3.common.PlaybackException
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.PlaybackEngine
import org.junit.Assert.*
import org.junit.Test

class AutomaticContainerPlayerFallbackTest {
    private val unsupported = PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
    @Test fun onlyAutoClaimsCompatibleUnsupportedFormatsOnce() {
        for (engine in PlaybackEngine.entries) {
            val policy = AutomaticContainerPlayerFallback()
            assertEquals(engine == PlaybackEngine.AUTO, policy.claim(engine, true, unsupported, null))
            assertFalse(policy.claim(engine, true, unsupported, null))
        }
        assertTrue(AutomaticContainerPlayerFallback().claim(PlaybackEngine.AUTO, true,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED, null))
    }
    @Test fun networkAuthLimitsMalformedAndIncompatibleInputsDoNotSwitchEngines() {
        for (code in listOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_DECODING_FAILED)) {
            assertFalse(AutomaticContainerPlayerFallback().claim(PlaybackEngine.AUTO, true, code, null))
        }
        for (status in listOf(401, 403, 429, 500))
            assertFalse(AutomaticContainerPlayerFallback().claim(PlaybackEngine.AUTO, true, unsupported, status))
        val policy = AutomaticContainerPlayerFallback()
        assertFalse(policy.claim(PlaybackEngine.AUTO, false, unsupported, null))
        assertTrue("An ineligible failure must not spend the one compatible handoff", policy.claim(PlaybackEngine.AUTO, true, unsupported, null))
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
