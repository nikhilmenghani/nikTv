package com.nikhil.niktv.discovery

import com.nikhil.niktv.model.*
import java.util.Locale

/** The original collection constraints survive every sort, filter and page change. */
internal data class TmdbCollectionSpec(
    val series: Boolean,
    val section: TmdbHomeSection? = null,
    val genre: Int? = null,
    val market: GenreMarket? = null,
    val provider: Int? = null,
    val region: String = "IN"
) {
    init {
        require(listOfNotNull(section, genre, provider).size == 1)
        require(section == null || section.series == series)
        require(genre == null || genre > 0)
        require(provider == null || provider > 0)
        require(region.matches(Regex("[A-Z]{2}")))
    }
    val localOnly: Boolean get() = section?.regionalBase in setOf(TmdbHomeSection.TRENDING_MOVIES, TmdbHomeSection.TRENDING_SERIES)
    val fixedLanguage: String? get() = section?.regionalLanguage ?: market?.language
    val key get() = "$series:${section?.name}:$genre:${market?.name}:$provider:$region"

    fun request(page: Int, options: TmdbBrowseOptions, today: String = currentDiscoveryDate()): Pair<String, Map<String, String>> {
        require(page in 1..500)
        val base = when {
            section != null -> tmdbRegionalRequest(section, today)
            genre != null -> genreTitleRequest(series, genre, page, today = today, market = market)
            else -> watchProviderRequest(region, series, requireNotNull(provider), page, today)
        }
        if (localOnly) return base.first to (base.second + ("page" to page.toString()))
        val query = base.second.toMutableMap()
        val date = if (series) "first_air_date" else "primary_release_date"
        query["page"] = page.toString()
        query["include_adult"] = "false"
        query["$date.lte"] = minOf(query["$date.lte"] ?: today, today)
        if (options.sort != TmdbBrowseSort.DEFAULT) query["sort_by"] = when (options.sort) {
            TmdbBrowseSort.NEWEST -> "$date.desc"
            TmdbBrowseSort.OLDEST -> "$date.asc"
            TmdbBrowseSort.RATING_HIGH -> "vote_average.desc"
            TmdbBrowseSort.RATING_LOW -> "vote_average.asc"
            TmdbBrowseSort.TITLE -> if (series) "original_name.asc" else "original_title.asc"
            else -> error("Default keeps the collection's ordering")
        }
        options.period.years(today)?.let { years ->
            query["$date.gte"] = maxOf(query["$date.gte"] ?: "0000-01-01", "${years.first}-01-01")
            query["$date.lte"] = minOf(query.getValue("$date.lte"), "${years.last}-12-31")
        }
        if (options.minimumRating > 0) query["vote_average.gte"] = maxOf(
            query["vote_average.gte"]?.toDoubleOrNull() ?: 0.0, options.minimumRating.toDouble()).toString()
        if (options.sort in setOf(TmdbBrowseSort.RATING_HIGH, TmdbBrowseSort.RATING_LOW))
            query["vote_count.gte"] = maxOf(query["vote_count.gte"]?.toIntOrNull() ?: 0, 100).toString()
        // A Bollywood/Hollywood collection cannot silently become a different market.
        if (fixedLanguage == null) options.language?.let { query["with_original_language"] = it }
        return base.first to query
    }
}

internal fun List<DiscoveryCard>.browse(options: TmdbBrowseOptions, today: String = currentDiscoveryDate()): List<DiscoveryCard> {
    val years = options.period.years(today)
    val matches = filter { card ->
        card.released(today) && (years == null || card.date?.take(4)?.toIntOrNull()?.let { it in years } == true) &&
            (options.minimumRating == 0 || (card.rating ?: -1.0) >= options.minimumRating) &&
            (options.language == null || card.originalLanguage == options.language) &&
            when (options.type) { TmdbBrowseType.ALL -> true; TmdbBrowseType.MOVIES -> !card.series; TmdbBrowseType.SERIES -> card.series }
    }
    val order = when (options.sort) {
        TmdbBrowseSort.DEFAULT -> return matches
        TmdbBrowseSort.NEWEST -> compareByDescending<DiscoveryCard> { it.date }
        TmdbBrowseSort.OLDEST -> compareBy<DiscoveryCard> { it.date }
        TmdbBrowseSort.RATING_HIGH -> compareBy<DiscoveryCard> { it.rating == null }.thenByDescending { it.rating }
        TmdbBrowseSort.RATING_LOW -> compareBy<DiscoveryCard> { it.rating == null }.thenBy { it.rating }
        TmdbBrowseSort.TITLE -> compareBy<DiscoveryCard> { (it.originalTitle ?: it.title).lowercase(Locale.ROOT) }
    }
    return matches.sortedWith(order.thenBy { it.key })
}
