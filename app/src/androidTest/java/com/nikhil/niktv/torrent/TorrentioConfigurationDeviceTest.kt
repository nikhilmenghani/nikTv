package com.nikhil.niktv.torrent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class TorrentioConfigurationDeviceTest {
    @Test fun retiringAdditionalAddonsPreservesTorrentioConfiguration() = runBlocking<Unit> {
        val custom = defaultTorrentioAddon.copy(manifestUrl = "https://torrentio.strem.fun/custom/manifest.json", enabled = false)
        val retired = StremioAddon("retired", "Retired source", "https://retired.invalid/manifest.json")
        assertEquals(listOf(custom), torrentioAddonOnly(listOf(retired, custom)))
        assertEquals(listOf(custom), torrentioAddonOnly(listOf(custom, retired)))
        assertEquals(listOf(custom), torrentioAddonOnly(listOf(custom.copy(id = "previous-custom-id"))))
        assertTrue(torrentioAddonOnly(listOf(retired)).isEmpty())
        assertEquals("https://torrentio.strem.fun/custom/manifest.json", StremioAddonPreferences.manifestUrl("stremio://torrentio.strem.fun/custom/manifest.json"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".regression"))
        StremioAddonPreferences.load(context)
        val previous = StremioAddonPreferences.current
        try {
            StremioAddonPreferences.save(context, listOf(custom))
            assertEquals(listOf(custom), StremioAddonPreferences.current)
            assertThrows(IllegalArgumentException::class.java) { runBlocking { StremioAddonPreferences.save(context, listOf(custom, retired)) } }
        } finally { StremioAddonPreferences.save(context, previous) }
    }

    @Test fun retainedTorrentioStreamsKeepExactFileAndEpisodeSelection() {
        val hash = "a".repeat(40)
        val card = com.nikhil.niktv.discovery.DiscoveryCard(1, true, "Fixture series")
        val source = parseStremioStream(Json.parseToJsonElement("""{"infoHash":"$hash","fileIdx":2,"behaviorHints":{"filename":"Series.S01E02.mkv"}}""").jsonObject,
            defaultTorrentioAddon, card)!!
        val first = TorrentVideoFile(0, "Series.S01E01.mkv", 9000)
        val second = TorrentVideoFile(2, "Series.S01E02.mkv", 1000)
        assertEquals(second, selectStremioTorrentFile(listOf(first, second), source.addon!!))
        assertNull(selectStremioTorrentFile(listOf(first), source.addon))
        assertEquals(second, selectStremioTorrentFile(listOf(first, second), source.addon.copy(fileIndex = null)))
    }
}
