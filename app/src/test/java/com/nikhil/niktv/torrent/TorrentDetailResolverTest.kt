package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.Collections

class TorrentDetailResolverTest {
    private val hash = "1234567890abcdef1234567890abcdef12345678"
    private val magnet get() = "magnet:?xt=urn:btih:$hash"
    private val detail = "https://fixture.test/detail/42/"
    private val rules = listOf(
        TorrentDetailLinkRule("a.magnet", TorrentDetailLinkKind.MAGNET),
        TorrentDetailLinkRule("a.download", TorrentDetailLinkKind.TORRENT_DOWNLOAD, allowedDownloadHosts = setOf("cdn.fixture.test")))
    private fun resolver(rules: List<TorrentDetailLinkRule> = this.rules) = HtmlTorrentDetailResolver(
        "Fixture", "https://fixture.test/", Regex("/detail/[0-9]+/"), rules)

    private inner class FixtureSource(override val detailResolver: TorrentDetailResolver = resolver()) : TorrentSearchSource {
        override val provider = TorrentSearchProvider.BITSEARCH
        override val directSearchScopes = TorrentSearchScope.entries.toSet()
        override fun request(query: String, card: DiscoveryCard?, scope: TorrentSearchScope): Request =
            torrentSearchRequest("https://fixture.test/search", mapOf("q" to query))
        override fun parse(body: String, card: DiscoveryCard?): List<RawTorrentListing> =
            listOf(RawTorrentListing("Big Buck Bunny 2008 1080p", null, 1000, 8, category = "Movies", detailUrl = detail))
    }

    private fun repository(requests: MutableList<String>, details: (Int) -> String): TorrentSearchRepository {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            check(url.host == "fixture.test") { "Unexpected external request: $url" }
            requests += url.toString()
            val body = if (url.encodedPath.startsWith("/detail/")) details(requests.count { "/detail/" in it }) else "Search fixture"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        return TorrentSearchRepository(http = http, requestSpacingOverrideMillis = 0, adapters = listOf(FixtureSource()))
    }

    @Test fun orderedRulesPreferMagnetAndFallBackToTorrentDownload() {
        val both = "<a class=magnet href='$magnet'>Magnet</a><a class=download href='/download/42.torrent'>File</a>"
        assertEquals(TorrentResolvedLink(magnet, TorrentDetailLinkKind.MAGNET), resolver().parse(both, detail))
        val download = resolver().parse("<a class=magnet href='magnet:?xt=bad'>Bad</a><a class=download href='/download/42.torrent'>File</a>", detail)
        assertEquals(TorrentDetailLinkKind.TORRENT_DOWNLOAD, download.kind)
        assertEquals("https://fixture.test/download/42.torrent", download.value)
        assertNull(download.infoHash)
    }

    @Test fun resolvesRelativeAndConfiguredCdnLinksWithoutTrustingHtmlBase() {
        val result = resolver().parse("<base href='https://wrong.test/'><a class=download href='../../download/42.torrent?token=abc'>Download</a>", detail)
        assertEquals("https://fixture.test/download/42.torrent?token=abc", result.value)
        val cdn = "https://cdn.fixture.test/42.torrent?signature=abc"
        assertEquals(cdn, resolver().parse("<a class=download href='$cdn'>Download</a>", detail).value)
    }

    @Test fun rejectsUnconfiguredHostsAndNonHttpDownloadSchemes() {
        for (link in listOf("https://wrong.test/42.torrent", "https://cdn.fixture.test.evil.test/42.torrent",
            "http://fixture.test/42.torrent", "file:///tmp/42.torrent", "javascript:alert(1)",
            "https://user@fixture.test/42.torrent", "https://fixture.test:444/42.torrent", "#download", "")) {
            assertThrows(link, TorrentSourceUnavailable::class.java) { resolver().parse("<a class=download href='$link'>Download</a>", detail) }
        }
    }

    @Test fun detailRequestValidationAndCustomLinkAttributeAreProviderOwned() {
        assertNull(resolver().request("https://wrong.test/detail/42/"))
        assertNull(resolver().request("https://fixture.test/login/"))
        assertNull(resolver().request("https://fixture.test/detail/42/?next=evil"))
        assertEquals("text/html", resolver().request(detail)!!.header("Accept"))
        val custom = resolver(listOf(TorrentDetailLinkRule("button[data-torrent]", TorrentDetailLinkKind.TORRENT_DOWNLOAD, "data-torrent")))
        assertEquals("https://fixture.test/files/42.torrent", custom.parse("<button data-torrent='/files/42.torrent'>Download</button>", detail).value)
    }

    @Test fun challengePagesAndAmbiguousMagnetsCannotBecomeDownloads() {
        assertThrows(TorrentSourceUnavailable::class.java) { resolver().parse("<title>Just a moment</title>", detail) }
        assertThrows(TorrentSourceUnavailable::class.java) { resolver().parse("<a class=magnet href='$magnet&amp;xt=urn:btih:${"a".repeat(40)}'>Ambiguous</a>", detail) }
        assertThrows(TorrentSourceUnavailable::class.java) { resolver().parse("<html>No supported links</html>", detail) }
    }

    @Test fun genericSearchToDetailToMagnetIsLazyAndCachesResolution() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val repo = repository(requests) { "<a class=magnet href='$magnet'>Magnet</a>" }
        val snapshot = repo.searchSources(DiscoveryCard(10378, false, "Big Buck Bunny", date = "2008-04-10"))
        assertTrue(snapshot.errors.toString(), snapshot.errors.isEmpty())
        val row = snapshot.results.single()
        assertEquals(1, requests.size)
        assertEquals("", row.infoHash)
        assertEquals("Bitsearch", repo.detailProvider(detail))
        val resolved = repo.resolveSource(row)
        assertEquals(magnet, resolved.source)
        assertEquals(hash, resolved.infoHash)
        assertEquals(row.key, resolved.key)
        assertEquals(magnet, repo.resolveInput(detail))
        assertEquals(2, requests.size)
        assertEquals(resolved, repo.resolveSource(row))
        assertEquals(2, requests.size)
    }

    @Test fun genericSearchToDetailToDownloadSupportsFreshSignedLinksAndStableFocusKeys() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val repo = repository(requests) { n -> "<a class=download href='/files/42.torrent?token=$n'>Download</a>" }
        val result = repo.searchDirect("public domain", TorrentSearchScope.MOVIES)
        assertTrue(result.errors.toString(), result.errors.isEmpty())
        val row = result.results.single()
        assertEquals(1, requests.size)
        val resolved = repo.resolveSource(row)
        assertEquals("https://fixture.test/files/42.torrent?token=1", resolved.source)
        assertEquals("", resolved.infoHash)
        assertEquals(row.key, resolved.key)
        assertTrue(resolved.playable)
        assertEquals(detail, torrentDownloadInput(row, resolved.source))
        // A new play/retry/queued-worker resolution must not reuse an expiring URL.
        assertEquals("https://fixture.test/files/42.torrent?token=2", repo.resolveInput(detail))
        assertEquals(3, requests.size)
    }

    @Test fun directMagnetsAndTorrentFileSourcesKeepTheirExistingPath() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val repo = repository(requests) { error("No detail fetch expected") }
        assertEquals(magnet, repo.resolveInput(magnet))
        assertEquals("https://fixture.test/42.torrent", repo.resolveInput("https://fixture.test/42.torrent"))
        assertTrue(requests.isEmpty())
        val row = rawTorrentSource(RawTorrentListing("Public domain film.mkv", null, 1000, 5,
            torrent = "https://fixture.test/42.torrent"), "Fixture")!!
        assertEquals(row.torrentUrl, row.key)
        assertEquals(row.torrentUrl, row.source)
        assertEquals(magnet, torrentDownloadInput(row.copy(detailUrl = detail), magnet))
    }

    @Test fun redirectedDetailPageIsReportedWithoutFollowingIt() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                .header("Location", "https://wrong.test/").body("".toResponseBody()).build()
        }.build()
        val repo = TorrentSearchRepository(http = http, requestSpacingOverrideMillis = 0, adapters = listOf(FixtureSource()))
        try { repo.resolveInput(detail); fail("Expected a redirect error") }
        catch (expected: TorrentSourceUnavailable) { assertTrue(expected.message!!.contains("redirected")) }
        assertEquals(listOf(detail), requests)
    }
}
