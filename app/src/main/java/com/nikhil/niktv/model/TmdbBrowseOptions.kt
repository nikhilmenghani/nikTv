package com.nikhil.niktv.model

import kotlinx.serialization.Serializable

@Serializable
enum class TmdbBrowseSort(val label: String) {
    DEFAULT("TMDB order"), NEWEST("Newest first"), OLDEST("Oldest first"),
    RATING_HIGH("Highest rated"), RATING_LOW("Lowest rated"), TITLE("Original title A–Z")
}

@Serializable
enum class TmdbBrowsePeriod(val label: String) {
    ALL("Any year"), RECENT("Last five years"), Y2020("2020–2029"), Y2010("2010–2019"),
    Y2000("2000–2009"), Y1990("1990–1999"), Y1980("1980–1989"), EARLIER("Before 1980");

    fun years(today: String): IntRange? = when (this) {
        ALL -> null
        RECENT -> (today.take(4).toInt() - 4)..today.take(4).toInt()
        Y2020 -> 2020..2029
        Y2010 -> 2010..2019
        Y2000 -> 2000..2009
        Y1990 -> 1990..1999
        Y1980 -> 1980..1989
        EARLIER -> 1874..1979
    }
}

@Serializable
enum class TmdbBrowseType(val label: String) { ALL("Movies & series"), MOVIES("Movies"), SERIES("Series") }

/** A collection query, not a device/player preference. Apply changes atomically. */
@Serializable
data class TmdbBrowseOptions(
    val sort: TmdbBrowseSort = TmdbBrowseSort.DEFAULT,
    val period: TmdbBrowsePeriod = TmdbBrowsePeriod.ALL,
    val minimumRating: Int = 0,
    val language: String? = null,
    val type: TmdbBrowseType = TmdbBrowseType.ALL
) {
    init {
        require(minimumRating in 0..10)
        require(language == null || language.matches(Regex("[a-z]{2}")))
    }
    val filterCount: Int get() = listOf(period != TmdbBrowsePeriod.ALL, minimumRating > 0,
        language != null, type != TmdbBrowseType.ALL).count { it }
    val active: Boolean get() = sort != TmdbBrowseSort.DEFAULT || filterCount > 0
}
