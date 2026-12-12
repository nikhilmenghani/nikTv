package com.nikhil.niktv.ui

import com.nikhil.niktv.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class XtreamContentProjectionTest {
    @Test fun savedChannelSubcategoriesCoverSearchHistoryAndQueuesWithoutChangingOtherMediaOrMetadata() {
        val category = Category("live-1", "ENGLISH | NEWS", CatalogType.LIVE_TV)
        val news = MediaItem("cnn", "CNN", null, null, portalCategoryId = category.id, searchResultType = SearchContentType.LIVE_TV)
        val movie = MediaItem("hbo", "HBO", null, null, portalCategoryId = category.id, searchResultType = SearchContentType.LIVE_TV)
        val source = NikTvState(savedProfile = portal, selectedType = CatalogType.LIVE_TV,
            categories = listOf(category), rawCategoriesByType = mapOf(CatalogType.LIVE_TV to listOf(category)),
            liveChannelExclusionsConnection = portal.cacheKey(),
            liveChannelExclusions = mapOf(LiveChannelSubcategories.languageScope("English") to setOf("NEWS")),
            items = listOf(news, movie), searchResults = listOf(news, movie), fullSearchItems = listOf(news, movie),
            searchType = SearchContentType.ALL,
            favorites = listOf(news, movie).map { FavoriteItem(FavoriteKind.CHANNEL, it, profileKey = portal.cacheKey()) },
            recentlyPlayed = listOf(news, movie).map { RecentItem(FavoriteKind.CHANNEL, it, profileKey = portal.cacheKey()) },
            nowPlaying = PlayingMedia(movie, "https://fixture.invalid/live", CatalogType.LIVE_TV, episodeQueue = listOf(news, movie)))
        val projection = XtreamContentProjection()
        val result = projection.project(source)
        assertEquals(listOf(movie), result.items)
        assertEquals(listOf(movie), result.searchResults)
        assertEquals(listOf(movie), result.fullSearchItems)
        assertEquals(listOf(movie), result.nowPlaying!!.episodeQueue)
        assertEquals(listOf(movie), result.favorites.map { it.media })
        assertEquals(listOf(movie), result.recentlyPlayed.map { it.media })
        assertEquals(listOf(category), result.rawCategoriesByType[CatalogType.LIVE_TV])
        assertEquals(2, source.items.size)
        assertTrue(XtreamContentGate(source).allows(news, CatalogType.MOVIES))
        assertEquals(2, projection.project(source.copy(liveChannelExclusions = emptyMap())).items.size)
        val other = source.copy(savedProfile = portal.copy(name = "Other", portalUrl = "https://other.invalid"))
        assertEquals(2, projection.project(other).items.size)
        val everything = source.copy(liveChannelExclusions = mapOf("category:live-1" to LiveChannelSubcategory.entries.map { it.name }.toSet()))
        val hidden = projection.project(everything)
        assertTrue(hidden.categories.isEmpty())
        assertEquals("Settings must retain the category so it can be enabled again", listOf(category), hidden.rawCategoriesByType[CatalogType.LIVE_TV])
    }

    private val portal = PortalProfile("Connection", "http://test.invalid", "", portalType = PortalType.XTREAM)
    private val english = Category("1", "ENGLISH | MOVIES", CatalogType.MOVIES)
    private val arabic = Category("2", "ARABIC | MOVIES", CatalogType.MOVIES)
    private val allowed = MediaItem("a", "Allowed", null, null, portalCategoryId = "1")
    private val hidden = MediaItem("b", "Hidden", null, null, portalCategoryId = "2")

    @Test fun searchUsesThisConnectionsEnabledCategoriesPerTypeBeforeMergingCachedDuplicates() {
        for (provider in PortalType.entries) {
            val connection = portal.copy(portalType = provider)
            val profile = connection.cacheKey()
            val movie = allowed.copy(searchResultType = SearchContentType.MOVIES)
            val unknown = movie.copy(portalCategoryId = "*")
            val disabled = movie.copy(portalCategoryId = "disabled")
            val series = movie.copy(searchResultType = SearchContentType.SERIES, portalCategoryId = "shows")
            val hiddenSeries = series.copy(portalCategoryId = movie.portalCategoryId)
            val live = movie.copy(searchResultType = SearchContentType.LIVE_TV, portalCategoryId = null)
            val rows = listOf(unknown, disabled, movie, series, hiddenSeries, live)
            val raw = NikTvState(savedProfile = connection, hideSensitiveIptv = false, searchResults = rows,
                fullSearchItems = rows, categoryFilters = mapOf("$profile|MOVIES" to listOf("1"), "$profile|SERIES" to listOf("shows")))
            val projection = XtreamContentProjection()
            val result = projection.project(raw)
            assertEquals(listOf(movie, series, live), result.searchResults)
            assertEquals(result.searchResults, result.fullSearchItems)
            assertSame(rows, raw.searchResults)
            val reconfigured = raw.copy(categoryFilters = mapOf("$profile|MOVIES" to emptyList()))
            assertEquals(listOf(series, hiddenSeries, live), projection.project(reconfigured).searchResults)
            assertEquals(rows, projection.project(raw.copy(categoryFilters = mapOf("other|MOVIES" to emptyList()))).searchResults)

            val cache = SearchResultCache(profile, SearchContentType.MOVIES, "film", "*", 1, false,
                listOf(unknown, disabled), cachedAtMillis = 2)
            val scoped = cache.copy(categoryId = "1", items = listOf(unknown), cachedAtMillis = 1)
            val gate = XtreamContentGate(raw)
            assertEquals(listOf(movie), listOf(cache, scoped).cachedSearchItems(profile, SearchContentType.MOVIES, "*") {
                gate.allowsSearch(it, SearchContentType.MOVIES)
            })
        }
    }

    @Test fun categoriesFirstLoadedBySearchStillEnforceParentalRestrictions() {
        val restricted = Category("1", "Restricted", CatalogType.MOVIES, isAdult = true)
        val raw = NikTvState(savedProfile = portal, selectedType = CatalogType.MOVIES, hideSensitiveIptv = true,
            searchType = SearchContentType.MOVIES, searchResults = listOf(allowed), searchCategories = listOf(english))
        val projection = XtreamContentProjection()
        assertEquals(listOf(allowed), projection.project(raw).searchResults)
        assertTrue(projection.project(raw.copy(searchCategories = listOf(restricted))).searchResults.isEmpty())
    }

    private fun snapshot() = NikTvState(savedProfile = portal, selectedType = CatalogType.MOVIES,
        xtreamContentPolicy = XtreamContentPolicy(enabled = true), categories = listOf(english, arabic),
        rawCategoriesByType = mapOf(CatalogType.MOVIES to listOf(english, arabic)),
        items = listOf(allowed, hidden), searchResults = listOf(allowed, hidden), searchType = SearchContentType.MOVIES,
        favorites = listOf(allowed, hidden).map { FavoriteItem(FavoriteKind.MOVIE, it, profileKey = portal.cacheKey()) },
        recentlyPlayed = listOf(allowed, hidden).map { RecentItem(FavoriteKind.MOVIE, it, profileKey = portal.cacheKey()) },
        nowPlaying = PlayingMedia(allowed, "http://test.invalid/movie", CatalogType.MOVIES, episodeQueue = listOf(allowed, hidden)))
    @Test fun allExposedProviderSurfacesUseSamePolicyAndRawStateIsUntouched() {
        val raw = snapshot()
        val result = XtreamContentProjection().project(raw)
        assertEquals(listOf(allowed), result.items)
        assertEquals(listOf(allowed), result.searchResults)
        assertEquals(listOf("a"), result.favorites.map { it.media.id })
        assertEquals(listOf("a"), result.recentlyPlayed.map { it.media.id })
        assertEquals(listOf(allowed), result.nowPlaying!!.episodeQueue)
        assertEquals(listOf(english), result.categories)
        assertEquals(2, raw.items.size)
    }
    @Test fun stalkerAndDisabledProfilesStayUnchanged() {
        val raw = snapshot()
        val stalker = raw.copy(savedProfile = portal.copy(portalType = PortalType.STALKER))
        assertSame(stalker, XtreamContentProjection().project(stalker))
        val disabled = raw.copy(xtreamContentPolicy = XtreamContentPolicy())
        assertSame(disabled, XtreamContentProjection().project(disabled))
    }
    @Test fun policyChangeRestoresItemsWithoutDestroyingSharedCache() {
        val source = MutableStateFlow(snapshot())
        val flow = ContentFilteredStateFlow(source)
        assertEquals(1, flow.value.items.size)
        source.value = source.value.copy(xtreamContentPolicy = XtreamContentPolicy(enabled = true, languages = setOf("ar")))
        assertEquals(listOf(hidden), flow.value.items)
        assertEquals(2, source.value.items.size)
    }
    @Test fun sensitiveIptvCategoriesRequireProfileOptInForBothPortalTypes() {
        val explicit = Category("3", "Restricted", CatalogType.MOVIES, isAdult = true)
        val labeled = Category("4", "18+ Movies", CatalogType.MOVIES)
        val categories = listOf(english, explicit, labeled)
        val titles = listOf(allowed, hidden.copy(portalCategoryId = explicit.id),
            hidden.copy(id = "c", portalCategoryId = labeled.id),
            hidden.copy(id = "d", isAdult = true, portalCategoryId = english.id))
        PortalType.entries.forEach { type ->
            val source = MutableStateFlow(snapshot().copy(
                savedProfile = portal.copy(portalType = type), xtreamContentPolicy = XtreamContentPolicy(),
                hideSensitiveIptv = true, rawCategoriesByType = mapOf(CatalogType.MOVIES to categories),
                categories = categories, searchCategories = categories, searchResults = titles, items = titles
            ))
            val flow = ContentFilteredStateFlow(source)
            assertEquals(listOf(english), flow.value.categories)
            assertEquals(listOf(english), flow.value.searchCategories)
            assertEquals(listOf(allowed), flow.value.items)
            assertEquals(listOf(allowed), flow.value.searchResults)
            source.value = source.value.copy(hideSensitiveIptv = false)
            assertEquals(categories, flow.value.categories)
            assertEquals(titles, flow.value.searchResults)
            source.value = source.value.copy(hideSensitiveIptv = true)
            assertEquals(listOf(english), flow.value.rawCategoriesByType[CatalogType.MOVIES])
        }
    }
    @Test fun largeCatalogIsSharedUntilItsSourceOrPolicyChanges() {
        val projection = XtreamContentProjection()
        val all = (1..300).map { english.copy(id = it.toString()) }
        val cache = BrowseCatalogCache(portal.cacheKey(), CatalogType.MOVIES, 1, all,
            all.associate { it.id to listOf(allowed.copy(portalCategoryId = it.id), hidden.copy(isAdult = true)) })
        val raw = NikTvState(savedProfile = portal, hideSensitiveIptv = true, browseCache = cache,
            browseCachesByType = mapOf(cache.type to cache))
        val first = projection.project(raw)
        assertSame(first.browseCache, first.browseCachesByType[cache.type])
        assertTrue(first.browseCache!!.itemsByCategory.values.all { it.size == 1 })
        val second = projection.project(raw.copy(categoryFindGuideChecked = 100))
        assertSame(first.browseCache, second.browseCache)
        val updated = cache.copy(itemsByCategory = emptyMap())
        assertTrue(projection.project(raw.copy(browseCache = updated)).browseCache!!.itemsByCategory.isEmpty())
        assertEquals(2, projection.project(raw.copy(hideSensitiveIptv = false)).browseCache!!.itemsByCategory.getValue("1").size)
    }

    @Test fun progressOnlyUpdatesReuseFilteredListInstances() {
        val projection = XtreamContentProjection()
        val raw = snapshot()
        val first = projection.project(raw)
        val next = projection.project(raw.copy(playbackProgress = listOf(PlaybackProgress("k", 30, 100))))
        assertSame(first.items, next.items)
        assertSame(first.favorites, next.favorites)
    }
    @Test fun episodesInheritTheirSeriesPolicyInsteadOfMissingEpisodeCategory() {
        val series = allowed.copy(title = "Hindi series", portalCategoryId = "3")
        val episode = MediaItem("episode", "Episode 1", null, null)
        val raw = snapshot().copy(selectedType = CatalogType.SERIES, selectedSeries = series, items = listOf(episode),
            rawCategoriesByType = mapOf(CatalogType.SERIES to listOf(Category("3", "HINDI TV SERIES", CatalogType.SERIES))))
        assertEquals(listOf(episode), XtreamContentProjection().project(raw).items)
    }
}
