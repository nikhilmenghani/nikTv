package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.data.TmdbEpisode
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.Collections

class LeetxSearchSourceTest {
    private val adapter = LeetxSearchSource()
    // Keep the intercepted protocols local to this suite, independent of the
    // production registry. Newly registered sites have their own fixture tests.
    private val fixtureAdapters = listOf(ApiBaySearchSource(), BitsearchSearchSource(),
        TorrentsCsvSearchSource(), adapter)
    private val hash = "1234567890abcdef1234567890abcdef12345678"
    private val movie = DiscoveryCard(10378, false, "Big Buck Bunny", date = "2008-04-10")
    private fun row(id: Int = 42, title: String = "Big Buck Bunny 2008 1080p", category: Int = 42,
        size: String = "1.5 GB", seeds: String = "1,234") = """
        <tr><td class="coll-1 name"><a href="/sub/$category/0/" title="Category">C</a>
        <a href="/torrent/$id/Big-Buck-Bunny/">$title</a></td>
        <td class="coll-2 seeds">$seeds</td><td class="coll-3 leeches">12</td>
        <td class="coll-4 size">$size<span class="seeds">$seeds</span></td></tr>
    """.trimIndent()

    @Test fun requestsEncodeQueryAsOneSegmentAndKeepScope() {
        val query = "public domain / & archive?#"
        val request = adapter.request(query)
        assertEquals("1337x.to", request.url.host)
        assertEquals(listOf("search", query, "1", ""), request.url.pathSegments)
        assertNull(request.url.query)
        assertNull(request.url.fragment)
        assertEquals("text/html", request.header("Accept"))
        assertEquals("NikTV/1.0", request.header("User-Agent"))
        assertEquals("Movies", adapter.request(query, scope = TorrentSearchScope.MOVIES).url.pathSegments[2])
        assertEquals("TV", adapter.request(query, scope = TorrentSearchScope.SERIES).url.pathSegments[2])
        assertEquals("Movies", adapter.request(query, movie).url.pathSegments[2])
        assertEquals("TV", adapter.request(query, movie.copy(series = true)).url.pathSegments[2])
    }

    @Test fun parsesRowsWithoutInventingHashesAndKeepsDistinctStableFocusKeys() {
        val rows = adapter.parse("<table>${row()}${row(43)}${row()}</table>")
        assertEquals(2, rows.size)
        val result = sourceFromListing(rows.first(), movie, null, "1337x", adapter.detailResolver)!!
        assertEquals(1_610_612_736L, result.sizeBytes)
        assertEquals(1234, result.seeders)
        assertEquals("1080p", result.quality)
        assertEquals("", result.infoHash)
        assertEquals("", result.magnetUri)
        assertEquals("https://1337x.to/torrent/42/Big-Buck-Bunny/", result.source)
        assertTrue(result.playable)
        val merged = mergeTorrentSources(rows.mapNotNull { sourceFromListing(it, movie, null, "1337x", adapter.detailResolver) })
        assertEquals(2, merged.size)
        assertEquals(2, merged.map { it.key }.toSet().size)
        assertEquals(result.key, result.copy(infoHash = hash, magnetUri = torrentMagnet(hash, result.title)).key)
    }

    @Test fun preservesTitleEpisodeAndSeederRulesBeforeResolving() {
        val series = movie.copy(series = true, title = "Example Show")
        val episode = TmdbEpisode(2, 3, "Episode", null, null, null)
        val row = adapter.parse("<table>${row(title = "Example Show S02E03 1080p", category = 41)}</table>").single()
        assertNotNull(sourceFromListing(row, series, episode, "1337x", adapter.detailResolver))
        assertNull(sourceFromListing(row, series, episode.copy(episodeNumber = 4), "1337x", adapter.detailResolver))
        assertNull(sourceFromListing(row, series, episode, "Other provider"))
        assertNull(sourceFromListing(row.copy(seeds = 0), series, episode, "1337x", adapter.detailResolver))
        assertNotNull(rawTorrentSource(row.copy(seeds = 0), "1337x", adapter.detailResolver))
        assertNull(sourceFromListing(row.copy(detailUrl = "https://example.com/torrent/1/file/"), series, episode, "1337x", adapter.detailResolver))
    }

    @Test fun skipsMalformedAndExcludedRowsAndClassifiesFiles() {
        assertTrue(adapter.parse("<table>${row(category = 48)}${row(size = "unknown")}${row(seeds = "?")}</table>").isEmpty())
        val book = rawTorrentSource(adapter.parse("<table>${row(title = "Public domain book.epub", category = 36)}</table>").single(), "1337x", adapter.detailResolver)!!
        assertEquals(TorrentContentKind.FILE, book.kind)
        assertEquals(TorrentContentKind.VIDEO, rawTorrentSource(adapter.parse("<table>${row(title = "A film", category = 42)}</table>").single(), "1337x", adapter.detailResolver)!!.kind)
        assertEquals(TorrentContentKind.AUDIO, rawTorrentSource(adapter.parse("<table>${row(title = "Recording", category = 23)}</table>").single(), "1337x", adapter.detailResolver)!!.kind)
        assertTrue(adapter.parse("<html>No results were returned</html>").isEmpty())
    }

    @Test fun verificationAndChangedPagesAreReportedInsteadOfLookingLikeEmptySearches() {
        for (html in listOf("<title>Just a moment...</title>", "<title>Attention Required!</title>",
            "<form id=challenge-form></form>", "<html>Unexpected maintenance response</html>")) {
            assertThrows(TorrentSourceUnavailable::class.java) { adapter.parse(html) }
        }
        assertThrows(TorrentSourceUnavailable::class.java) { adapter.magnet("<div class=torrent-detail-page>No link</div>") }
    }

    @Test fun validatesMagnetAndDetailDestination() {
        val magnet = "magnet:?xt=urn:btih:$hash&dn=Big+Buck+Bunny&tr=https%3A%2F%2Fexample.org%2Fannounce"
        assertEquals(magnet, adapter.magnet("<a href='${magnet.replace("&", "&amp;")}'>Magnet</a>"))
        assertThrows(TorrentSourceUnavailable::class.java) { adapter.magnet("<a href='magnet:?xt=urn:btih:${"0".repeat(40)}'>Bad</a>") }
        assertThrows(TorrentSourceUnavailable::class.java) { adapter.magnet("<a href='magnet:?xt=urn:btih:$hash&amp;xt=urn:btih:${"a".repeat(40)}'>Ambiguous</a>") }
        for (url in listOf("http://1337x.to/torrent/1/test/", "https://1337x.to.evil.test/torrent/1/test/",
            "https://1337x.to:444/torrent/1/test/", "https://user@1337x.to/torrent/1/test/", "https://1337x.to/login/",
            "https://1337x.to/torrent/1/test/?next=elsewhere")) assertNull(url, LeetxSearchSource.detailUrl(url))
    }

    @Test fun searchMakesNoDetailRequestsAndSelectionResolvesOnceForPlayDownloadAndPrefetch() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            requests += url.toString()
            val body = when {
                url.host == "1337x.to" && url.encodedPath.startsWith("/torrent/") -> "<a href='magnet:?xt=urn:btih:$hash'>Magnet</a>"
                url.host == "1337x.to" -> "<table>${row()}${row(43)}</table>"
                url.host == "apibay.org" -> "[]"
                url.host == "torrents-csv.com" -> "{\"torrents\":[]}"
                url.host == "bitsearch.eu" -> "<html>No results</html>"
                else -> throw AssertionError("Unexpected source: $url")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val repository = TorrentSearchRepository(http = http, requestSpacingOverrideMillis = 0, adapters = fixtureAdapters)
        val result = repository.searchDirect("Big Buck Bunny", TorrentSearchScope.ALL)
        assertTrue(result.errors.toString(), result.errors.isEmpty())
        assertEquals(2, result.results.size)
        assertEquals(4, requests.size)
        assertFalse(requests.any { "/torrent/" in it })
        val source = result.results.first()
        val resolved = repository.resolveSource(source)
        assertEquals(hash, resolved.infoHash)
        assertEquals(source.key, resolved.key)
        assertEquals(resolved.source, repository.resolveInput(source.source))
        assertEquals(resolved, repository.resolveSource(source))
        assertEquals(1, requests.count { "/torrent/" in it })
        assertEquals("magnet:?xt=urn:btih:$hash", repository.resolveInput("magnet:?xt=urn:btih:$hash"))
        assertEquals(5, requests.size)
    }

    @Test fun blockedProviderDoesNotHideOtherSourcesOrRetry() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val host = chain.request().url.host
            requests += host
            val code = if (host == "1337x.to") 429 else 200
            val body = when (host) {
                "apibay.org" -> """[{"name":"Book.epub","info_hash":"$hash","size":"1000","seeders":"1","category":"601"}]"""
                "torrents-csv.com" -> "{\"torrents\":[]}"
                else -> "<html>No results</html>"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Fixture").body(body.toResponseBody()).build()
        }.build()
        val result = TorrentSearchRepository(http = http, requestSpacingOverrideMillis = 0, adapters = fixtureAdapters).searchDirect("Book", TorrentSearchScope.ALL)
        assertTrue(result.finished)
        assertTrue(result.errors.getValue("1337x").contains("rate limiting"))
        assertEquals(1, result.results.size)
        assertEquals(1, requests.count { it == "1337x.to" })
    }

    @Test fun forbiddenAndUnavailableResponsesKeepTheirActualHttpStatus() = runBlocking {
        for (code in listOf(403, 503)) {
            var requests = 0
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val leetx = chain.request().url.host == "1337x.to"
                if (leetx) requests++
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(if (leetx) code else 200).message("Fixture")
                    .body((if (leetx) "Blocked" else "[]").toResponseBody()).build()
            }.build()
            val result = TorrentSearchRepository(http = http, requestSpacingOverrideMillis = 0, adapters = fixtureAdapters)
                .searchDirect("Public domain film", TorrentSearchScope.MOVIES)
            assertTrue(result.errors.getValue("1337x").contains("HTTP $code"))
            assertTrue(result.searchedProviders.contains("1337x"))
            assertEquals(1, requests)
        }
    }
}
