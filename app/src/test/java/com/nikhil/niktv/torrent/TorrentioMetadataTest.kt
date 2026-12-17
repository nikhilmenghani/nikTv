package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TorrentioMetadataTest {
    private fun source(title: String, structured: Boolean = false) = requireNotNull(parseStremioStream(buildJsonObject {
        put("infoHash", "a".repeat(40))
        put("name", "Torrentio 1080p")
        put("title", title)
        if (structured) {
            putJsonObject("behaviorHints") { put("videoSize", 1048576) }
            put("seeders", 12)
        }
    }, defaultTorrentioAddon, DiscoveryCard(7, false, "Movie")))

    @Test fun readsMetadataEvenBeyondVisibleTitle() {
        val row = source("Movie 2026 1080p 1.4GB.mkv\n👤 0 💾 4.46 GB ⚙ 1337x")
        assertEquals("4.46 GB", row.sizeLabel)
        assertEquals(0, row.seeders)
        assertEquals("1080p · 4.46 GB · 0 seeders · 1337x", row.releaseDetails)
        assertTrue(row.playable)
        assertTrue(row.title.contains("Movie 2026"))
        assertEquals(42, source("Movie.mkv 👤 42 💾 800 MB").seeders)
    }

    @Test fun structuredValuesWinAndUnknownIsNotZeroSeeds() {
        val row = source("Movie 1080p 👤 0 💾 4.46 GB", true)
        assertEquals(1048576L, row.sizeBytes)
        assertEquals(12, row.seeders)
        assertEquals(-1, source("Movie 1080p").seeders)
        assertEquals(0L, source("Movie 2026 1080p HEVC").sizeBytes)
        assertEquals("2.60 GB", source("Movie.2.6GB.mkv").sizeLabel)
    }
}
