package com.nikhil.niktv.ui

import com.nikhil.niktv.model.*

/** Derive the visible backlog even when history and subscriptions arrive in separate sync batches. */
internal fun List<WatchedSeries>.unstartedEpisodes(recents: List<RecentItem>, progress: List<PlaybackProgress>): List<WatchedSeries> {
    if (none { it.newEpisodes.isNotEmpty() }) return this
    val started = progress.asSequence().filter {
        it.action == ViewingAction.COMPLETED || (it.positionMillis > 0 && it.action != ViewingAction.MARK_UNWATCHED)
    }.mapTo(hashSetOf()) { it.key }
    val history = recents.filter { it.kind == FavoriteKind.SERIES || it.kind == FavoriteKind.EPISODE }
        .groupBy { it.profileKey to (it.series ?: it.media).id }
    return map { watch ->
        val recent = history[watch.profileKey to watch.series.id].orEmpty()
        val remaining = watch.newEpisodes.filterNot { episode ->
            providerProgressKey(watch.profileKey, episode, CatalogType.SERIES, watch.series) in started ||
                recent.any { entry ->
                    val played = entry.lastPlayed ?: entry.media.takeIf { entry.kind == FavoriteKind.EPISODE }
                        ?: return@any false
                    // A provider can issue different file IDs for the same episode at different qualities.
                    if (episode.seasonNumber != null && episode.episodeNumber != null &&
                        played.seasonNumber != null && played.episodeNumber != null)
                        episode.seasonNumber == played.seasonNumber && episode.episodeNumber == played.episodeNumber
                    else episode.id == played.id
                }
        }
        if (remaining.size == watch.newEpisodes.size) watch else watch.copy(newEpisodes = remaining)
    }
}

internal data class NewEpisodeGroup(val watched: WatchedSeries, val episodes: List<MediaItem>) {
    val key: String get() = watched.key
    val latest: MediaItem get() = episodes.last()
}

/** Keep the full backlog locally; only the dashboard preview is capped. */
internal fun newEpisodeGroups(watched: List<WatchedSeries>, profileKey: String): List<NewEpisodeGroup> =
    watched.filter { it.profileKey == profileKey }.groupBy { it.key }.values.mapNotNull { series ->
        val episodes = series.flatMap { it.newEpisodes }.distinctBy { it.id }
            .sortedWith(episodeComparator(descending = false))
        episodes.takeIf { it.isNotEmpty() }?.let { NewEpisodeGroup(series.first(), it) }
    }
