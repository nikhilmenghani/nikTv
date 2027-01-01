package com.nikhil.niktv.data

import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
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
        var collection = JSONArray()
        val byResolution = mutableMapOf<Int, JSONArray>()
        var nativeSearch = JSONArray()
        var listingTitle = target.title
        var playback = JSONArray()
        var videoBody = "0000ftypfixture"
        var beforeRead: (HttpUrl) -> Unit = {}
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
            beforeRead(url)
            if (firstHostFails && url.host == "api6.aoneroom.com") throw AlternateSourceException("Unavailable", httpCode = 503)
            val data = when {
                url.encodedPath.endsWith("/search") -> JSONObject().put("items", if (url.host.startsWith("h5-")) search else nativeSearch)
                url.encodedPath.endsWith("visitor-login") -> JSONObject().put("token", "guest-fixture")
                url.encodedPath.endsWith("resource/v2") -> JSONObject().put("subjectId", "101").put("subjectType", if (target.series) 2 else 1)
                    .put("subjectTitle", listingTitle).put("collectionResolutions", collection)
                    .put("list", byResolution[url.queryParameter("resolution")?.toIntOrNull()] ?: rows)
                url.encodedPath.endsWith("play-info/v2") -> JSONObject().put("streams", playback)
                else -> null
            }
            val body = data?.let { JSONObject().put("code", 0).put("data", it).toString() }
                ?: if (url.encodedPath.endsWith(".mpd")) mpd else videoBody
            AlternateSourceHttpResponse(if (redirectGuest && url.encodedPath.endsWith("visitor-login")) "https://unrelated.example.test/session" else request.url, 200, body)
        })
        fun playbackFile(height: Int) = JSONObject().put("format", "MP4").put("duration", 3501)
            .put("resolutions", height.toString()).put("url", "https://sbcdn7.hakunaymatata.com/fixture/$height.mp4")
            .put("signCookie", "")
        fun dash() {
            rows = JSONArray()
            val prefix = Base64.getUrlEncoder().withoutPadding().encodeToString("https://sbcdn7.hakunaymatata.com/fixture/".toByteArray())
            playback = JSONArray().put(JSONObject().put("duration", 6000).put("format", "DASH").put("resolutions", "480")
                .put("signCookie", "Edge-Cache-Cookie=urlprefix=$prefix:expires=1800000000:signature=fixture"))
        }
    }

    @Test fun seriesWithOnly480InDefaultPageChecksAdvertised720ForThisEpisode() = runBlocking {
        val target = AlternateSourceTarget("The Falcon and the Winter Soldier", true, year = 2021, season = 1, episode = 1,
            movieBoxSelection = MovieBoxCatalogueItem("101", "The Falcon and the Winter Soldier", 2021, true))
        val f = Fixture(target).apply {
            rows = JSONArray().put(row(480))
            // Collection sizes can differ. The 720p entry alone promises no particular episode.
            for (height in listOf(360, 480, 720)) collection.put(JSONObject()
                .put("resolution", height).put("requireMemberType", 0).put("epNum", if (height == 720) 5 else 6))
            byResolution[720] = JSONArray().put(row(720))
        }
        val streams = f.resolver().resolve(target)
        assertEquals(listOf(720, 480), streams.map { it.height })
        val requests = f.requests.map { it.url.toHttpUrl() }.filter { it.encodedPath.endsWith("/resource/v2") }
        assertEquals(listOf("1080", "720"), requests.map { it.queryParameter("resolution") })
        assertTrue(requests.all { it.queryParameter("se") == "1" && it.queryParameter("epFrom") == "1" &&
            it.queryParameter("epTo") == "1" && it.queryParameter("subjectId") == "101" })
        assertEquals(1, f.requests.count { it.url.contains("visitor-login") })
    }

    @Test fun collectionHintsNeverSubstituteForPlayableEpisodeFiles() = runBlocking {
        val target = AlternateSourceTarget("Series", true, season = 1, episode = 2)
        val f = Fixture(target).apply {
            rows = JSONArray().put(row(480))
            collection.put(JSONObject().put("resolution", 2160).put("requireMemberType", 1))
            for (height in listOf(1080, 720, 720, 480, 360)) collection.put(JSONObject()
                .put("resolution", height).put("requireMemberType", 0))
            byResolution[720] = JSONArray().put(row(720, episode = 1)).put(row(720).put("se", 2))
                .put(row(720).put("requireMemberType", 1)).put(row(480))
        }
        assertEquals(480, f.resolver().resolve(target).single().height)
        assertEquals(listOf("1080", "720"), f.requests.mapNotNull { it.url.toHttpUrl().queryParameter("resolution") })
        assertEquals(1, f.requests.count { it.url.endsWith(".mp4") })
    }

    @Test fun collectionUpgradeRateLimitPreservesVerifiedMovieAndStopsAllChecks() = runBlocking {
        val f = Fixture().apply {
            rows = JSONArray().put(row(480))
            collection.put(JSONObject().put("resolution", "720").put("requireMemberType", 0))
            beforeRead = { if (it.queryParameter("resolution") == "720")
                throw AlternateSourceException("Limited", AlternateSourceFailure.RATE_LIMIT, httpCode = 429) }
        }
        assertEquals(480, f.resolver().resolve(movie).single().height)
        assertEquals("720", f.requests.last().url.toHttpUrl().queryParameter("resolution"))
    }

    @Test fun ranksEntirePageBeforeFourProbesAndSkipsDuplicateQualities() = runBlocking {
        val f = Fixture()
        f.rows = JSONArray().put(f.row(240)).put(f.row(360)).put(f.row(480)).put(f.row(720))
            .put(f.row(1080)).put(f.row(1080, url = "https://bcdn.hakunaymatata.com/duplicate.mp4"))
            .put(f.row(2160).put("requireMemberType", 1)).put(f.row(1440).put("duration", 23))
        val chosen = MovieBoxCatalogueItem("101", movie.title, movie.year, false)
        val result = f.resolver().resolve(movie.copy(movieBoxSelection = chosen))
        assertEquals(listOf(1080, 720, 480, 360), result.map { it.height })
        assertEquals(result.map { it.url }, f.requests.filter { it.url.endsWith(".mp4") }.map { it.url })
        assertFalse(f.requests.any { it.url.contains("play-info") || it.url.contains("search") })
    }

    @Test fun advertisedHdWithEmptyFileLinksOnlyShowsThePlayableDashHeight() = runBlocking {
        val target = AlternateSourceTarget("Series", true, season = 1, episode = 1)
        val f = Fixture(target).apply {
            dash()
            fun emptyFile(height: Int) = row(height, url = "").put("sourceUrl", "").put("size", 558176910)
            rows = JSONArray().put(emptyFile(1080))
            for (height in listOf(360, 480, 720, 1080, 2160)) {
                collection.put(JSONObject().put("resolution", height).put("requireMemberType", 0))
                byResolution[height] = JSONArray().put(emptyFile(height))
            }
            playback.getJSONObject(0).put("resolutions", "2160,1080,480")
            mpd = mpd.replace("720", "480")
        }
        val chosen = f.resolver().resolve(target).single()
        assertEquals("dash", chosen.format)
        assertEquals(480, chosen.height)
        assertFalse(f.requests.any { "Range" in it.headers })
        assertEquals(listOf("1080", "720"), f.requests.mapNotNull { it.url.toHttpUrl().queryParameter("resolution") })
        assertEquals(1, f.requests.count { it.url.contains("play-info") })
    }

    @Test fun blankFullHdStillFindsPlayable720AndHonorsExplicitUhdPreference() = runBlocking {
        val f = Fixture().apply {
            rows = JSONArray().put(row(1080, url = ""))
            for (height in listOf(480, 720, 2160)) {
                collection.put(JSONObject().put("resolution", height).put("requireMemberType", 0))
                byResolution[height] = JSONArray().put(row(height))
            }
        }
        assertEquals(720, f.resolver().resolve(movie).single().height)
        assertEquals(listOf("1080", "720"), f.requests.mapNotNull { it.url.toHttpUrl().queryParameter("resolution") })
        f.requests.clear()
        assertEquals(2160, f.resolver().resolve(movie.copy(preferredHeight = 2160)).single().height)
        assertEquals(listOf("1080", "2160"), f.requests.mapNotNull { it.url.toHttpUrl().queryParameter("resolution") })
    }

    @Test fun blankFullHdForAnotherEpisodeDoesNotSuppressRealUhdUpgrade() = runBlocking {
        val target = AlternateSourceTarget("Series", true, season = 2, episode = 4)
        val f = Fixture(target).apply {
            rows = JSONArray().put(row(1080, episode = 3, url = "")).put(row(480))
            collection.put(JSONObject().put("resolution", 2160).put("requireMemberType", 0))
            byResolution[2160] = JSONArray().put(row(2160))
        }
        assertEquals(listOf(2160, 480), f.resolver().resolve(target).map { it.height })
    }

    @Test fun episodePlaybackMp4UpgradesLowResourceAndDoesNotProbeDuplicates() = runBlocking {
        val target = AlternateSourceTarget("Series", true, season = 1, episode = 2)
        val f = Fixture(target).apply {
            dash()
            rows = JSONArray().put(row(480))
            playback.put(playbackFile(480)).put(playbackFile(1080).put("se", 1).put("ep", 2)
                .put("resolutions", "1920x1080")).put(playbackFile(1080))
        }
        val streams = f.resolver().resolve(target)
        assertEquals(listOf(1080, 480), streams.map { it.height })
        assertTrue(streams.all { it.format == "mp4" && it.headers.keys == setOf("User-Agent") })
        assertEquals(2, f.requests.count { it.headers["Range"] == "bytes=0-1023" })
        assertFalse(f.requests.any { it.url.endsWith(".mpd") })
        assertEquals(1, f.requests.count { it.url.contains("play-info") })
    }

    @Test fun onlyFullGuestFilesForThisEpisodeAreProbed() = runBlocking {
        val f = Fixture().apply {
            rows = JSONArray()
            playback.put(playbackFile(1080).put("duration", 23))
                .put(playbackFile(1080).put("url", "https://sbcdn7.hakunaymatata.com/other/upgrade.mp4"))
                .put(playbackFile(1080).put("requireMemberType", 1))
                .put(playbackFile(1080).put("ep", 3))
                .put(playbackFile(1080).put("se", 3))
                .put(playbackFile(1080).put("subjectId", "102"))
                .put(playbackFile(1080).put("resolutions", "480,1080"))
                .put(playbackFile(720).put("resolutions", "720p"))
        }
        assertEquals(720, f.resolver().resolve(movie).single().height)
        assertEquals(1, f.requests.count { "Range" in it.headers })
        f.videoBody = "<html>Update required</html>"
        assertTrue(f.resolver().resolve(movie).isEmpty())
    }

    @Test fun mp4AndResourceChecksShareFourProbeLimit() = runBlocking {
        val f = Fixture().apply {
            rows = JSONArray().put(row(240)).put(row(360)).put(row(480))
            playback.put(playbackFile(720)).put(playbackFile(1080))
        }
        assertEquals(listOf(1080, 480, 360, 240), f.resolver().resolve(movie).map { it.height })
        assertEquals(4, f.requests.count { "Range" in it.headers })
    }

    @Test fun mixedPlaybackUsesExactManifestPathAndKeepsMp4Fallback() = runBlocking {
        val url = "https://sbcdn7.hakunaymatata.com/fixture/index_web.mpd?variant=web"
        val f = Fixture().apply {
            dash()
            playback.getJSONObject(0).put("url", url)
            playback.put(playbackFile(480))
        }
        assertEquals(listOf(720, 480), f.resolver().resolve(movie).map { it.height })
        assertEquals(url, f.requests.last().url)
        f.beforeRead = { if (it.encodedPath.endsWith(".mpd")) throw AlternateSourceException("Limited",
            AlternateSourceFailure.RATE_LIMIT, httpCode = 429) }
        assertEquals(480, f.resolver().resolve(movie).single().height)
    }

    @Test fun playbackCookiesStayWithinAuthorizedCdnAndFolder() = runBlocking {
        val f = Fixture().apply {
            dash()
            val entry = playback.getJSONObject(0)
            val cookie = entry.getString("signCookie")
            entry.put("url", "https://sbcdn7.hakunaymatata.com/fixture2/index.mpd")
            playback.put(playbackFile(1080).put("signCookie", cookie)
                .put("url", "https://bcdn.hakunaymatata.com/fixture/1080.mp4"))
            playback.put(playbackFile(720).put("signCookie", cookie))
        }
        val file = f.resolver().resolve(movie).single()
        assertEquals(720, file.height)
        assertTrue(file.headers.containsKey("Cookie"))
        assertEquals(file.url, f.requests.single { "Cookie" in it.headers }.url)
    }

    @Test fun betterAdaptiveQualityKeepsDirectFilesAndHonorsEpisodeAndMembership() = runBlocking {
        val target = AlternateSourceTarget("Series", true, season = 2, episode = 7)
        val f = Fixture(target).apply {
            dash()
            rows = JSONArray().put(row(480)).put(row(1080, episode = 8))
            mpd = mpd.replace("720", "1080")
            val other = playback.getJSONObject(0).toString()
            playback.put(JSONObject(other).put("resolutions", "2160").put("ep", 8))
                .put(JSONObject(other).put("resolutions", "1440").put("requireMemberType", 1))
        }
        val streams = f.resolver().resolve(target)
        assertEquals(listOf(1080, 480), streams.map { it.height })
        assertEquals(listOf("dash", "mp4"), streams.map { it.format })
        assertTrue(streams.first().headers.containsKey("Cookie"))
        assertFalse(streams.last().headers.containsKey("Cookie"))
        val info = f.requests.single { it.url.contains("play-info") }.url.toHttpUrl()
        assertEquals("2", info.queryParameter("se"))
        assertEquals("7", info.queryParameter("ep"))
    }

    @Test fun skipsGatedAndWrongEpisodeManifestsEvenWhenAdvertisedAsBest() = runBlocking {
        val f = Fixture().apply {
            dash()
            rows = JSONArray().put(row(360))
            val item = playback.getJSONObject(0).put("requireMemberType", 1)
            playback.put(JSONObject(item.toString()).put("requireMemberType", 0).put("ep", 1))
        }
        assertEquals(360, f.resolver().resolve(movie).single().height)
        assertFalse(f.requests.any { it.url.endsWith("mpd") })
    }

    @Test fun equalOrProtectedAdaptiveStreamNeverDisplacesDirectFile() = runBlocking {
        for (hasProtection in listOf(false, true)) {
            val f = Fixture().apply {
                dash()
                rows = JSONArray().put(row(720))
                if (hasProtection) mpd = "<MPD><ContentProtection/><Representation height='2160'/></MPD>"
            }
            assertEquals("mp4", f.resolver().resolve(movie).single().format)
            assertEquals(1, f.requests.count { it.url.endsWith(".mpd") })
        }
    }

    @Test fun optionalChecksStopAtRateLimitWithoutDiscardingPlayableFile() = runBlocking {
        for (path in listOf("480.mp4", "play-info/v2", "index.mpd")) {
            val f = Fixture().apply {
                dash()
                rows = JSONArray().put(row(720)).put(row(480))
                beforeRead = { if (it.encodedPath.endsWith(path)) throw AlternateSourceException(
                    "Limited", AlternateSourceFailure.RATE_LIMIT, httpCode = 429) }
            }
            assertEquals(720, f.resolver().resolve(movie).first().height)
            assertTrue(f.requests.last().url.toHttpUrl().encodedPath.endsWith(path))
        }
    }

    @Test fun cancellingAdaptiveCheckDoesNotStartPlaybackOrRetry() {
        val f = Fixture().apply {
            dash()
            rows = JSONArray().put(row(480))
            beforeRead = { if (it.encodedPath.endsWith("index.mpd")) throw kotlinx.coroutines.CancellationException() }
        }
        assertThrows(kotlinx.coroutines.CancellationException::class.java) { runBlocking { f.resolver().resolve(movie) } }
        assertEquals(1, f.requests.count { it.url.contains("visitor-login") })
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
