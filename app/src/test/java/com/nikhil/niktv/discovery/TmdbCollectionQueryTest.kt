package com.nikhil.niktv.discovery

import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class TmdbCollectionQueryTest {
    private val today = "2026-12-04"
    @Test fun everyDiscoverPageRetainsItsScopeAndAppliedOptions() {
        for (series in listOf(false, true)) for (sort in TmdbBrowseSort.entries) {
            val scopes = listOf(TmdbCollectionSpec(series, genre = if (series) 10759 else 28, market = GenreMarket.BOLLYWOOD),
                TmdbCollectionSpec(series, provider = 8, region = "CA"))
            for (spec in scopes) {
                val options = TmdbBrowseOptions(sort, TmdbBrowsePeriod.Y2010, 7)
                val first = spec.request(1, options, today)
                val second = spec.request(2, options, today)
                assertEquals(if (series) "/discover/tv" else "/discover/movie", first.first)
                assertEquals(first.second - "page", second.second - "page")
                assertEquals("2", second.second["page"])
                val date = if (series) "first_air_date" else "primary_release_date"
                assertEquals("2010-01-01", first.second["$date.gte"])
                assertEquals("2019-12-31", first.second["$date.lte"])
                assertEquals("7.0", first.second["vote_average.gte"])
                assertEquals("false", first.second["include_adult"])
                if (spec.provider != null) {
                    assertEquals("8", first.second["with_watch_providers"])
                    assertEquals("CA", first.second["watch_region"])
                } else {
                    assertEquals(spec.genre.toString(), first.second["with_genres"])
                    assertEquals("hi", first.second["with_original_language"])
                    assertEquals("IN", first.second["with_origin_country"])
                }
            }
        }
    }
    @Test fun releaseCutoffAndRegionalConstraintsCannotBeWidened() {
        val spec = TmdbCollectionSpec(false, section = TmdbHomeSection.BOLLYWOOD_TOP_RATED_MOVIES)
        val query = spec.request(1, TmdbBrowseOptions(period = TmdbBrowsePeriod.Y2020, language = "en"), today).second
        assertEquals(today, query["primary_release_date.lte"])
        assertEquals("hi", query["with_original_language"])
        assertEquals("100", query["vote_count.gte"])
        assertEquals("vote_average.desc", query["sort_by"])
    }
    @Test fun ratingSortRequiresVotesAndLanguageFilterStaysAcrossPages() {
        val spec = TmdbCollectionSpec(true, provider = 8)
        val query = spec.request(3, TmdbBrowseOptions(sort = TmdbBrowseSort.RATING_HIGH, language = "ur"), today).second
        assertEquals("100", query["vote_count.gte"])
        assertEquals("ur", query["with_original_language"])
        assertEquals("vote_average.desc", query["sort_by"])
    }
    @Test fun trendingDoesNotSilentlyTurnIntoDiscover() {
        val spec = TmdbCollectionSpec(false, section = TmdbHomeSection.TRENDING_MOVIES)
        assertTrue(spec.localOnly)
        val options = TmdbBrowseOptions(sort = TmdbBrowseSort.TITLE, minimumRating = 8)
        assertEquals(spec.request(2, TmdbBrowseOptions(), today), spec.request(2, options, today))
        assertEquals("/trending/movie/day", spec.request(2, options, today).first)
    }
    @Test fun finiteListsFilterAndSortWithoutMixingMediaTypesOrUnreleasedContent() {
        val cards = listOf(
            DiscoveryCard(1, false, "Zulu", date = "2001-01-01", rating = 9.0, originalLanguage = "en"),
            DiscoveryCard(2, true, "Alpha", date = "2024-01-01", rating = 8.0, originalLanguage = "hi"),
            DiscoveryCard(3, false, "Future", date = "2027-01-01", rating = 10.0),
            DiscoveryCard(4, false, "Adult", date = "2024-01-01", adult = true))
        assertEquals(listOf(2, 1), cards.browse(TmdbBrowseOptions(sort = TmdbBrowseSort.TITLE), today).map { it.id })
        assertEquals(listOf(2), cards.browse(TmdbBrowseOptions(period = TmdbBrowsePeriod.RECENT, minimumRating = 8,
            language = "hi", type = TmdbBrowseType.SERIES), today).map { it.id })
        assertEquals(listOf(1), cards.browse(TmdbBrowseOptions(type = TmdbBrowseType.MOVIES), today).map { it.id })
    }
    @Test fun equalSortValuesUseStableIdentityAndUnknownRatingsComeLast() {
        val cards = listOf(DiscoveryCard(2, false, "B", date = "2020-01-01"),
            DiscoveryCard(3, false, "C", date = "2020-01-01", rating = 8.0),
            DiscoveryCard(1, false, "A", date = "2020-01-01", rating = 8.0))
        assertEquals(listOf(1, 3, 2), cards.browse(TmdbBrowseOptions(sort = TmdbBrowseSort.RATING_LOW), today).map { it.id })
    }
    @Test fun originalTitleOrderingAndCreditLanguageSurviveTranslation() {
        val cards = listOf(DiscoveryCard(1, false, "Alpha displayed", date = "2020-01-01", originalTitle = "Zulu original"),
            DiscoveryCard(2, false, "Zulu displayed", date = "2020-01-01", originalTitle = "Alpha original"))
        assertEquals(listOf(2, 1), cards.browse(TmdbBrowseOptions(sort = TmdbBrowseSort.TITLE), today).map { it.id })
        val root = kotlinx.serialization.json.Json.parseToJsonElement("""{"cast":[{"id":3,"media_type":"movie","title":"Displayed","original_title":"Original","original_language":"hi","release_date":"2020-01-01"}]}""")
            as kotlinx.serialization.json.JsonObject
        val credit = discoveryActorCredits(root, today).single()
        assertEquals("Original", credit.originalTitle)
        assertEquals(listOf(credit), listOf(credit).browse(TmdbBrowseOptions(language = "hi"), today))
    }
    @Test fun invalidPageAndInvalidOptionsAreRejected() {
        val spec = TmdbCollectionSpec(false, provider = 8)
        for (page in listOf(0, 501)) assertThrows(IllegalArgumentException::class.java) { spec.request(page, TmdbBrowseOptions(), today) }
        assertThrows(IllegalArgumentException::class.java) { TmdbBrowseOptions(minimumRating = 11) }
        assertThrows(IllegalArgumentException::class.java) { TmdbBrowseOptions(language = "bad-query") }
    }
}
