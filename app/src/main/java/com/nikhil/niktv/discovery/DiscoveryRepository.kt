package com.nikhil.niktv.discovery

import android.content.Context
import com.nikhil.niktv.data.TmdbClient
import com.nikhil.niktv.model.TmdbHomeSection
import com.nikhil.niktv.model.regionalLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

/** No portal client is available here: speculative discovery cannot search/open provider streams. */
internal class DiscoveryRepository(context: Context, private val tmdb: TmdbClient = TmdbClient(), private val providerProfile: String? = null) : DiscoveryDataSource, WatchProvidersSource {
    private val cache = DiscoveryCache(java.io.File(context.applicationContext.cacheDir, "discovery_preview"))
    companion object { private val slots = Semaphore(2) }
    private val json = Json { ignoreUnknownKeys = true }
    val configured get() = tmdb.configured
    suspend fun genres(series: Boolean, refresh: Boolean = false): List<WatchProvider> =
        cached("genre-catalog-v1:$series", if (refresh) 0L else DiscoveryCache.DETAIL_TTL, ListSerializer(WatchProvider.serializer())) {
            val root = tmdb.discoveryJson("/genre/${if (series) "tv" else "movie"}/list")
            val order = listOf(35, 28, 18, 27, 10749, 12, 878, 53, 16, 80, 14, 9648, 99, 10751)
            root["genres"]?.jsonArray.orEmpty().mapNotNull { value ->
                val obj = value.jsonObject
                val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                obj.string("name")?.let { WatchProvider(id, it) }
            }.distinctBy { it.id }.sortedBy { order.indexOf(it.id).takeIf { index -> index >= 0 } ?: 100 + it.id }
        }
    suspend fun genreWallpaper(series: Boolean, genre: Int, market: GenreMarket?): String? =
        cached("genre-poster-v1:$series:$genre" + market.cacheSuffix(), 12 * 60 * 60_000L,
            kotlinx.serialization.serializer<String?>()) {
            val (path, query) = genreTitleRequest(series, genre, 1, wallpaper = true, market = market)
            genrePoster(tmdb.discoveryJson(path, query), genre)
        }
    suspend fun genreTitles(series: Boolean, genre: Int, page: Int, stale: (WatchProviderPage) -> Unit,
        refresh: Boolean, market: GenreMarket?): WatchProviderPage = cached("genre-titles-v1:$series:$genre:$page" + market.cacheSuffix(),
        if (refresh) 0L else DiscoveryCache.FEED_TTL, WatchProviderPage.serializer(), stale) {
            val (path, query) = genreTitleRequest(series, genre, page, market = market)
            val root = tmdb.discoveryJson(path, query)
            WatchProviderPage(cards(root, series), root["page"]?.jsonPrimitive?.intOrNull ?: page,
                (root["total_pages"]?.jsonPrimitive?.intOrNull ?: page).coerceAtMost(500))
        }
    private fun GenreMarket?.cacheSuffix() = this?.let { ":${it.name}" }.orEmpty()
    suspend fun collectionPage(spec: TmdbCollectionSpec, options: com.nikhil.niktv.model.TmdbBrowseOptions,
        page: Int, stale: (WatchProviderPage) -> Unit = {}, refresh: Boolean = false): WatchProviderPage {
        require(page in 1..500)
        if (!options.active || spec.localOnly) return when {
            spec.section != null -> feedPage(spec.section, page, stale, refresh)
            spec.genre != null -> genreTitles(spec.series, spec.genre, page, stale, refresh, spec.market)
            else -> titles(spec.region, spec.series, requireNotNull(spec.provider), page, stale, refresh)
        }
        val (path, query) = spec.request(page, options)
        val cacheKey = "filtered-collection-v1:${spec.key}:" + query.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
        fun safe(value: WatchProviderPage) = value.copy(cards = value.cards.filter {
            it.released() && (spec.fixedLanguage == null || it.originalLanguage == spec.fixedLanguage)
        })
        return cached(cacheKey, if (refresh) 0L else DiscoveryCache.FEED_TTL, WatchProviderPage.serializer(),
            { stale(safe(it)) }) {
            val root = tmdb.discoveryJson(path, query)
            WatchProviderPage(cards(root, spec.series), root["page"]?.jsonPrimitive?.intOrNull ?: page,
                (root["total_pages"]?.jsonPrimitive?.intOrNull ?: page).coerceIn(page, 500))
        }.let(::safe)
    }
    private suspend fun <T> cached(key: String, ttl: Long, serializer: kotlinx.serialization.KSerializer<T>,
        stale: (T) -> Unit = {}, load: suspend () -> T): T {
        return cache.load(key, ttl, serializer, stale) { slots.withPermit { load() } }
    }
    override suspend fun regions(): List<WatchRegion> = cached("watch-regions-v1", DiscoveryCache.DETAIL_TTL,
        ListSerializer(WatchRegion.serializer())) {
        tmdb.discoveryJson("/watch/providers/regions")["results"]?.jsonArray.orEmpty().mapNotNull {
            val o = it.jsonObject
            o.string("iso_3166_1")?.let { code -> WatchRegion(code, o.string("english_name") ?: code) }
        }.sortedBy { it.name }
    }
    override suspend fun providers(region: String, series: Boolean, refresh: Boolean): List<WatchProvider> =
        cached("watch-providers-v1:$region:$series", if (refresh) 0L else DiscoveryCache.DETAIL_TTL, ListSerializer(WatchProvider.serializer())) {
            val root = tmdb.discoveryJson("/watch/providers/${if (series) "tv" else "movie"}", mapOf("watch_region" to region))
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { parseWatchProviders(root) }
        }
    override suspend fun titles(region: String, series: Boolean, provider: Int, page: Int,
        stale: (WatchProviderPage) -> Unit, refresh: Boolean): WatchProviderPage =
        cached("watch-titles-v1:$region:$series:$provider:$page", if (refresh) 0L else DiscoveryCache.FEED_TTL, WatchProviderPage.serializer(), stale) {
            val (path, query) = watchProviderRequest(region, series, provider, page)
            val root = tmdb.discoveryJson(path, query)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                WatchProviderPage(cards(root, series), root["page"]?.jsonPrimitive?.intOrNull ?: page,
                    root["total_pages"]?.jsonPrimitive?.intOrNull ?: page)
            }
        }.let { it.copy(cards = it.cards.filter { card -> card.released() }) }
    override suspend fun feed(section: TmdbHomeSection, stale: (List<DiscoveryCard>) -> Unit): List<DiscoveryCard> =
        feedPage(section) { stale(it.cards) }.cards
    override suspend fun feedPage(section: TmdbHomeSection, stale: (DiscoveryFeedPage) -> Unit): DiscoveryFeedPage =
        cached("feed-v5:${section.name}", DiscoveryCache.FEED_TTL, DiscoveryFeedPage.serializer(),
            { stale(it.copy(cards = it.cards.filter { card -> card.released() })) }) {
            val (path, query) = discoveryFeedRequest(section)
            val firstRoot = tmdb.discoveryJson(path, query + ("page" to "1"))
            val first = cards(firstRoot, section.series).filter { it.originalLanguage == section.regionalLanguage }
            val totalPages = firstRoot["total_pages"]?.jsonPrimitive?.intOrNull ?: 1
            if (first.size >= 10 || totalPages <= 1) DiscoveryFeedPage(first, totalPages > 1)
            else {
                val secondRoot = tmdb.discoveryJson(path, query + ("page" to "2"))
                val merged = (first + cards(secondRoot, section.series).filter { it.originalLanguage == section.regionalLanguage }).distinctBy { it.key }
                DiscoveryFeedPage(merged.take(30), merged.size > 30 || (secondRoot["total_pages"]?.jsonPrimitive?.intOrNull ?: totalPages) > 2)
            }
        }.let { it.copy(cards = it.cards.filter { card -> card.released() }) }

    /** Full collections reuse the regional request and cache instead of exposing
     * a dead View all action for the compact landing-page preview. */
    suspend fun feedPage(section: TmdbHomeSection, page: Int, stale: (WatchProviderPage) -> Unit = {},
        refresh: Boolean = false): WatchProviderPage {
        require(page in 1..500)
        fun filtered(value: WatchProviderPage) = value.copy(cards = value.cards.filter {
            it.released() && it.originalLanguage == section.regionalLanguage
        })
        return cached("feed-collection-v1:${section.name}:$page", if (refresh) 0L else DiscoveryCache.FEED_TTL,
            WatchProviderPage.serializer(), { stale(filtered(it)) }) {
            val (path, query) = discoveryFeedRequest(section)
            val root = tmdb.discoveryJson(path, query + ("page" to page.toString()))
            WatchProviderPage(cards(root, section.series), root["page"]?.jsonPrimitive?.intOrNull ?: page,
                (root["total_pages"]?.jsonPrimitive?.intOrNull ?: page).coerceIn(page, 500))
        }.let(::filtered)
    }

    override suspend fun details(card: DiscoveryCard, stale: (DiscoveryDetails) -> Unit): DiscoveryDetails =
        cached("detail-v4:${card.key}", DiscoveryCache.DETAIL_TTL, DiscoveryDetails.serializer(), stale) {
            val root = tmdb.discoveryJson("/${if (card.series) "tv" else "movie"}/${card.id}",
                mapOf("append_to_response" to if (card.series) "credits,images,content_ratings" else "credits,images,release_dates", "include_image_language" to "en,null"))
            val genres = root["genres"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.string("name") }
            val logo = root["images"]?.jsonObject?.get("logos")?.jsonArray.orEmpty().firstOrNull()?.jsonObject?.string("file_path")
            val certification = if (card.series) root["content_ratings"]?.jsonObject?.get("results")?.jsonArray.orEmpty()
                .firstOrNull { it.jsonObject.string("iso_3166_1") == "US" }?.jsonObject?.string("rating")
            else root["release_dates"]?.jsonObject?.get("results")?.jsonArray.orEmpty()
                .firstOrNull { it.jsonObject.string("iso_3166_1") == "US" }?.jsonObject?.get("release_dates")?.jsonArray.orEmpty()
                .firstNotNullOfOrNull { it.jsonObject.string("certification")?.takeIf(String::isNotBlank) }
            DiscoveryDetails(card.copy(title = root.string(if (card.series) "name" else "title") ?: card.title,
                poster = root.string("poster_path")?.let { image(it, "w342") } ?: card.poster,
                backdrop = root.string("backdrop_path")?.let { image(it, "w1280") } ?: card.backdrop,
                date = root.string(if (card.series) "first_air_date" else "release_date") ?: card.date,
                rating = root["vote_average"]?.jsonPrimitive?.doubleOrNull ?: card.rating,
                overview = root.string("overview") ?: card.overview, genres = genres,
                runtime = root["runtime"]?.jsonPrimitive?.intOrNull ?: root["episode_run_time"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull,
                certification = certification?.takeIf(String::isNotBlank), titleLogo = logo?.let { image(it, "w500") },
                originalLanguage = root.string("original_language") ?: card.originalLanguage),
                cast = root["credits"]?.jsonObject?.get("cast")?.jsonArray.orEmpty().take(20).mapNotNull { c ->
                    c.jsonObject.string("name")?.let { DiscoveryPerson(it, c.jsonObject.string("character").orEmpty(), c.jsonObject.string("profile_path")?.let { p -> image(p, "w185") }, c.jsonObject["id"]?.jsonPrimitive?.intOrNull) }
                }, seasons = root["seasons"]?.jsonArray.orEmpty().mapNotNull { s ->
                    s.jsonObject["season_number"]?.jsonPrimitive?.intOrNull?.takeIf { it >= 0 } }.sorted(),
                seasonEpisodeCounts = root["seasons"]?.jsonArray.orEmpty().mapNotNull { s ->
                    val season = s.jsonObject["season_number"]?.jsonPrimitive?.intOrNull
                    val count = s.jsonObject["episode_count"]?.jsonPrimitive?.intOrNull
                    if (season != null && season >= 0 && count != null && count >= 0) season to count else null
                }.toMap(),
                collection = root["belongs_to_collection"]?.takeIf { it is JsonObject }?.jsonObject?.let { c ->
                    c["id"]?.jsonPrimitive?.intOrNull?.let { DiscoveryCollection(it, c.string("name").orEmpty(), c.string("backdrop_path")?.let { p -> image(p, "w780") }) }
                })
        }
    override suspend fun related(card: DiscoveryCard): List<DiscoveryCard> = cached("related-v3:${card.key}", DiscoveryCache.DETAIL_TTL,
        ListSerializer(DiscoveryCard.serializer())) {
        cards(tmdb.discoveryJson("/${if (card.series) "tv" else "movie"}/${card.id}/recommendations"), card.series)
    }.filter { it.released() }
    override suspend fun collection(id: Int): List<DiscoveryCard> = cached("collection-v2:$id", DiscoveryCache.DETAIL_TTL,
        ListSerializer(DiscoveryCard.serializer())) {
        val root = tmdb.discoveryJson("/collection/$id")
        cards(root, false, "parts")
    }.filter { it.released() }
    override suspend fun reviews(card: DiscoveryCard): List<DiscoveryReview> = cached("reviews-v1:${card.key}", DiscoveryCache.DETAIL_TTL,
        ListSerializer(DiscoveryReview.serializer())) {
        tmdb.discoveryJson("/movie/${card.id}/reviews")["results"]?.jsonArray.orEmpty().take(10).mapNotNull {
            val obj = it.jsonObject
            obj.string("content")?.let { content -> DiscoveryReview(obj.string("author").orEmpty(), content.take(12000)) }
        }
    }
    override suspend fun episodes(card: DiscoveryCard, season: Int): List<DiscoveryEpisode> = cached("episodes-v1:${card.key}:$season", DiscoveryCache.DETAIL_TTL,
        ListSerializer(DiscoveryEpisode.serializer())) {
        tmdb.discoveryJson("/tv/${card.id}/season/$season")["episodes"]?.jsonArray.orEmpty().mapNotNull { item ->
            val e = item.jsonObject
            e["episode_number"]?.jsonPrimitive?.intOrNull?.let { number -> DiscoveryEpisode(season, number,
                e.string("name") ?: "Episode $number", e.string("overview"), e.string("air_date"), e.string("still_path")?.let { image(it, "w780") }) }
        }
    }.filter { it.released() }
    private fun cards(root: JsonObject, series: Boolean, field: String = "results") = root[field]?.jsonArray.orEmpty().mapNotNull {
        val o = it.jsonObject
        o["id"]?.jsonPrimitive?.intOrNull?.let { id -> DiscoveryCard(id, series,
            o.string(if (series) "name" else "title").orEmpty(), o.string("overview"),
            o.string("poster_path")?.let { p -> image(p, "w342") }, o.string("backdrop_path")?.let { p -> image(p, "w1280") },
            o.string(if (series) "first_air_date" else "release_date"), o["vote_average"]?.jsonPrimitive?.doubleOrNull,
            genres = with(tmdb) { o.discoveryGenreNames() }, adult = o["adult"]?.jsonPrimitive?.booleanOrNull == true,
            originalLanguage = o.string("original_language"), originalTitle = o.string(if (series) "original_name" else "original_title")) }
    }.filter { it.title.isNotBlank() && it.released() }
    override suspend fun actorInfo(person: DiscoveryPerson): DiscoveryActorInfo {
        val id = person.id?.takeIf { it > 0 } ?: return DiscoveryActorInfo(person.name, person.portrait)
        return cached("actor-info-v1:$id", DiscoveryCache.DETAIL_TTL, DiscoveryActorInfo.serializer()) {
            parseActorInfo(tmdb.discoveryJson("/person/$id"), person)
        }
    }
    override suspend fun actorCredits(person: DiscoveryPerson, stale: (List<DiscoveryCard>) -> Unit): List<DiscoveryCard> {
        val id = person.id?.takeIf { it > 0 } ?: return emptyList()
        return cached("actor-credits-v2:$id", DiscoveryCache.DETAIL_TTL, ListSerializer(DiscoveryCard.serializer()), stale) {
            discoveryActorCredits(tmdb.discoveryJson("/person/$id/combined_credits"))
        }.filter { it.released() }
    }
    suspend fun providerTitleMatches(query: String, type: com.nikhil.niktv.model.CatalogType): List<DiscoveryCard> {
        check(configured) { "TMDB is not configured on this device." }
        val series = type == com.nikhil.niktv.model.CatalogType.SERIES
        return slots.withPermit { cards(tmdb.discoveryJson(if (series) "/search/tv" else "/search/movie",
            mapOf("query" to query.trim())), series) }
    }
    private fun confirmedKey(profile: String, item: com.nikhil.niktv.model.MediaItem, type: com.nikhil.niktv.model.CatalogType) =
        "provider-confirmed-v1:$profile:${type.name}:${item.id}:${item.title}"
    suspend fun confirmProviderTitle(profile: String, item: com.nikhil.niktv.model.MediaItem,
        type: com.nikhil.niktv.model.CatalogType, card: DiscoveryCard) {
        cache.write(confirmedKey(profile, item, type), json.encodeToString(DiscoveryCard.serializer(), card))
    }
    override suspend fun providerDetails(item: com.nikhil.niktv.model.MediaItem, type: com.nikhil.niktv.model.CatalogType,
        stale: (DiscoveryDetails) -> Unit): DiscoveryDetails {
        val fallback = providerDetailFallback(item, type)
        val confirmed = providerProfile?.let { profile -> cache.read(confirmedKey(profile, item, type))?.let {
            runCatching { json.decodeFromString(DiscoveryCard.serializer(), it.payload) }.getOrNull()
        } }
        val card = confirmed ?: cachedProviderMetadata(cache, item, type) {
            check(configured) { "TMDB is not configured on this device." }
            if ((item.externalTmdbId ?: 0) > 0) providerTmdbSeed(item, type)
            else slots.withPermit {
                val lookup = item.copy(externalTmdbId = null)
                if (type == com.nikhil.niktv.model.CatalogType.SERIES) tmdb.confidentlyMatchSeries(lookup)?.discovery()
                else tmdb.confidentlyMatchMovie(lookup)?.discovery()
            }
        } ?: return DiscoveryDetails(fallback)
        return try { details(card, stale) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { DiscoveryDetails(if (card.title.isBlank()) fallback.copy(id = card.id) else card) }
    }
    private fun JsonObject.string(key: String) = get(key)?.jsonPrimitive?.contentOrNull
    private fun image(path: String, size: String) = "https://image.tmdb.org/t/p/$size$path"
}
