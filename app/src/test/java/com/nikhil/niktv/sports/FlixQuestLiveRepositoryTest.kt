package com.nikhil.niktv.sports

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class FlixQuestLiveRepositoryTest {
    private val list = """#EXTM3U
#EXTINF:-1 tvg-id="news" tvg-logo="https://images.example.test/a.png" group-title="News" http-user-agent="Example player",Public News
https://media.example.test/live.m3u8
#EXTINF:-1 tvg-id="news",Duplicate
https://media.example.test/other.m3u8
#EXTINF:-1 tvg-id="bad",Invalid
file:///sdcard/private
#EXTINF:-1 tvg-id="ts",Transport stream
https://media.example.test/live.ts
"""
    @Test fun playlistKeepsIdsHeadersAndTsFormatAndSkipsInvalidDuplicates() {
        val rows = flixQuestGangaChannels(list)
        assertEquals(2, rows.size)
        assertEquals("Public News", rows.first().first.title)
        assertEquals("Example player", rows.first().second.headers["User-Agent"])
        assertEquals("hls", rows.first().second.playbackFormat)
        assertEquals("ts", rows.last().second.playbackFormat)
    }
    @Test fun ntvResolvesFreshStreamAndDoesNotListPhoenixRelay() = runBlocking {
        var resolutions = 0
        val requests = mutableListOf<String>()
        val repo = FlixQuestLiveRepository(SportsTransport { url, _ ->
            requests += url
            SportsResponse(url, if (url.endsWith("/channels"))
                """{"success":true,"channels":[{"id":"a/b","name":"Channel","server":"titan"},{"id":"skip","name":"Relay","server":"phoenix"}]}"""
            else { resolutions++; """{"stream":{"url":"https://media.example.test/live.m3u8?t=$resolutions","headers":{"Referer":"https://player.example.test/"}}}""" })
        }, playlist = { list }, baseUrl = "https://api.example.test")
        val channel = repo.channels(SportsCategory("abay", "Abay"), false).single()
        val first = repo.detail(channel.slug).streams.single()
        val second = repo.detail(channel.slug).streams.single()
        assertNotEquals(first.link, second.link)
        assertEquals("https://player.example.test/", first.headers["Referer"])
        assertTrue(requests.last().endsWith("/channels/a%2Fb/stream"))
    }
    @Test fun failedFeedsDoNotHideAvailableBundledChannels() = runBlocking {
        val repo = FlixQuestLiveRepository(SportsTransport { _, _ -> throw SportsException("Unavailable") }, playlist = { list })
        assertEquals(2, repo.channels().size)
    }
    @Test fun retainedGangaIdentityResolvesAfterNewRepositoryInstance() = runBlocking {
        val transport = SportsTransport { _, _ -> error("No network expected") }
        val original = FlixQuestLiveRepository(transport, playlist = { list }).channels(SportsCategory("ganga", "Ganga"), false).first()
        val restored = FlixQuestLiveRepository(transport, playlist = { list })
        assertEquals("https://media.example.test/live.m3u8", restored.detail(original.slug).streams.single().link)
    }
    @Test fun awashReturnsLocalPlayerInsteadOfScraperSignedMedia() = runBlocking {
        val repo = FlixQuestLiveRepository(SportsTransport { url, _ -> SportsResponse(url,
            if (url.endsWith("/channels")) """{"channels":[{"id":"51","name":"Channel"}]}"""
            else """{"embeds":[{"embedUrl":"https://embed.example.test/player","referer":"https://watch.example.test/"}]}""") }, playlist = { list })
        val channel = repo.channels(SportsCategory("awash", "Awash"), false).single()
        val streams = repo.detail(channel.slug).streams
        assertEquals(4, streams.first().type)
        assertEquals("https://embed.example.test/player", streams.first().link)
        assertTrue(streams.all { it.type == 4 })
    }
    @Test fun malformedOrUnrelatedChannelIdentityMakesNoNetworkRequest() = runBlocking {
        val repo = FlixQuestLiveRepository(SportsTransport { _, _ -> error("No network expected") }, playlist = { list })
        for (id in listOf("51", "other-channel", "fql-abay-!")) {
            try { repo.detail(id); fail("Invalid identity accepted") } catch (_: SportsException) { }
        }
    }
    @Test fun streamVariantsPreserveFormatKeysAndRejectInvalidUrlsAndHeaderInjection() {
        val rows = flixQuestLiveStreams(Json.parseToJsonElement("""{"streams":[
            {"url":"https://media.example.test/a.mpd","mediaType":"dash","clearKey":"kid:key","headers":{"Origin":"https://example.test","Cookie":"bad\r\nvalue","Host":"injected"}},
            {"url":"file:///bad"}]}""").jsonObject, "Abay")
        assertEquals(1, rows.size)
        assertEquals("dash", rows.single().playbackFormat)
        assertEquals("clearkey", rows.single().drmType)
        assertEquals(mapOf("Origin" to "https://example.test"), rows.single().headers)
    }
    @Test fun kaveriEnvelopeDecodesLikeTheClientAndPlainJsonPassesThrough() {
        val plain = """[{"channel":"fixture"}]"""
        assertEquals(plain, decodeFlixQuestKaveri(plain))
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(byteArrayOf(77,56,109,107,75,108,78,76,55,53,75,52,110,108,49,53), "AES"),
            IvParameterSpec(byteArrayOf(107,78,55,109,53,75,108,49,112,78,53,110,107,52,120,75)))
        val base = Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray()))
        val from = "aAbBcCdDeEfFgGhHiIjJkKlLmMnNoOpPqQrRsStTuUvVwWxXyYzZ"
        val to = "fFgGjJkKaApPbBmMoOzZeEnNcCdDrRqQtTvVuUxXhHiIwWyYlLsS"
        val encoded = base.map { ch -> from.indexOf(ch).let { if (it < 0) ch else to[it] } }.joinToString("")
        assertEquals(plain, decodeFlixQuestKaveri(encoded))
    }
    @Test fun kaveriChannelsAndScheduledEventsResolveTheOperatorsLinkFiles() = runBlocking {
        val date = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val event = kotlinx.serialization.json.buildJsonObject {
            put("event", kotlinx.serialization.json.JsonPrimitive("""{"date":"${date.dayOfMonth}/${date.monthValue}/${date.year}","time":"12:00:00","teamAName":"A","teamBName":"B","links":"event.txt","category":"Cricket"}"""))
        }
        val repo = FlixQuestLiveRepository(SportsTransport { url, _ -> SportsResponse(url, when {
            url.endsWith("/app.txt") -> """{"sports_slug":"sports.txt"}"""
            url.endsWith("/sports.txt") -> """[{"channel":"{\"name\":\"Sport\",\"links\":\"stream.txt\"}"}]"""
            url.endsWith("/events.txt") -> "[$event]"
            url.endsWith("/epg") -> """{"days":[]}"""
            else -> """[{"name":"HD","link":"https://media.example.test/live.mpd|user-agent=Example","scheme":0,"api":"kid:key"}]"""
        }) }, playlist = { list }, kaveriHost = "https://kaveri.example.test/")
        val channel = repo.channels(SportsCategory("kaveri", "Kaveri"), false).single()
        val stream = repo.detail(channel.slug).streams.single()
        assertEquals("clearkey", stream.drmType)
        assertEquals("Example", stream.headers["User-Agent"])
        val scheduled = repo.events().single()
        assertEquals("A vs B", scheduled.title)
        assertEquals(1, repo.detail(scheduled.slug).streams.size)
    }
    @Test fun awashEventsSharingOneChannelKeepUniqueStableKeysAndResolveAfterReload() = runBlocking {
        val first = """{"id":"event-a","title":"First event","startsAt":"2026-12-02T12:00:00Z","channels":[{"id":"00","name":"Shared channel"}]}"""
        val second = """{"id":"event-b","title":"Second event","startsAt":"2026-12-02T13:00:00Z","channels":[{"id":"00","name":"Shared channel"}]}"""
        val calls = mutableListOf<String>()
        var rows = "$first,$second,$first"
        val transport = SportsTransport { url, _ ->
            calls += url
            SportsResponse(url, when {
                url.contains("/epg") -> """{"days":[{"date":"2026-12-02","categories":[{"name":"Sports","events":[$rows]}]}]}"""
                url.endsWith("/embeds") -> """{"embeds":[{"embedUrl":"https://player.example.test/live"}]}"""
                else -> "[]"
            })
        }
        val repository = FlixQuestLiveRepository(transport, playlist = { list })
        val events = repository.events()
        assertEquals("Distinct events must survive; exact repeated rows are removed", 2, events.size)
        assertEquals(2, events.map { it.slug }.toSet().size)
        assertEquals(2, events.map { it.id }.toSet().size)
        rows = "$second,$first"
        assertEquals(events.associate { it.title to it.slug }, repository.events().associate { it.title to it.slug })
        val restored = FlixQuestLiveRepository(transport, playlist = { list })
        for (event in events) {
            val choices = restored.detail(event.slug).streams
            assertEquals("00", choices.last().link.toHttpUrlOrNull()!!.queryParameter("id"))
        }
        assertEquals(2, calls.count { it.endsWith("/dlhd/channels/00/embeds") })
    }

    @Test fun missingEventIdsStillDistinguishRepeatBroadcastsOfTheSameTitle() = runBlocking {
        val transport = SportsTransport { url, _ -> SportsResponse(url, if (url.contains("/epg"))
            """{"days":[{"date":"2026-12-02","categories":[{"name":"News","events":[
                {"title":"News","startsAt":"2026-12-02T12:00:00Z","channels":[{"id":"00"}]},
                {"title":"News","startsAt":"2026-12-02T13:00:00Z","channels":[{"id":"00"}]}]}]}]}""" else "[]") }
        val events = FlixQuestLiveRepository(transport, playlist = { list }).events()
        assertEquals(2, events.size)
        assertNotEquals(events[0].slug, events[1].slug)
    }

    @Test fun kaveriEventsReusingALinkFileKeepSeparateIdentities() = runBlocking {
        val date = "2/12/2026"
        val entries = listOf("12:00:00", "13:00:00").map { time -> kotlinx.serialization.json.buildJsonObject {
            put("event", kotlinx.serialization.json.JsonPrimitive("""{"date":"$date","time":"$time","eventName":"Repeat event","links":"shared.txt"}"""))
        } }
        val transport = SportsTransport { url, _ -> SportsResponse(url, when {
            url.endsWith("/events.txt") -> entries.joinToString(",", "[", "]")
            url.endsWith("/shared.txt") -> """[{"name":"HD","link":"https://media.example.test/live.m3u8"}]"""
            else -> """{"days":[]}"""
        }) }
        fun repository() = FlixQuestLiveRepository(transport, playlist = { list }, kaveriHost = "https://kaveri.example.test/",
            now = { java.time.Instant.parse("2026-12-02T00:00:00Z").toEpochMilli() })
        val events = repository().events()
        assertEquals(2, events.map { it.slug }.toSet().size)
        for (event in events) assertEquals(1, repository().detail(event.slug).streams.size)
    }
}
