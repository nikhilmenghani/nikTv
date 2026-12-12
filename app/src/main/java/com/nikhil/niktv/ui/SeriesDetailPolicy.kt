package com.nikhil.niktv.ui

import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlaybackProgress
import com.nikhil.niktv.model.EpisodeSeasonCache
import com.nikhil.niktv.model.matchesTitleKeywords

/** A page knows its own season, not the entire series season index. */
internal fun mergeSeriesSeasons(known: List<Int>, page: List<Int>, selected: Int?): List<Int> =
    (known + page + listOfNotNull(selected)).filter { it >= 0 }.distinct().sorted()

internal fun needsSeriesSeasonIndexRepair(cache: EpisodeSeasonCache): Boolean =
    !cache.seasonIndexValidated && cache.page > 1 && cache.availableSeasons.size <= 1

/** Leave one neighbouring episode above a resume target; endpoints start at that episode. */
internal fun seriesEpisodeResumeAnchor(index: Int, count: Int): Int = when {
    count <= 0 -> 0
    index <= 0 -> 0
    index >= count - 1 -> (count - 1).coerceAtLeast(0)
    else -> index - 1
}

internal fun formatEpisodeAddedTime(millis: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
        .format(java.util.Date(millis))

/** Provider identity is preferred; legacy title keys remain readable on this device. */
internal fun seriesEpisodeProgress(records: List<PlaybackProgress>, profile: String,
    series: MediaItem, episode: MediaItem): PlaybackProgress? =
    seriesEpisodeProgress(profile, series, episode, { key -> records.firstOrNull { it.key == key } },
        { prefix -> records.asSequence().filter { it.key.startsWith(prefix) }.maxByOrNull { it.updatedAtMillis } })

internal inline fun seriesEpisodeProgress(profile: String, series: MediaItem, episode: MediaItem,
    first: (String) -> PlaybackProgress?, latestPrefix: (String) -> PlaybackProgress?): PlaybackProgress? {
    val currentKey = com.nikhil.niktv.model.providerProgressKey(profile, episode, com.nikhil.niktv.model.CatalogType.SERIES, series)
    first(currentKey)?.let { return it }
    val title = episode.title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')
    val prefix = "progress-v2|$profile|SERIES|series:${series.id}|s:${episode.seasonNumber ?: -1}|e:${episode.episodeNumber ?: -1}|$title|"
    return latestPrefix(prefix.take(240)) ?: first("SERIES:${episode.id}")
}

internal fun episodeRemainingLabel(progress: PlaybackProgress?): String? {
    if (progress?.action == com.nikhil.niktv.model.ViewingAction.COMPLETED) return "Watched"
    if (progress?.action == com.nikhil.niktv.model.ViewingAction.MARK_UNWATCHED) return null
    if (progress == null || progress.durationMillis <= 0 || progress.positionMillis <= 0) return null
    if (progress.positionMillis >= progress.durationMillis * .9) return "Watched"
    val minutes = ((progress.durationMillis - progress.positionMillis + 59_999) / 60_000).coerceAtLeast(1)
    return "$minutes min left"
}

internal enum class SeriesDetailPanel { SEARCH, CAST, RELATED }

/** Provider totals win; public season totals are labelled so they don't imply IPTV availability. */
internal fun seasonEpisodeCountLabels(provider: Map<Int, Int>, tmdb: Map<Int, Int>, selected: Int?,
    loaded: Int, hasMore: Boolean, loading: Boolean): Map<Int, String> {
    val result = tmdb.filterValues { it >= 0 }.mapValues { "${it.value} eps · TMDB" }.toMutableMap()
    provider.filterValues { it >= 0 }.forEach { (season, count) -> result[season] = "$count episodes" }
    if (selected != null && !loading && selected !in provider && (loaded > 0 || selected !in result))
        result[selected] = if (hasMore) "$loaded+ loaded" else "$loaded episodes"
    return result
}

internal fun episodeMatchesSearch(title: String, overview: String?, number: Int?, query: String): Boolean {
    val value = query.trim()
    if (value.isBlank()) return true
    if (value.toIntOrNull() != null) return number?.toString()?.contains(value) == true
    return "$title ${overview.orEmpty()} episode ${number ?: ""}".matchesTitleKeywords(value)
}

internal const val SERIES_INLINE_DETAILS_INDEX = 2
internal const val SERIES_EPISODE_START_INDEX = 3

internal enum class SeriesDetailFocus { TOP, PLAY, INFO, TOOLS, SEASONS, SORT, EPISODES }
internal fun adjacentSeriesDetailFocus(current: SeriesDetailFocus, delta: Int, hasSeasons: Boolean, hasSynopsis: Boolean = true): SeriesDetailFocus? {
    // Description and extras are one horizontal action row. Up/Down crosses it
    // once; Left/Right reaches the other controls in that row.
    val path = SeriesDetailFocus.entries.filter { it != SeriesDetailFocus.SEASONS || hasSeasons }
        .filter { if (hasSynopsis) it != SeriesDetailFocus.TOOLS else it != SeriesDetailFocus.INFO }
    val row = if (hasSynopsis && current == SeriesDetailFocus.TOOLS) SeriesDetailFocus.INFO
        else if (!hasSynopsis && current == SeriesDetailFocus.INFO) SeriesDetailFocus.TOOLS else current
    val index = path.indexOf(row)
    return if (index < 0) null else path.getOrNull(index + delta)
}
internal fun seriesDetailFocusSlot(target: SeriesDetailFocus): Int = when (target) {
    SeriesDetailFocus.TOP, SeriesDetailFocus.PLAY, SeriesDetailFocus.INFO, SeriesDetailFocus.TOOLS -> 0
    SeriesDetailFocus.SEASONS, SeriesDetailFocus.SORT -> 1
    SeriesDetailFocus.EPISODES -> SERIES_EPISODE_START_INDEX
}

internal fun seriesEpisodeVerticalIndex(episodeIndex: Int, horizontal: Boolean): Int =
    SERIES_EPISODE_START_INDEX + if (horizontal) 0 else episodeIndex

internal fun shouldLoadMoreLandscapeEpisodes(count: Int, lastVisible: Int, hasMore: Boolean, loading: Boolean,
    query: String, interacted: Boolean): Boolean = count > 0 && hasMore && !loading && query.isBlank() && interacted && lastVisible >= count - 10

/** The inline details slot keeps its index when collapsed. Do not page while filtering or browsing extras. */
internal fun shouldLoadMoreSeriesEpisodes(count: Int, lastVisible: Int, hasMore: Boolean,
    loading: Boolean, query: String, userScrolled: Boolean): Boolean =
    count > 0 && hasMore && !loading && query.isBlank() && userScrolled &&
        lastVisible in (count + SERIES_EPISODE_START_INDEX - 1 - 10).coerceAtLeast(SERIES_EPISODE_START_INDEX)..(count + SERIES_EPISODE_START_INDEX)

internal fun seriesEpisodeCountLabel(count: Int, hasMore: Boolean, filtered: Boolean): String = when {
    filtered -> "$count ${if (count == 1) "match" else "matches"} in loaded episodes"
    hasMore -> "$count episodes loaded"
    else -> "$count ${if (count == 1) "episode" else "episodes"}"
}
