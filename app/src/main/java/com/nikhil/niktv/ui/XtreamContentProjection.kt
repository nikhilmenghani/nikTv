package com.nikhil.niktv.ui

import com.nikhil.niktv.data.ProfilePortalAccess
import com.nikhil.niktv.data.adultContentLabel
import com.nikhil.niktv.data.isSensitiveIptvCategory
import com.nikhil.niktv.model.*
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import java.util.IdentityHashMap

/** Preserve synchronous StateFlow.value, including existing navigation callers and tests. */
@OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
internal class ContentFilteredStateFlow(private val source: StateFlow<NikTvState>) : StateFlow<NikTvState> {
    private val projection = XtreamContentProjection()
    override val value get() = projection.project(source.value)
    override val replayCache get() = listOf(value)
    override suspend fun collect(collector: FlowCollector<NikTvState>): Nothing {
        source.map(projection::project).distinctUntilChanged().flowOn(Dispatchers.Default).collect(collector)
        error("State flow collection completed")
    }
}

/** Raw catalogue caches remain complete and reusable by other viewers. Only the exposed view is filtered. */
internal class XtreamContentProjection {
    private var previous: NikTvState? = null
    private var projected: NikTvState? = null
    private data class Identity(val connection: String, val policy: XtreamContentPolicy,
        val sensitive: Boolean, val tabs: Set<String>, val excluded: Map<String, Set<String>>)
    private var identity: Identity? = null
    private var cachedGate: XtreamContentGate? = null
    private var browse = IdentityHashMap<BrowseCatalogCache, BrowseCatalogCache>()
    private val lists = IdentityHashMap<List<*>, MutableMap<String, List<*>>>()
    @Synchronized fun project(state: NikTvState): NikTvState {
        if (state === previous) return projected ?: state
        val profile = state.session?.profile ?: state.savedProfile ?: return state
        val exclusions = state.liveChannelExclusions.takeIf { state.liveChannelExclusionsConnection == profile.cacheKey() }.orEmpty()
        val searchOnly = state.blockedTabs.isEmpty() && !state.hideSensitiveIptv && exclusions.isEmpty() && (profile.portalType != PortalType.XTREAM || !state.xtreamContentPolicy.enabled)
        if (searchOnly && (state.searchResults.isEmpty() && state.fullSearchItems.isNullOrEmpty() ||
                state.categoryFilters.isEmpty() && state.searchCategoryId == "*")) return state
        val nextIdentity = Identity(profile.cacheKey(), state.xtreamContentPolicy, state.hideSensitiveIptv, state.blockedTabs, exclusions)
        if (nextIdentity != identity || state.categoryFilters !== previous?.categoryFilters ||
            state.contentPolicyCategories !== previous?.contentPolicyCategories ||
            state.selectedType != previous?.selectedType || state.rawCategoriesByType !== previous?.rawCategoriesByType ||
            state.categories !== previous?.categories || state.searchCategories !== previous?.searchCategories ||
            state.browseCachesByType.mapValues { it.value.categories } != previous?.browseCachesByType?.mapValues { it.value.categories }) {
            lists.clear(); browse.clear(); identity = nextIdentity; cachedGate = null
        }
        if (lists.size > 256) lists.clear()
        val gate = cachedGate?.takeIf { state.selectedType == previous?.selectedType } ?: XtreamContentGate(state).also { cachedGate = it }
        @Suppress("UNCHECKED_CAST")
        fun <T> filtered(items: List<T>, key: String, allow: (T) -> Boolean): List<T> {
            val cache = lists.getOrPut(items) { HashMap() }
            return cache.getOrPut(key) { items.filter(allow).let { if (it.size == items.size) items else it } } as List<T>
        }
        val search = filtered(state.searchResults, "search:${state.searchType}:${state.searchCategoryId}") {
            gate.allowsSearch(it, state.searchType, state.searchCategoryId)
        }
        val full = state.fullSearchItems?.let { rows -> filtered(rows, "full-search") {
            gate.allowsSearch(it, SearchContentType.ALL)
        } }
        if (searchOnly) {
            val result = if (search === state.searchResults && full === state.fullSearchItems) state
                else state.copy(searchResults = search, fullSearchItems = full)
            previous = state; projected = result
            return result
        }
        fun categories(items: List<Category>, applyVisibility: Boolean = true) = filtered(items, "categories:$applyVisibility") {
            if (applyVisibility) gate.allowsCategory(it) else gate.baseAllowsCategory(it)
        }
        fun media(items: List<MediaItem>, type: CatalogType, parent: MediaItem? = null, title: String? = null) =
            filtered(items, "${type.name}:${parent?.id}:$title") { gate.allows(parent ?: it, type, title) }
        // A progress or focus update often retains the same immutable catalogues.
        // Share the active category cache with its type entry and retain only this snapshot.
        val currentBrowse = IdentityHashMap<BrowseCatalogCache, BrowseCatalogCache>()
        fun cache(raw: BrowseCatalogCache): BrowseCatalogCache = currentBrowse.getOrPut(raw) {
            browse[raw] ?: run {
                val titles = raw.categories.associate { it.id to it.title }
                raw.copy(categories = categories(raw.categories, applyVisibility = false),
                    itemsByCategory = raw.itemsByCategory.mapValues { (id, items) ->
                        media(items, raw.type, title = titles[id])
                    })
            }
        }
        fun kind(kind: FavoriteKind) = when (kind) {
            FavoriteKind.CHANNEL -> CatalogType.LIVE_TV
            FavoriteKind.MOVIE -> CatalogType.MOVIES
            else -> CatalogType.SERIES
        }
        val playing = state.nowPlaying?.takeUnless { it.catalogType.title in state.blockedTabs }
        val filteredPlaying = playing?.let {
            val queue = media(it.episodeQueue, it.catalogType, it.series)
            if (queue.size == it.episodeQueue.size) it else {
                val index = queue.indexOfFirst { queued -> queued.id == it.media.id }
                val wrap = it.catalogType == CatalogType.LIVE_TV && queue.size > 1
                it.copy(episodeQueue = queue,
                    previousEpisode = if (index < 0) null else queue.getOrNull(index - 1) ?: queue.lastOrNull().takeIf { wrap },
                    nextEpisode = if (index < 0) null else queue.getOrNull(index + 1) ?: queue.firstOrNull().takeIf { wrap })
            }
        }
        val result = state.copy(
            favoritesOpen = state.favoritesOpen && "My List" !in state.blockedTabs,
            tmdbSectionsBySurface = state.tmdbSectionsBySurface.mapValues { (_, sections) ->
                sections.filter { (if (it.series) "Series" else "Movies") !in state.blockedTabs }
            },
            contentPolicyCategories = state.browseCachesByType.mapValues { it.value.categories } + state.rawCategoriesByType,
            categories = categories(state.categories),
            rawCategoriesByType = state.rawCategoriesByType.mapValues { categories(it.value, applyVisibility = false) },
            selectedCategory = state.selectedCategory?.takeIf(gate::allowsCategory),
            modernIptvCategory = state.modernIptvCategory?.takeIf(gate::allowsCategory),
            selectedSeries = state.selectedSeries?.takeIf { gate.allows(it, CatalogType.SERIES) },
            providerMovieDetails = state.providerMovieDetails?.takeIf { gate.allows(it.item, CatalogType.MOVIES) }
                ?.let { it.copy(queue = media(it.queue, CatalogType.MOVIES)) },
            items = media(state.items, state.selectedType, state.selectedSeries),
            fullSearchItems = full,
            searchResults = search,
            searchCategories = categories(state.searchCategories),
            favorites = filtered(state.favorites, "favorites") { it.combination?.panes?.any { pane -> pane.type.title in state.blockedTabs } != true && gate.allows(it.series ?: it.media, kind(it.kind), it.categoryTitle) },
            recentlyPlayed = filtered(state.recentlyPlayed, "recent") { gate.allows(it.series ?: it.media, kind(it.kind), it.categoryTitle) },
            watchedSeries = filtered(state.watchedSeries, "watched") { gate.allows(it.series, CatalogType.SERIES, it.categoryTitle) },
            offlineDownloads = filtered(state.offlineDownloads, "offline") { entry ->
                gate.allows(entry.series ?: entry.media, entry.catalogType) },
            movieMatchCandidates = media(state.movieMatchCandidates, CatalogType.MOVIES),
            seriesMatchCandidates = media(state.seriesMatchCandidates, CatalogType.SERIES),
            historyRecommendations = state.historyRecommendations.map { row -> row.copy(
                movies = row.movies.filter { gate.allows(it.asMediaItem(), CatalogType.MOVIES, "Movies") },
                series = row.series.filter { gate.allows(it.asMediaItem(), CatalogType.SERIES, "Series") })
            }.filter { it.movies.isNotEmpty() || it.series.isNotEmpty() },
            trendingMovies = filtered(state.trendingMovies, "trending-movies") { gate.allows(it.iptv ?: it.tmdb.asMediaItem(), CatalogType.MOVIES, "Movies") },
            trendingSeries = filtered(state.trendingSeries, "trending-series") { gate.allows(it.iptv ?: it.tmdb.asMediaItem(), CatalogType.SERIES, "Series") },
            thrillerMovies = filtered(state.thrillerMovies, "thrillers") { gate.allows(it.iptv ?: it.tmdb.asMediaItem(), CatalogType.MOVIES, "Movies") },
            tmdbHomeMovieRows = state.tmdbHomeMovieRows.mapValues { (_, rows) -> filtered(rows, "home-movies") { gate.allows(it.iptv ?: it.tmdb.asMediaItem(), CatalogType.MOVIES, "Movies") } },
            tmdbHomeSeriesRows = state.tmdbHomeSeriesRows.mapValues { (_, rows) -> filtered(rows, "home-series") { gate.allows(it.iptv ?: it.tmdb.asMediaItem(), CatalogType.SERIES, "Series") } },
            modernTmdbMovies = filtered(state.modernTmdbMovies, "modern-movies") { gate.allows(it.iptv ?: it.tmdb.asMediaItem(), CatalogType.MOVIES, "Movies") },
            modernTmdbSeries = filtered(state.modernTmdbSeries, "modern-series") { gate.allows(it.iptv ?: it.tmdb.asMediaItem(), CatalogType.SERIES, "Series") },
            modernTmdbMovieMatches = state.modernTmdbMovieMatches.mapValues { media(it.value, CatalogType.MOVIES) },
            modernTmdbSeriesMatches = state.modernTmdbSeriesMatches.mapValues { media(it.value, CatalogType.SERIES) },
            browseCache = state.browseCache?.let(::cache),
            browseCachesByType = state.browseCachesByType.mapValues { cache(it.value) },
            nowPlaying = filteredPlaying
        )
        browse = currentBrowse
        previous = state; projected = result
        return result
    }
}

/** Shared by presentation, fresh provider results and final playback authorization. */
internal class XtreamContentGate(private val state: NikTvState) {
    private val profile = state.session?.profile ?: state.savedProfile
    private val filter = profile?.takeIf { it.portalType == PortalType.XTREAM && state.xtreamContentPolicy.enabled }
        ?.let { XtreamContentFilter(state.xtreamContentPolicy, ProfilePortalAccess.key(it)) }
    private val channelVisibility = state.liveChannelExclusions.takeIf {
        it.isNotEmpty() && state.liveChannelExclusionsConnection == profile?.cacheKey()
    }?.let { LiveChannelSubcategories.Visibility(it) }?.takeIf { it.active }
    private val searchSelections by lazy {
        val connection = profile?.cacheKey()
        CatalogType.entries.mapNotNull { type -> state.categoryFilters["$connection|${type.name}"]?.let { type to it.toSet() } }.toMap()
    }
    val active = state.blockedTabs.isNotEmpty() || filter != null || state.hideSensitiveIptv || channelVisibility != null
    // Public shelves and unfiltered portals often never consult provider categories.
    private val categories by lazy {
        buildMap<Pair<CatalogType, String>, Category> {
            state.searchCategories.forEach { put(it.type to it.id, it) }
            state.contentPolicyCategories.forEach { (type, cats) -> cats.forEach { put(type to it.id, it) } }
            state.browseCachesByType.forEach { (type, cache) -> cache.categories.forEach { put(type to it.id, it) } }
            state.rawCategoriesByType.forEach { (type, cats) -> cats.forEach { put(type to it.id, it) } }
            state.categories.forEach { put(it.type to it.id, it) }
        }
    }
    fun baseAllowsCategory(category: Category) = category.type.title !in state.blockedTabs &&
        (!state.hideSensitiveIptv || !category.isSensitiveIptvCategory()) && filter?.allowsCategory(category) != false
    fun allowsCategory(category: Category): Boolean {
        if (!baseAllowsCategory(category)) return false
        if (category.type != CatalogType.LIVE_TV || channelVisibility == null) return true
        val members = if (category.sourceCategoryIds.isEmpty()) listOf(category) else
            category.sourceCategoryIds.mapNotNull { categories[CatalogType.LIVE_TV to it] }.ifEmpty { listOf(category) }
        return members.any { source -> LiveChannelSubcategory.entries.any { !channelVisibility.hidden(it, source, category) } }
    }
    fun allowsSearch(item: MediaItem, fallback: SearchContentType, categoryId: String = "*"): Boolean {
        val type = when (item.searchResultType ?: fallback) {
            SearchContentType.LIVE_TV -> CatalogType.LIVE_TV
            SearchContentType.SERIES, SearchContentType.EPISODES -> CatalogType.SERIES
            SearchContentType.MOVIES -> CatalogType.MOVIES
            SearchContentType.ALL -> inferType(item)
        }
        val concrete = item.portalCategoryId?.takeUnless { it.isBlank() || it == "*" }
        if (categoryId != "*" && categoryId != concrete) return false
        val enabled = searchSelections[type]
        if (enabled != null && (concrete == null || concrete !in enabled)) return false
        return allows(item, type)
    }
    fun allows(item: MediaItem, type: CatalogType, categoryTitle: String? = null): Boolean {
        if (type.title in state.blockedTabs) return false
        if (!active) return true
        val category = item.portalCategoryId?.let { categories[type to it] }
            ?: categoryTitle?.let { Category(item.portalCategoryId.orEmpty(), it, type) }
        if (state.hideSensitiveIptv && !item.id.startsWith("tmdb-") &&
            (item.isAdult || category?.isSensitiveIptvCategory() == true || adultContentLabel(item.title))) return false
        if (type == CatalogType.LIVE_TV && channelVisibility != null && channelVisibility.hidden(
                LiveChannelSubcategories.classify(item, category), category,
                category ?: Category("", "", CatalogType.LIVE_TV))) return false
        return filter?.allows(item, type, category) != false
    }
    fun inferType(item: MediaItem): CatalogType = when {
        item.id.startsWith("tmdb-series:") || item.command?.contains("/series/") == true -> CatalogType.SERIES
        item.id.startsWith("tmdb-movie:") || item.command?.contains("/movie/") == true -> CatalogType.MOVIES
        item.command?.contains("/live/") == true -> CatalogType.LIVE_TV
        else -> state.selectedType
    }
}

internal fun DashboardSurface.tabLabel() = when (this) {
    DashboardSurface.HOME -> "Home"
    DashboardSurface.LIVE_TV -> "Live TV"
    DashboardSurface.MOVIES -> "Movies"
    DashboardSurface.SERIES -> "Series"
}
