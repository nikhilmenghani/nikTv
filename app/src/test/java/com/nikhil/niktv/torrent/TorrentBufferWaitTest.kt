package com.nikhil.niktv.torrent

import com.nikhil.niktv.torrent.TorrentBufferWait.Action.*
import org.junit.Assert.*
import org.junit.Test

class TorrentBufferWaitTest {
    @Test fun offlineDownloadKeepsItsSessionWhileOtherPiecesArrive() {
        val wait = TorrentDownloadWait()
        // More than an hour on the same missing piece. Playback deadlines must not apply.
        for (minute in 0L..65L) {
            assertFalse(wait.stalled(minute * 60_000, 2_000_000_000L + minute * 1024, 9))
        }
    }

    @Test fun offlineIdleTimerResetsOnNewPieceButNotRepeatedData() {
        val wait = TorrentDownloadWait()
        assertFalse(wait.stalled(0, 100, 9))
        assertFalse(wait.stalled(299_999, 100, 10))
        assertFalse(wait.stalled(400_000, 90, 10))
        assertFalse(wait.stalled(599_998, 100, 10))
        assertTrue(wait.stalled(599_999, 100, 10))
    }

    @Test fun activeTransfersKeepWaitingAndReprioritizeMissingStart() {
        val policy = TorrentBufferWait(0, 0)
        assertEquals(WAIT, policy.check(0, 0, 2))
        assertEquals(REPRIORITIZE, policy.check(30000, 100, 2))
        assertEquals(REPRIORITIZE, policy.check(91000, 200, 2))
        assertEquals(WAIT, policy.check(160000, 200, 3))
        assertEquals(STALL, policy.check(250000, 200, 3))
    }
    @Test fun noProgressOrMissingStartCannotBlockForever() {
        val wait = TorrentBufferWait(0, 1000)
        wait.check(0, 1000, 0)
        wait.check(50000, 500, 0)
        assertEquals(STALL, wait.check(90000, 1000, 0))
        assertEquals(STALL, wait.check(600000, 2000, 0))
    }
}
