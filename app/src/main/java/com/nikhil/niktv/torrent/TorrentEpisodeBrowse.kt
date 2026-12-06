package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.ui.episodeMatchesSearch

internal enum class TorrentEpisodeFilter(val label: String) {
    ALL("All episodes"), DOWNLOADED("Downloaded")
}

/** Sorting/filtering is local to TMDB metadata; it never starts a source search. */
internal fun torrentVisibleEpisodes(episodes: List<TmdbEpisode>, query: String, newestFirst: Boolean,
    filter: TorrentEpisodeFilter, downloadedNumbers: Set<Pair<Int, Int>>): List<TmdbEpisode> {
    val matching = episodes.filter { episode ->
        val downloaded = (episode.seasonNumber to episode.episodeNumber) in downloadedNumbers
        (filter == TorrentEpisodeFilter.ALL || downloaded) &&
            episodeMatchesSearch(episode.name.orEmpty(), episode.overview, episode.episodeNumber, query)
    }
    val order = compareBy<TmdbEpisode> { it.seasonNumber }.thenBy { it.episodeNumber }
    return matching.sortedWith(if (newestFirst) order.reversed() else order)
}
