package com.nikhil.niktv.torrent

import android.app.Application
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class MyTorrentClubDetailResolverTest {
    private val magnet = "magnet:?xt=urn:btih:1234567890abcdef1234567890abcdef12345678"
    private val detail = "http://primary.fixture:8080/detail/movie"

    @Test fun anUnusableBackupDoesNotBreakPrimaryMagnetResolution() = runBlocking {
        for (backup in listOf("", "custom value", "ftp://backup.fixture/path")) {
            val resolver = MyTorrentClubDetailResolver(MyTorrentClubUrls("http://primary.fixture:8080", backup))
            assertEquals(detail, resolver.request(detail)?.url.toString())
            val parsed = resolver.parse("<a href='$magnet'>Magnet</a>", detail)
            assertEquals(magnet, parsed.value)
            assertEquals(parsed, resolver.enrich("", detail, parsed,
                fetch = { error("No optional backup request expected") },
                followRedirects = { error("No redirect probe expected") }))
        }
    }

    @Test fun arbitraryBaseTextDoesNotThrowDuringAdapterLookup() {
        for (base in listOf("", "custom value", "ftp://primary.fixture/path")) {
            val resolver = MyTorrentClubDetailResolver(MyTorrentClubUrls(base, ""))
            assertNull(resolver.detailUrl(detail))
            assertNull(resolver.request(detail))
        }
    }

    @Test fun configuredHttpPortPathAndQueryAreUsedForOptionalWebSeeds() = runBlocking {
        val endpoint = "http://backup.fixture:9090/mirror?token=configured#fragment"
        val resolver = MyTorrentClubDetailResolver(MyTorrentClubUrls("http://primary.fixture:8080", endpoint))
        val backupPage = "http://backup.fixture:9090/fixture-post.html"
        val payload = JSONObject().put("fixture-post", "/a/b/c/d/100/x12/y34/file.mkv").toString()
        val parsed = TorrentResolvedLink(magnet, TorrentDetailLinkKind.MAGNET)
        var fetches = 0
        var probes = 0
        val enriched = resolver.enrich("<a href='//backup.fixture:9090/fixture-post.html'>Backup</a>", detail, parsed,
            fetch = { address ->
                assertEquals(backupPage, address); fetches++
                "<div data-vnfo='$payload'></div>"
            }, followRedirects = { probes++; throw java.io.IOException("No redirect needed") })
        assertEquals(1, fetches)
        assertEquals(1, probes)
        val seed = URLDecoder.decode(enriched.value.substringAfter("&ws="), "UTF-8").toHttpUrl()
        assertEquals("http", seed.scheme)
        assertEquals("backup.fixture", seed.host)
        assertEquals(9090, seed.port)
        assertTrue(seed.encodedPath.startsWith("/mirror/a8/"))
        assertTrue(seed.encodedPath.endsWith("/b/c/d/90/x12/y34/file.mkv"))
        assertEquals("configured", seed.queryParameter("token"))
        assertNull(seed.fragment)
    }

    @Test fun otherProvidersKeepTheirExistingOriginPolicy() {
        assertThrows(IllegalArgumentException::class.java) {
            HtmlTorrentDetailResolver("Other", "http://other.fixture", Regex("/detail/.*"), emptyList())
        }
    }
}
