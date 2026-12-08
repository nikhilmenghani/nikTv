package com.nikhil.niktv.ui

import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayingSourceDownloadDeviceTest {
    @Test fun currentServerDownloadsWithoutLookupAndAppearsInTheOfflineLibrary() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".regression"))
        val owner = UserScope("local-download-fixture", "viewer")
        val store = ProfileStore(context)
        PlaybackEngineFixtureTest().FixtureServer().use { server ->
            for (portal in listOf("fixture:iptv", "alternate:torrents")) {
                val stream = AlternateStream("moviebox:fixture", "1080p · MovieBox", "${server.base}/movie.mp4", format = "mp4", height = 1080)
                val item = MediaItem("movie", "Offline source fixture", null, null, externalTmdbId = 999991)
                val playing = PlayingMedia(item, stream.url, CatalogType.MOVIES, userScope = owner, profileKey = portal,
                    alternateSource = AlternatePlaybackSource(AlternateSourceTarget(item.title, false, tmdbId = item.externalTmdbId),
                        listOf(stream), stream.id, portal))
                var entry = enqueuePlayingSourceDownload(context, playing)
                try {
                    withTimeout(45_000) {
                        while (OfflineMediaDownloads.info(context, entry.requestId, entry.downloadId).status != OfflineDownloadStatus.COMPLETE) delay(200)
                    }
                    assertTrue(store.scoped(owner).offlineDownloads.first().any { it.key == entry.key && it.requestId == entry.requestId })
                    assertTrue(playerOfflineEntryMatches(entry, playing))
                    val uri = requireNotNull(OfflineMediaDownloads.playableUri(context, entry.requestId, entry.sourceUrl, entry.downloadId))
                    val metadata = android.media.MediaMetadataRetriever()
                    try {
                        metadata.setDataSource(context, android.net.Uri.parse(uri))
                        assertTrue("The saved file can be opened offline", metadata.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() > 0)
                    } finally { metadata.release() }
                    assertEquals("Repeated taps reuse the owned download", entry.requestId, enqueuePlayingSourceDownload(context, playing).requestId)
                    val previous = entry
                    var lookups = 0
                    entry = redownloadOfflineMedia(context, owner, previous, sourceLookup = { target ->
                        lookups++
                        assertEquals(1080, target.preferredHeight)
                        listOf(stream)
                    })
                    assertEquals("Redownload refreshes the selected source exactly once", 1, lookups)
                    assertNotEquals("Redownload has a clean physical destination", previous.requestId, entry.requestId)
                    withTimeout(45_000) {
                        while (OfflineMediaDownloads.info(context, entry.requestId, entry.downloadId).status != OfflineDownloadStatus.COMPLETE) delay(200)
                    }
                    val freshUri = requireNotNull(OfflineMediaDownloads.playableUri(context, entry.requestId, entry.sourceUrl, entry.downloadId))
                    val freshMetadata = android.media.MediaMetadataRetriever()
                    try {
                        freshMetadata.setDataSource(context, android.net.Uri.parse(freshUri))
                        assertTrue(freshMetadata.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() > 0)
                    } finally { freshMetadata.release() }
                    assertEquals(1, store.scoped(owner).offlineDownloads.first().count { it.key == entry.key })
                    val retained = entry
                    try {
                        redownloadOfflineMedia(context, owner, retained, sourceLookup = { error("Fixture source unavailable") })
                        fail("Failed lookup must not replace the saved file")
                    } catch (_: IllegalStateException) { }
                    assertEquals(retained.requestId, store.scoped(owner).offlineDownloads.first().single { it.key == retained.key }.requestId)

                } finally {
                    OfflineMediaDownloads.remove(context, entry.requestId, entry.downloadId)
                    store.removeOfflineDownload(entry.key, entry.requestId, owner)
                }
            }
        }
    }
}
