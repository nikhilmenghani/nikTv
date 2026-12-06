package com.nikhil.niktv.data

import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, manifest = Config.NONE)
class MovieBoxSourceResolverTest {
    private val movie = AlternateSourceTarget("Inception", false, 27205, 2010)
    private val key = Base64.getEncoder().encodeToString("fixture-signing-key".toByteArray())

    private inner class Fixture(val target: AlternateSourceTarget = movie) {
        val requests = mutableListOf<AlternateSourceHttpRequest>()
        var search = JSONArray().put(JSONObject().put("subjectId", "101").put("subjectType", if (target.series) 2 else 1)
            .put("title", target.title).put("releaseDate", "${target.year}-01-01"))
        var rows = JSONArray().put(row(480)).put(row(1080))
        var playback = JSONArray()
        var mpd = "<MPD mediaPresentationDuration=\"PT100M\"><Period><AdaptationSet><Representation height=\"720\"/></AdaptationSet></Period></MPD>"
        var redirectGuest = false
        var firstHostFails = false
        fun row(height: Int, episode: Int = target.episode ?: 0, url: String = "https://bcdn.hakunaymatata.com/fixture/$height.mp4") =
            JSONObject().put("se", target.season ?: 0).put("ep", episode).put("resolution", height).put("requireMemberType", 0)
                .put("resourceLink", url).put("duration", 6000)
        fun resolver() = MovieBoxSourceResolver(signingKey = key, now = { 1_700_000_000_123L }, read = { request, _ ->
            requests += request
            val url = request.url.toHttpUrl()
            if (firstHostFails && url.host == "api6.aoneroom.com") throw AlternateSourceException("Unavailable", httpCode = 503)
            val data = when {
                url.encodedPath.endsWith("/search") -> JSONObject().put("items", search)
                url.encodedPath.endsWith("visitor-login") -> JSONObject().put("token", "guest-fixture")
                url.encodedPath.endsWith("resource/v2") -> JSONObject().put("subjectId", "101").put("subjectType", if (target.series) 2 else 1)
                    .put("subjectTitle", target.title).put("list", rows)
                url.encodedPath.endsWith("play-info/v2") -> JSONObject().put("streams", playback)
                else -> null
            }
            val body = data?.let { JSONObject().put("code", 0).put("data", it).toString() }
                ?: if (url.encodedPath.endsWith(".mpd")) mpd else "0000ftypfixture"
            AlternateSourceHttpResponse(if (redirectGuest && url.encodedPath.endsWith("visitor-login")) "https://unrelated.example.test/session" else request.url, 200, body)
        })
        fun dash() {
            rows = JSONArray()
            val prefix = Base64.getUrlEncoder().withoutPadding().encodeToString("https://sbcdn7.hakunaymatata.com/fixture/".toByteArray())
            playback = JSONArray().put(JSONObject().put("duration", 6000).put("format", "DASH").put("resolutions", "480")
                .put("signCookie", "Edge-Cache-Cookie=urlprefix=$prefix:expires=1800000000:signature=fixture"))
        }
    }

    @Test fun resolvesMovieQualitiesInOrderWithoutLeakingGuestHeaders() = runBlocking {
        val f = Fixture()
        f.search.put(JSONObject().put("subjectId", "900").put("subjectType", 1).put("title", "Inception of Something Else").put("releaseDate", "2010-01-01"))
        val result = f.resolver().resolve(movie)
        assertEquals(listOf(1080,480), result.map { it.height })
        assertTrue(result.all { it.format == "mp4" && it.label.contains("MovieBox") })
        val native = f.requests.filter { it.url.contains("wefeed-mobile") }
        assertTrue(native.all { it.headers["X-Client-Build"]?.contains('.') == true && it.headers.containsKey("X-Tr-Signature") })
        assertTrue(native.none { it.url.contains("isVip") })
        assertTrue(f.requests.filter { it.url.contains("bcdn.") }.all {
            it.headers.keys.none { header -> header.equals("Authorization", true) || header.startsWith("X-", true) } && it.headers["Range"] == "bytes=0-1023"
        })
    }

    @Test fun selectsRequestedEpisodeAndDeduplicatesSeasonSearchRecords() = runBlocking {
        val target = AlternateSourceTarget("Breaking Bad", true, 1396, 2008, 1, 2)
        val f = Fixture(target)
        f.search = JSONArray().put(JSONObject().put("subjectId", "101").put("subjectType", 2).put("title", "Breaking Bad S5").put("releaseDate", "2012-01-01"))
            .put(JSONObject().put("subjectId", "101").put("subjectType", 2).put("title", "Breaking Bad S1").put("releaseDate", "2008-01-01"))
        f.rows = JSONArray().put(f.row(1080, 1)).put(f.row(720, 2))
        val result = f.resolver().resolve(target)
        assertEquals(listOf(720), result.map { it.height })
        assertTrue(f.requests.any { it.url.toHttpUrl().queryParameter("epFrom") == "2" })
    }

    @Test fun wrongYearNeverCreatesGuestSession() = runBlocking {
        val f = Fixture()
        f.search.getJSONObject(0).put("releaseDate", "2020-01-01")
        assertTrue(f.resolver().resolve(movie).isEmpty())
        assertEquals(1, f.requests.size)
    }

    @Test fun upgradeNoticeAndPreviewDoNotBecomePlayableSources() = runBlocking {
        val f = Fixture()
        f.rows = JSONArray().put(f.row(1080, url = "https://macdn.aoneroom.com/other/upgrade.mp4"))
        f.playback = JSONArray().put(JSONObject().put("duration", 23).put("format", "DASH").put("resolutions", "1080"))
        assertTrue(f.resolver().resolve(movie).isEmpty())
        assertFalse(f.requests.any { it.url.contains("macdn") })
    }

    @Test fun dashUsesSignedCookieAndManifestQuality() = runBlocking {
        val f = Fixture().apply { dash() }
        val result = f.resolver().resolve(movie).single()
        assertEquals(720, result.height)
        assertEquals("dash", result.format)
        assertTrue(result.headers["Cookie"]!!.startsWith("Edge-Cache-Cookie="))
        assertFalse(result.vlcCompatible)
        assertEquals(result.headers["Cookie"], f.requests.last().headers["Cookie"])
    }

    @Test fun protectedManifestIsRejected() = runBlocking {
        val f = Fixture().apply { dash(); mpd = "<MPD><ContentProtection schemeIdUri=\"urn:uuid:fixture\"/></MPD>" }
        try { f.resolver().resolve(movie); fail("Protected media accepted") }
        catch (e: AlternateSourceException) { assertEquals(AlternateSourceFailure.PROTECTED_MEDIA, e.kind) }
    }

    @Test fun transportFailureTriesMirrorButSessionRedirectIsTerminal() = runBlocking {
        val f = Fixture().apply { firstHostFails = true }
        assertFalse(f.resolver().resolve(movie).isEmpty())
        assertTrue(f.requests.any { it.url.contains("api4sg.aoneroom.com") })
        val redirected = Fixture().apply { redirectGuest = true }
        try { redirected.resolver().resolve(movie); fail("Redirected session accepted") }
        catch (e: AlternateSourceException) { assertEquals(AlternateSourceFailure.AUTHORIZATION, e.kind) }
        assertEquals(2, redirected.requests.size)
    }

    @Test fun signatureUsesUtf8BodyBytesAndDecodedSortedQuery() {
        val headers = MovieBoxSourceResolver.movieBoxHeaders("https://api6.aoneroom.com/play?z=one%20two&a=%C3%A9".toHttpUrl(),
            "{\"title\":\"Amélie\"}", null, key, 1_700_000_000_123L, "fixture-device")
        assertEquals("1700000000123|2|YJcK8VwuXYR6tpWntmKhbQ==", headers["X-Tr-Signature"])
        val info = JSONObject(headers["X-Client-Info"]!!)
        assertEquals(headers["X-Client-Build"], info.getString("X-Client-Build"))
        assertFalse(headers.containsKey("Authorization"))
    }
}
