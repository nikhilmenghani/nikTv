package com.nikhil.niktv.torrent

import org.junit.Assert.assertEquals
import org.junit.Test

class TorrentTransferLabelTest {
    @Test fun compactReleaseDetailsPreferLanguageAndFallBackToCodec() {
        assertEquals(TransferTags("1080p", "HDTS · English"),
            transferTags("Example.Movie.2026.V2.1080p.NEW.SOURCE.HDTS.CLEAN.English.Mic.Audio.x264.CHS.mkv"))
        assertEquals(TransferTags("720p", "HDCAM · x264"), transferTags("Movie_(2026)_720p_HDCAMRip-HDCAM_x264.mkv"))
        assertEquals(TransferTags("2160p", "WEB-DL · Hindi"), transferTags("[Hindi] 4K.Web-DL.H.265.mp4"))
        assertEquals(TransferTags(null, ""), transferTags("Cambridge.Englishman.S01E07.mp4"))
        assertEquals(TransferTags(null, ""), transferTags(""))
    }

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
