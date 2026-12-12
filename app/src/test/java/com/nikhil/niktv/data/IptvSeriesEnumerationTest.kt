package com.nikhil.niktv.data

import android.app.Application
import com.nikhil.niktv.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class IptvSeriesEnumerationTest {
    private val series = MediaItem("show", "Fixture show", null, null, portalCategoryId = "original-category")

    @Test fun drainsPaginatedSeasonRootsAndEveryEpisodePageInAscendingOrder() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request ->
            val season = request.url.queryParameter("season_id")
            val page = request.url.queryParameter("p")
            200 to when {
                season == "0" && page == "1" -> """{"js":{"data":[{"id":"second","is_season":true,"season_number":2}],"max_page":2}}"""
                season == "0" -> """{"js":{"data":[{"id":"first","is_season":true,"season_number":1}],"max_page":2}}"""
                else -> """{"js":{"data":[{"id":"$season-$page","is_episode":true,"episode_number":$page,"cmd":"/media/file_$season-$page.mpg"}],"max_page":2}}"""
            }
        }
        val client = fixture.client()
        try {
            val episodes = client.allSeriesEpisodes(fixture.session, series)
            assertEquals(listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2), episodes.map { it.seasonNumber to it.episodeNumber })
            assertEquals(6, fixture.requests.size)
            assertEquals(setOf("first", "second"), episodes.map { it.portalSeasonId }.toSet())
            assertTrue(episodes.all { it.portalCategoryId == "original-category" })
        } finally { client.close() }
    }

    @Test fun mixedDirectPagesKeepSeasonsThatFirstAppearOnLaterPages() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request ->
            val page = request.url.queryParameter("p")!!.toInt()
            val season = listOf(2, 1, 3)[page - 1]
            200 to """{"js":{"data":[{"id":"file$season","is_episode":true,"season_number":$season,"episode_number":1,"cmd":"cmd-$season"}],"max_page":3}}"""
        }
        val client = fixture.client()
        try {
            val episodes = client.allSeriesEpisodes(fixture.session, series)
            assertEquals(listOf(1, 2, 3), episodes.map { it.seasonNumber })
            assertEquals(3, fixture.requests.size)
        } finally { client.close() }
    }

    @Test fun rootCanContainBothDirectEpisodesAndUnflaggedSeasonReferences() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request -> 200 to if (request.url.queryParameter("season_id") == "0")
            """{"js":{"data":[{"id":"direct","is_episode":true,"season":1,"episode_number":1,"cmd":"direct-command"},{"id":"later","season_number":2,"name":"Season 2"}],"max_page":1}}"""
            else """{"js":{"data":[{"id":"later-file","is_episode":true,"episode_number":1}],"max_page":1}}""" }
        val client = fixture.client()
        try {
            assertEquals(listOf(1, 2), client.allSeriesEpisodes(fixture.session, series).map { it.seasonNumber })
            assertEquals(2, fixture.requests.size)
        } finally { client.close() }
    }

    @Test fun vodContainerRetainsRootCategoryAndSeasonFallbacksAcrossRootPages() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request ->
            val season = request.url.queryParameter("season_id")
            200 to if (season.isNullOrBlank()) {
                val id = if (request.url.queryParameter("p") == "1") "alpha" else "beta"
                """{"js":{"data":[{"id":"$id","is_season":true}],"max_page":2}}"""
            } else """{"js":{"data":[{"id":"file-$season","is_episode":true,"episode_number":1}],"max_page":1}}"""
        }
        val client = fixture.client()
        try {
            val episodes = client.allSeriesEpisodes(fixture.session, series.copy(vodSeriesContainer = true))
            assertEquals(listOf(1, 2), episodes.map { it.seasonNumber })
            assertEquals(listOf("alpha", "beta"), episodes.map { it.portalSeasonId })
            assertEquals(listOf("original-category", "original-category"), fixture.requests.take(2).map { it.url.queryParameter("category") })
        } finally { client.close() }
    }

    @Test fun repeatedOrEmptyAdvertisedPagesNeverBecomeACompleteManifest() = runBlocking {
        for (empty in listOf(false, true)) {
            val fixture = IptvSeriesDownloadFixture { request ->
                val row = if (empty && request.url.queryParameter("p") == "2") "" else
                    """{"id":"same","is_episode":true,"season":1,"episode_number":1,"cmd":"private-command"}"""
                200 to """{"js":{"data":[$row],"max_page":2}}"""
            }
            val client = fixture.client()
            try {
                val failure = runCatching { client.allSeriesEpisodes(fixture.session, series) }.exceptionOrNull()
                assertNotNull(failure)
                assertTrue(failure!!.message.orEmpty(), failure.message.orEmpty().contains(if (empty) "incomplete" else "repeated"))
                assertEquals(2, fixture.requests.size)
            } finally { client.close() }
        }
    }

    @Test fun firstPageTotalsSurviveLaterPagesThatOmitPaginationMetadata() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request ->
            val page = request.url.queryParameter("p")!!.toInt()
            val numbers = if (page == 1) listOf(1, 2) else listOf(3)
            val rows = numbers.joinToString(",") { """{"id":"f$it","is_episode":true,"season":1,"episode_number":$it}""" }
            val total = if (page == 1) ""","total_items":3""" else ""
            200 to """{"js":{"data":[$rows]$total}}"""
        }
        val client = fixture.client()
        try {
            assertEquals(listOf(1, 2, 3), client.allSeriesEpisodes(fixture.session, series).map { it.episodeNumber })
            assertEquals(2, fixture.requests.size)
        } finally { client.close() }
    }

    @Test fun paginationWithoutMetadataEndsOnlyAtAnEmptyPageAndCancellationStopsBeforeNextRequest() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request -> 200 to if (request.url.queryParameter("p") == "1")
            """{"js":{"data":[{"id":"first","is_episode":true,"season":1,"episode_number":1,"cmd":"command"}]}}"""
            else """{"js":{"data":[]}}""" }
        val client = fixture.client()
        try {
            assertEquals(1, client.allSeriesEpisodes(fixture.session, series).size)
            assertEquals(2, fixture.requests.size)
            var pages = 0
            val failure = runCatching { client.allSeriesEpisodes(fixture.session, series) {
                if (++pages == 2) throw CancellationException("paused")
            } }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertEquals(3, fixture.requests.size)
        } finally { client.close() }
    }

    @Test fun xtreamNestedSeasonsAreFetchedOnceAndLaterSeasonRefreshRetainsExtension() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { 200 to """{"episodes":{"2":[{"id":"two","episode_num":1,"container_extension":"mkv"}],"1":{"7":{"id":"one","episode_num":1,"container_extension":"ts"}}}}""" }
        val client = fixture.client()
        val session = fixture.session.copy(profile = fixture.profile.copy(portalType = PortalType.XTREAM,
            username = "user", password = "password"))
        try {
            val episodes = client.allSeriesEpisodes(session, series)
            assertEquals(listOf("one", "two"), episodes.map { it.id })
            assertEquals(listOf(1, 2), episodes.map { it.seasonNumber })
            assertEquals(listOf("ts", "mkv"), episodes.map { it.streamType })
            assertEquals(1, fixture.requests.size)
            val refreshed = client.refreshPlaybackItem(session, episodes.last().copy(command = null), CatalogType.SERIES, series)
            assertEquals("two", refreshed.id)
            assertTrue(xtreamPlaybackUrl(session.profile.copy(password = "new password"), refreshed.copy(command = null), CatalogType.SERIES)
                .endsWith("/user/new%20password/two.mkv"))
        } finally { client.close() }
    }

    @Test fun unnumberedProviderEpisodesStillEnterTheFullSeriesManifest() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { 200 to """{"js":{"data":[
            {"id":"known","is_episode":true,"episode_number":1},{"id":"special","name":"Bonus","is_episode":true}],"max_page":1}}""" }
        val client = fixture.client()
        try {
            val episodes = client.allSeriesEpisodes(fixture.session, series)
            assertEquals(setOf("known", "special"), episodes.map { it.portalEpisodeId }.toSet())
            assertNull(episodes.single { it.id == "special" }.episodeNumber)
        } finally { client.close() }
    }
}
