package com.nikhil.niktv.data

import org.junit.Assert.*
import org.junit.Test

class AlternateDownloadSourceTest {
    @Test fun supportsDirectManifestAndWorkerOwnedAbibliSourcesButNeverEmbedPages() {
        val stream = AlternateStream("source", "1080p", "https://fixture.invalid/video.mp4", format = "mp4")
        assertTrue(alternateStreamDownloadable(stream))
        assertTrue(alternateStreamDownloadable(stream.copy(format = "hls", abibli = AbibliPlaybackSpec("Ab1234"))))
        assertFalse(alternateStreamDownloadable(stream.copy(route = AlternatePlaybackRoute.CNO_WEB)))
        assertFalse(alternateStreamDownloadable(stream.copy(url = "blob:private-player")))
        assertFalse(alternateStreamDownloadable(stream.copy(url = "file:///private")))
    }

    @Test fun extensionlessHlsAndDashUseManifestDownloadsWhileDirectFilesStayDirect() {
        assertEquals("application/x-mpegURL", offlineManifestMimeType("https://fixture.invalid/video", "hls"))
        assertEquals("application/dash+xml", offlineManifestMimeType("https://fixture.invalid/video", "dash"))
        assertEquals("application/dash+xml", offlineManifestMimeType("https://fixture.invalid/video.mpd?expires=1"))
        assertNull(offlineManifestMimeType("https://fixture.invalid/movie.mp4", "mp4"))
    }

    @Test fun preservesHeadersRequiredByTheSelectedServer() {
        val headers = mapOf("Referer" to "https://fixture.invalid/", "Cookie" to "fixture-session=selected", "User-Agent" to "Fixture")
        assertEquals(headers, offlineDownloadHeaders(headers))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsMalformedHeaderValues() {
        offlineDownloadHeaders(mapOf("Cookie" to "session=fixture\r\nInjected: value"))
    }
}
