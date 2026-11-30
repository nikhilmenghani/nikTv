package com.nikhil.niktv.data

import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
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
class FlixQuestSourceResolverTest {
    private val movie = AlternateSourceTarget("The Matrix", false, tmdbId = 603, provider = AlternateSourceProvider.FLIXQUEST)
    private val episode = movie.copy(title = "Breaking Bad", series = true, tmdbId = 1396, season = 5, episode = 16)
    private val base = "https://scraper.example.test"
    private val mediaUrl = "https://media.example.test/master.m3u8?token=fixture-signature"
    private val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080,CODECS=\"avc1.4d401f,mp4a.40.2\"\n1080.m3u8\n"
    private val media = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nhttps://media.example.test/segment.ts\n#EXT-X-ENDLIST\n"

    private fun catalog(vararg ids: String): String = JSONObject().put("success", true).put("providers", JSONArray().apply {
        ids.forEach { put(JSONObject().put("id", it).put("name", it).put("alias", it.replaceFirstChar(Char::uppercaseChar)).put("enabled", true)) }
    }).toString()

    private fun link(url: String = mediaUrl, quality: String = "Auto", server: String = "Fixture | Server 1"): JSONObject =
        JSONObject().put("url", url).put("quality", quality).put("server", server).put("isM3U8", true)
            .put("headers", JSONObject().put("Referer", "https://player.example.test/").put("Origin", "https://player.example.test")
                .put("User-Agent", "Fixture player").put("Host", "do-not-forward.example.test").put("X-Unknown", "drop"))

    private fun result(provider: String = "movy", target: AlternateSourceTarget = movie, links: List<JSONObject> = listOf(link())): String =
        JSONObject().put("success", true).put("provider", provider)
            .put("media", JSONObject().put("type", if (target.series) "show" else "movie").put("tmdbId", target.tmdbId.toString())
                .apply { if (target.series) { put("season", target.season); put("episode", target.episode) } })
            .put("links", JSONArray(links)).toString()

    private fun response(request: AlternateSourceHttpRequest, body: String, code: Int = 200) = AlternateSourceHttpResponse(request.url, code, body)

    @Test fun movieUsesExactIdentityAndSuppliedHeadersAndKeepsSignedManifest() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<AlternateSourceHttpRequest>())
        val resolver = FlixQuestSourceResolver(read = { request, _ ->
            requests += request
            response(request, when (request.url.toHttpUrl().encodedPath) {
                "/api/v2/providers" -> catalog("movy")
                "/api/v2/stream-movie" -> result()
                else -> master
            })
        }, baseUrl = base)
        val streams = resolver.resolve(movie)
        val source = requests.single { it.url.contains("stream-movie") }
        assertEquals("603", source.url.toHttpUrl().queryParameter("tmdbId"))
        assertEquals("movy", source.url.toHttpUrl().queryParameter("provider"))
        assertEquals("FlixQuest/android", source.headers["User-Agent"])
        assertEquals(60_000L, source.timeoutMillis)
        assertEquals(mediaUrl, streams.first().url)
        assertEquals(listOf(null, 1080), streams.map { it.height })
        assertEquals("https://media.example.test/1080.m3u8?token=fixture-signature", streams.last().url)
        assertEquals("https://player.example.test/", streams.first().headers["Referer"])
        assertFalse(streams.first().headers.containsKey("Host"))
        assertFalse(streams.first().headers.containsKey("X-Unknown"))
        assertTrue(streams.all { it.id.startsWith("flixquest:movy:") && !it.id.contains("fixture-signature") })
        assertEquals("Movy", streams.first().sourceVariant)
    }

    @Test fun episodePassesExactSeriesSeasonAndEpisodeAndAcceptsApiRootOverride() = runBlocking {
        val requests = mutableListOf<AlternateSourceHttpRequest>()
        val streams = FlixQuestSourceResolver(read = { request, _ ->
            requests += request
            response(request, when {
                request.url.endsWith("/providers") -> catalog("movy")
                request.url.contains("/stream-tv?") -> result(target = episode)
                else -> media
            })
        }, baseUrl = "$base/api/v2/").resolve(episode)
        val url = requests.single { it.url.contains("stream-tv") }.url.toHttpUrl()
        assertEquals("/api/v2/stream-tv", url.encodedPath)
        assertEquals("1396", url.queryParameter("tmdbId"))
        assertEquals("5", url.queryParameter("season"))
        assertEquals("16", url.queryParameter("episode"))
        assertTrue(streams.isNotEmpty())
    }

    @Test fun customBasePathPreservesApiPrefix() = runBlocking {
        val urls = mutableListOf<String>()
        FlixQuestSourceResolver(read = { request, _ ->
            urls += request.url
            response(request, catalog("movy"))
        }, baseUrl = "$base/custom/api/v2").providers()
        assertEquals(listOf("$base/custom/api/v2/providers"), urls)
    }

    @Test fun catalogueExposesAllEnabledServersWithAliasesAndBoundedMetadata() = runBlocking {
        val rows = JSONArray().put(JSONObject().put("id", "disabled").put("enabled", false))
            .put(JSONObject().put("id", "bad/../id").put("enabled", true))
            .put(JSONObject().put("id", "cinejoy").put("name", "Cinejoy").put("alias", "Abyssinia").put("content", "Movies and TV").put("enabled", true))
        repeat(80) { rows.put(JSONObject().put("id", "server$it").put("name", "Server $it").put("enabled", true)) }
        val list = FlixQuestSourceResolver(read = { request, _ -> response(request, JSONObject().put("success", true).put("providers", rows).toString()) }, baseUrl = base).providers()
        assertEquals(64, list.size)
        assertEquals(FlixQuestProvider("cinejoy", "Abyssinia", "Movies and TV"), list.first())
        assertFalse(list.any { it.id == "disabled" || it.id.contains('/') })
    }

    @Test fun explicitServerQueriesOnlyItsEnabledBackendIdentity() = runBlocking {
        val requested = mutableListOf<String>()
        val streams = FlixQuestSourceResolver(read = { request, _ ->
            val url = request.url.toHttpUrl()
            response(request, when {
                url.encodedPath.endsWith("providers") -> catalog("movy", "cinejoy", "aethoflix", "other")
                url.encodedPath.endsWith("stream-movie") -> { requested += url.queryParameter("provider")!!; result(provider = "other") }
                else -> media
            })
        }, baseUrl = base).resolve(movie.copy(flixQuestProviderId = "other"))
        assertEquals(listOf("other"), requested)
        assertTrue(streams.all { it.id.startsWith("flixquest:other:") })
    }

    @Test fun unavailableExplicitServerNeverScrapesAnotherServer() = runBlocking {
        var requests = 0
        for (selected in listOf("unknown", "disabled")) {
            try {
                FlixQuestSourceResolver(read = { request, _ ->
                    requests++
                    response(request, """{"success":true,"providers":[{"id":"movy","enabled":true},{"id":"disabled","enabled":false}]}""")
                }, baseUrl = base).resolve(movie.copy(flixQuestProviderId = selected))
                fail("An unavailable explicit backend must fail")
            } catch (failure: AlternateSourceException) {
                assertEquals(AlternateSourceFailure.SOURCE, failure.kind)
            }
        }
        assertEquals(2, requests)
    }

    @Test fun allServersContinuesPastNinthFailure() = runBlocking {
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val streams = FlixQuestSourceResolver(read = { request, _ ->
            val url = request.url.toHttpUrl()
            response(request, when {
                url.encodedPath.endsWith("providers") -> catalog(*(0 until 12).map { "server$it" }.toTypedArray())
                url.encodedPath.endsWith("stream-movie") -> {
                    val provider = url.queryParameter("provider")!!; requested += provider
                    if (provider == "server10") result(provider) else """{"success":false,"error":"No links"}"""
                }
                else -> media
            })
        }, baseUrl = base).resolve(movie)
        assertTrue(requested.contains("server10"))
        assertTrue(streams.all { it.id.startsWith("flixquest:server10:") })
    }

    @Test fun firstUsableProviderCancelsSlowSiblingsWithAtMostThreeInFlight() = runBlocking {
        val started = AtomicInteger()
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val allStarted = CompletableDeferred<Unit>()
        val stopped = Collections.synchronizedSet(mutableSetOf<String>())
        val streams = FlixQuestSourceResolver(read = { request, _ ->
            val url = request.url.toHttpUrl()
            when {
                url.encodedPath.endsWith("providers") -> response(request, catalog("movy", "cinejoy", "aethoflix", "fourth"))
                url.encodedPath.endsWith("stream-movie") -> {
                    val provider = url.queryParameter("provider")!!
                    peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                    if (started.incrementAndGet() == 3) allStarted.complete(Unit)
                    try {
                        allStarted.await()
                        if (provider == "aethoflix") response(request, result(provider)) else awaitCancellation()
                    } finally { active.decrementAndGet(); stopped += provider }
                }
                else -> response(request, media)
            }
        }, baseUrl = base).resolve(movie)
        assertEquals(3, peak.get())
        assertEquals(0, active.get())
        assertEquals(setOf("movy", "cinejoy", "aethoflix"), stopped)
        assertTrue(streams.first().id.startsWith("flixquest:aethoflix:"))
    }

    @Test fun externalCancellationCancelsEveryStartedProvider() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val resolver = FlixQuestSourceResolver(read = { request, _ ->
            if (request.url.endsWith("providers")) response(request, catalog("movy"))
            else { started.complete(Unit); try { awaitCancellation() } finally { stopped.complete(Unit) } }
        }, baseUrl = base)
        val pending = launch { resolver.resolve(movie) }
        started.await(); pending.cancelAndJoin()
        assertTrue(stopped.isCompleted)
    }

    @Test fun subtitlesAreDedupedAndLazyAndKeepOnlySafeRequiredHeaders() = runBlocking {
        val subtitle = JSONObject().put("file", "https://captions.example.test/api/track?t=fixture-token").put("label", "English").put("lang", "en")
            .put("headers", JSONObject().put("Referer", "https://player.example.test/").put("Cookie", "fixture=value").put("Host", "drop.example.test"))
        val withSubs = link().put("subtitles", JSONArray().put(subtitle).put(subtitle).put(JSONObject().put("file", "http://localhost/unsafe.vtt").put("label", "Unsafe")))
        val requests = mutableListOf<String>()
        val streams = FlixQuestSourceResolver(read = { request, _ ->
            requests += request.url
            response(request, when {
                request.url.endsWith("providers") -> catalog("movy")
                request.url.contains("stream-movie") -> result(links = listOf(withSubs))
                else -> media
            })
        }, baseUrl = base).resolve(movie)
        val sub = streams.first().sidecarSubtitles.single()
        assertEquals("English", sub.label)
        assertEquals("en", sub.language)
        assertEquals("subtitle.vtt", sub.fileName)
        assertEquals("fixture=value", sub.headers["Cookie"])
        assertFalse(sub.headers.containsKey("Host"))
        assertFalse(sub.toString().contains("fixture-token"))
        assertTrue(requests.none { it.contains("captions.example.test") })
    }

    @Test fun repeatedMasterWithQualityMetadataDoesNotInventFixedResolution() = runBlocking {
        val repeated = listOf(link(quality = "1080p").put("hlsVariant", "1080"), link(quality = "720p").put("hlsVariant", "720"))
        val streams = FlixQuestSourceResolver(read = { request, _ -> response(request, when {
            request.url.endsWith("providers") -> catalog("movy")
            request.url.contains("stream-movie") -> result(links = repeated)
            else -> media
        }) }, baseUrl = base).resolve(movie)
        assertEquals(1, streams.size)
        assertNull(streams.single().height)
        assertTrue(streams.single().label.startsWith("Auto"))
    }

    @Test fun probesAdaptiveThenPreferredFixedQualityWithoutFetchingEveryVariant() = runBlocking {
        val links = listOf(link("https://media.example.test/4k.m3u8", "2160p"), link("https://media.example.test/auto.m3u8", "Adaptive"),
            link("https://media.example.test/720.m3u8", "720p"), link("https://media.example.test/1080.m3u8", "1080p"))
        val probes = mutableListOf<String>()
        val streams = FlixQuestSourceResolver(read = { request, _ -> response(request, when {
            request.url.endsWith("providers") -> catalog("movy")
            request.url.contains("stream-movie") -> result(links = links)
            else -> { probes += request.url; media }
        }) }, baseUrl = base).resolve(movie)
        assertEquals(listOf("https://media.example.test/auto.m3u8", "https://media.example.test/720.m3u8"), probes)
        assertEquals(listOf(null, 720), streams.map { it.height })
    }

    @Test fun dashAndMp4KeepNativeFormatsAndBoundedProbeHeaders() = runBlocking {
        for (format in listOf("dash", "mp4")) {
            var probe: AlternateSourceHttpRequest? = null
            val item = link("https://media.example.test/video.${if (format == "dash") "mpd" else "mp4"}").put("isM3U8", false).put("isDASH", format == "dash")
            val streams = FlixQuestSourceResolver(read = { request, _ -> response(request, when {
                request.url.endsWith("providers") -> catalog("movy")
                request.url.contains("stream-movie") -> result(links = listOf(item))
                else -> {
                    probe = request
                    if (format == "dash") "<MPD><Period><AdaptationSet><Representation height=\"1080\"/></AdaptationSet></Period></MPD>"
                    else "\u0000\u0000\u0000\u0018ftypisom"
                }
            }) }, baseUrl = base).resolve(movie.copy(flixQuestProviderId = "movy"))
            assertEquals(format, streams.single().format)
            if (format == "dash") assertEquals(1080, streams.single().height)
            else assertEquals("bytes=0-4095", probe!!.headers["Range"])
        }
    }

    @Test fun extensionlessProxyMp4IsProbedAndPreservedWithoutConstructingNewUrl() = runBlocking {
        val raw = "$base/proxy?token=opaque-fixture-token"
        val item = link(raw).put("isM3U8", false).put("isDASH", false)
        var probe: AlternateSourceHttpRequest? = null
        val streams = FlixQuestSourceResolver(read = { request, _ -> response(request, when {
            request.url.endsWith("providers") -> catalog("movy")
            request.url.contains("stream-movie") -> result(links = listOf(item))
            else -> { probe = request; "\u0000\u0000\u0000\u0018ftypisom" }
        }) }, baseUrl = base).resolve(movie)
        assertEquals(raw, streams.single().url)
        assertEquals("mp4", streams.single().format)
        assertEquals("bytes=0-4095", probe!!.headers["Range"])
    }

    @Test fun allServersDiscardsMismatchedProtectedAndBlockedMediaButUsesHealthySibling() = runBlocking {
        for (failure in listOf("identity", "protected", "blocked")) {
            val streams = FlixQuestSourceResolver(read = { request, _ ->
                when {
                    request.url.endsWith("providers") -> response(request, catalog("movy", "cinejoy"))
                    request.url.contains("provider=movy") -> response(request, if (failure == "identity") result(target = movie.copy(tmdbId = 999)) else result(links = listOf(link("https://bad.example.test/video.m3u8"))))
                    request.url.contains("provider=cinejoy") -> response(request, result("cinejoy"))
                    request.url.contains("bad.example.test") -> response(request,
                        if (failure == "protected") "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES\n#EXTINF:10,\npart.ts\n" else "Blocked", if (failure == "blocked") 403 else 200)
                    else -> response(request, media)
                }
            }, baseUrl = base).resolve(movie)
            assertTrue(streams.single().id.startsWith("flixquest:cinejoy:"))
        }
    }

    @Test fun invalidTargetsAndUnsafeBaseNeverMakeARequest() = runBlocking {
        var calls = 0
        val resolver = FlixQuestSourceResolver(read = { request, _ -> calls++; response(request, catalog("movy")) }, baseUrl = base)
        for (bad in listOf(movie.copy(tmdbId = null), episode.copy(episode = 0), episode.copy(season = -1), movie.copy(flixQuestProviderId = "../secret"))) {
            try { resolver.resolve(bad); fail("Invalid target accepted") } catch (failure: AlternateSourceException) { assertEquals(AlternateSourceFailure.IDENTITY, failure.kind) }
        }
        try {
            FlixQuestSourceResolver(read = { request, _ -> calls++; response(request, "") }, baseUrl = "http://127.0.0.1").resolve(movie)
            fail("Unsafe API host accepted")
        } catch (_: AlternateSourceException) { }
        assertEquals(0, calls)
    }

    @Test fun mismatchedMovieOrEpisodeIdentityStopsBeforeManifestFetch() = runBlocking {
        for (data in listOf(result(target = movie.copy(tmdbId = 999)), result(target = episode.copy(episode = 15)), result(provider = "other", target = episode))) {
            var probes = 0
            try {
                FlixQuestSourceResolver(read = { request, _ -> response(request, when {
                    request.url.endsWith("providers") -> catalog("movy")
                    request.url.contains("stream-") -> data
                    else -> { probes++; media }
                }) }, baseUrl = base).resolve(if (data.contains("\"type\":\"movie\"")) movie else episode)
                fail("Mismatched identity accepted")
            } catch (failure: AlternateSourceException) { assertEquals(AlternateSourceFailure.IDENTITY, failure.kind) }
            assertEquals(0, probes)
        }
    }

    @Test fun blockedChallengeAndProtectedResponsesAreTerminalAndDoNotLeakDetails() = runBlocking {
        for ((code, body, expected) in listOf(
            Triple(403, "secret https://source.invalid/?token=private", AlternateSourceFailure.AUTHORIZATION),
            Triple(429, "secret", AlternateSourceFailure.RATE_LIMIT),
            Triple(200, "<title>Just a moment</title><div>verify you are human</div>", AlternateSourceFailure.CHALLENGE))) {
            try {
                FlixQuestSourceResolver(read = { request, _ ->
                    if (request.url.endsWith("providers")) response(request, catalog("movy")) else response(request, body, code)
                }, baseUrl = base).resolve(movie)
                fail("Terminal response accepted")
            } catch (failure: AlternateSourceException) {
                assertEquals(expected, failure.kind)
                assertFalse(failure.message.orEmpty().contains("secret"))
                assertFalse(failure.message.orEmpty().contains("https://"))
            }
        }
        try {
            FlixQuestSourceResolver(read = { request, _ -> response(request, when {
                request.url.endsWith("providers") -> catalog("movy")
                request.url.contains("stream-movie") -> result()
                else -> "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES\n"
            }) }, baseUrl = base).resolve(movie.copy(flixQuestProviderId = "movy"))
            fail("Protected media accepted")
        } catch (failure: AlternateSourceException) { assertEquals(AlternateSourceFailure.PROTECTED_MEDIA, failure.kind) }
    }

    @Test fun failedOrMalformedProviderAllowsWorkingSiblingButTransportMessagesStayPrivate() = runBlocking {
        val streams = FlixQuestSourceResolver(read = { request, _ -> response(request, when {
            request.url.endsWith("providers") -> catalog("movy", "cinejoy")
            request.url.contains("provider=movy") -> "not json"
            request.url.contains("provider=cinejoy") -> result("cinejoy")
            else -> media
        }) }, baseUrl = base).resolve(movie)
        assertTrue(streams.single().id.startsWith("flixquest:cinejoy:"))
        for (error in listOf(IllegalStateException("https://private.invalid/?token=secret"), AlternateSourceException("https://private.invalid/?token=secret"))) {
            try {
                FlixQuestSourceResolver(read = { _, _ -> throw error }, baseUrl = base).resolve(movie)
                fail("Broken transport accepted")
            } catch (failure: AlternateSourceException) { assertFalse(failure.message.orEmpty().contains("secret")) }
        }
    }
}
