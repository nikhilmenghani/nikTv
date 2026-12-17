package com.nikhil.niktv.torrent

import org.junit.Assert.assertEquals
import org.junit.Test

class TorrentTransferLabelTest {
    @Test fun usesRemainingBytesAndRoundsUp() {
        assertEquals("Downloading · 54m left", torrentTransferLabel(78328627, 1503238553, 444416))
        assertEquals("Downloading · 1h 2m left", torrentTransferLabel(1, 3662, 1))
        assertEquals("Downloading · 2s left", torrentTransferLabel(5, 8, 2))
    }

    @Test fun handlesMissingSpeedAndFinalization() {
        assertEquals("Downloading · Estimating…", torrentTransferLabel(1, 2, 0))
        assertEquals("Downloading · Estimating…", torrentTransferLabel(1, null, 1))
        assertEquals("Finishing…", torrentTransferLabel(3, 2, 0))
    }
}
