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
    @Test fun manualCatalogueShowsDistinctSeriesAndChosenReferenceBypassesTitleSearch() = runBlocking {
        val target = AlternateSourceTarget("Original library title", true, 1668, season = 5, episode = 10)
        val f = Fixture(target)
        f.nativeSearch = JSONArray().put(JSONObject().put("subjectId", "101").put("subjectType", 2)
            .put("title", "Friends").put("releaseDate", "1994-09-22"))
            .put(JSONObject().put("subjectId", "102").put("subjectType", 2).put("title", "Friends").put("releaseDate", "2002-02-04"))
            .put(JSONObject().put("subjectId", "103").put("subjectType", 1).put("title", "Friends").put("releaseDate", "1971-01-01"))
        val options = f.resolver().searchTitles("Friends", true)
        assertEquals(listOf(1994, 2002), options.map { it.year })
        f.listingTitle = "Friends"
        f.requests.clear()
        assertEquals(2, f.resolver().resolve(target.copy(movieBoxSelection = options.first())).size)
        assertFalse(f.requests.any { it.url.contains("/search") })
        assertTrue(f.requests.filter { it.url.contains("resource/v2") }.all { it.url.toHttpUrl().queryParameter("se") == "5" && it.url.toHttpUrl().queryParameter("epFrom") == "10" })
        val json = kotlinx.serialization.json.Json.encodeToString(MovieBoxCatalogueItem.serializer(), options.first().copy(poster = "https://private.invalid/image"))
        assertFalse(json.contains("private"))
    }
    private val movie = AlternateSourceTarget("Inception", false, 27205, 2010)
    private val key = Base64.getEncoder().encodeToString("fixture-signing-key".toByteArray())

    private inner class Fixture(val target: AlternateSourceTarget = movie) {
        val requests = mutableListOf<AlternateSourceHttpRequest>()
        var search = JSONArray().put(JSONObject().put("subjectId", "101").put("subjectType", if (target.series) 2 else 1)
            .put("title", target.title).put("releaseDate", "${target.year}-01-01"))
        var rows = JSONArray().put(row(480)).put(row(1080))
        var nativeSearch = JSONArray()
        var listingTitle = target.title
        var playback = JSONArray()
        var mpd = "<MPD mediaPresentationDuration=\"PT100M\"><Period><AdaptationSet><Representation height=\"720\"/></AdaptationSet></Period></MPD>"
        var redirectGuest = false
        var firstHostFails = false
        fun row(height: Int, episode: Int = target.episode ?: 0, url: String = "https://bcdn.hakunaymatata.com/fixture/$height.mp4") =
            JSONObject().put("se", target.season ?: 0).put("ep", episode).put("resolution", height).put("requireMemberType", 0)
                .put("resourceLink", url).put("duration", 6000)
        fun resolver(identityYear: suspend (AlternateSourceTarget) -> Int? = { null }) = MovieBoxSourceResolver(
            signingKey = key, now = { 1_700_000_000_123L }, identityYear = identityYear, read = { request, _ ->
            requests += request
            val url = request.url.toHttpUrl()
            if (firstHostFails && url.host == "api6.aoneroom.com") throw AlternateSourceException("Unavailable", httpCode = 503)
            val data = when {
                url.encodedPath.endsWith("/search") -> JSONObject().put("items", if (url.host.startsWith("h5-")) search else nativeSearch)
                url.encodedPath.endsWith("visitor-login") -> JSONObject().put("token", "guest-fixture")
                url.encodedPath.endsWith("resource/v2") -> JSONObject().put("subjectId", "101").put("subjectType", if (target.series) 2 else 1)
                    .put("subjectTitle", listingTitle).put("list", rows)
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

    @Test fun wrongYearNeverResolvesPlaybackResources() = runBlocking {
        val f = Fixture()
        f.search.getJSONObject(0).put("releaseDate", "2020-01-01")
        assertTrue(f.resolver().resolve(movie).isEmpty())
        assertFalse(f.requests.any { it.url.contains("/resource/") || it.url.contains("/play-info/") })
    }

    @Test fun seriesPremiereYearDisambiguatesDifferentShowsWithDuplicateSeasonRecords() = runBlocking {
        val target = AlternateSourceTarget("Friends", true, 1668, 1994, 5, 10)
        val f = Fixture(target)
        f.search = JSONArray().put(JSONObject().put("subjectId", "101").put("subjectType", 2)
            .put("title", "Friends S5").put("releaseDate", "1998-09-24"))
            .put(JSONObject().put("subjectId", "101").put("subjectType", 2)
                .put("title", "Friends S1").put("releaseDate", "1994-09-22"))
            .put(JSONObject().put("subjectId", "102").put("subjectType", 2)
                .put("title", "Friends S1-S7").put("releaseDate", "2002-02-04"))
        assertEquals(listOf(1080, 480), f.resolver().resolve(target).map { it.height })
        assertTrue(f.requests.filter { it.url.contains("resource/v2") }.all {
            it.url.toHttpUrl().queryParameter("subjectId") == "101" &&
                it.url.toHttpUrl().queryParameter("se") == "5" && it.url.toHttpUrl().queryParameter("epFrom") == "10"
        })
        f.requests.clear()
        try { f.resolver().resolve(target.copy(year = null)); fail("Ambiguous shows must require identity") }
        catch (e: AlternateSourceException) { assertEquals(AlternateSourceFailure.IDENTITY, e.kind) }
        assertFalse(f.requests.any { it.url.contains("resource/v2") })
        var yearLookups = 0
        assertEquals(2, f.resolver(identityYear = { requested ->
            assertEquals(1668, requested.tmdbId); yearLookups++; 1994
        }).resolve(target.copy(year = null)).size)
        assertEquals(1, yearLookups)
    }

    @Test fun qualityTagsAreIgnoredInCatalogueAndResourceTitlesButIdentityRemainsStrict() = runBlocking {
        val target = AlternateSourceTarget("Ramayana: Rise of a Legend", false, year = 2026)
        val f = Fixture(target)
        for (suffix in listOf("[CAM]", " [WEB-DL][1080p]", " [hDCaM]")) {
            f.search.getJSONObject(0).put("title", target.title + suffix)
            f.listingTitle = target.title + suffix
            assertEquals(listOf(1080, 480), f.resolver().resolve(target).map { it.height })
        }
        f.search.getJSONObject(0).put("title", target.title + "[English]")
        f.requests.clear()
        assertTrue(f.resolver().resolve(target).isEmpty())
        assertFalse(f.requests.any { it.url.contains("resource/v2") })
        f.search.getJSONObject(0).put("title", target.title + "[CAM]").put("releaseDate", "2025-01-01")
        assertTrue(f.resolver().resolve(target).isEmpty())
        f.search.getJSONObject(0).put("releaseDate", "2026-01-01")
        f.listingTitle = "Ramayana: The Epic[CAM]"
        try { f.resolver().resolve(target); fail("Wrong resource title accepted") }
        catch (e: AlternateSourceException) { assertEquals(AlternateSourceFailure.IDENTITY, e.kind) }
    }

    @Test fun missingWebsiteMovieFallsBackToGuestCatalogueAndReusesTheSessionForPlayback() = runBlocking {
        val target = AlternateSourceTarget("The Avengers", false, 24428, 2012)
        val f = Fixture(target)
        f.nativeSearch = JSONArray(f.search.toString()).put(JSONObject().put("subjectId", "1998")
            .put("subjectType", 1).put("title", "The Avengers").put("releaseDate", "1998-08-14"))
        f.search = JSONArray().put(JSONObject().put("subjectId", "unrelated").put("subjectType", 1)
            .put("title", "Avengers Grimm").put("releaseDate", "2018-01-01"))
        val result = f.resolver().resolve(target)
        assertEquals(listOf(1080, 480), result.map { it.height })
        assertEquals(1, f.requests.count { it.url.contains("visitor-login") })
        val native = f.requests.single { it.url.contains("subject-api/search") }
        assertEquals("Bearer guest-fixture", native.headers["Authorization"])
        assertEquals("POST", native.method)
        assertEquals(24, JSONObject(native.jsonBody!!).getInt("pageSize"))
        assertTrue(f.requests.filter { it.url.contains("resource/v2") }.all { it.url.toHttpUrl().queryParameter("subjectId") == "101" })
    }

    @Test fun fallbackNeverAcceptsTheWrongYearOrAnAmbiguousNativeMatch() = runBlocking {
        val f = Fixture().apply { search = JSONArray() }
        f.nativeSearch = JSONArray().put(JSONObject().put("subjectId", "900").put("subjectType", 1)
            .put("title", "Inception").put("releaseDate", "2020-01-01"))
        assertTrue(f.resolver().resolve(movie).isEmpty())
        assertFalse(f.requests.any { it.url.contains("resource/v2") })
        f.requests.clear()
        f.nativeSearch = JSONArray().put(JSONObject().put("subjectId", "101").put("subjectType", 1)
            .put("title", "Inception").put("releaseDate", "2010-01-01"))
            .put(JSONObject().put("subjectId", "102").put("subjectType", 1).put("title", "Inception").put("releaseDate", "2010-01-01"))
        try { f.resolver().resolve(movie); fail("Ambiguous native titles accepted") }
        catch (e: AlternateSourceException) { assertEquals(AlternateSourceFailure.IDENTITY, e.kind) }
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
