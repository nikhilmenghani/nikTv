package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.ui.AlternateSourceRequest

/** Pass catalogue metadata only; opening this route never starts a torrent search or lease. */
internal fun torrentAlternateRequest(card: DiscoveryCard, episode: TmdbEpisode? = null): AlternateSourceRequest {
    val series = card.media
    val item = if (card.series && episode != null) series.copy(
        id = "${series.id}:s${episode.seasonNumber}:e${episode.episodeNumber}",
        title = episode.name?.takeIf(String::isNotBlank) ?: "Episode ${episode.episodeNumber}",
        logo = episode.stillUrl, description = episode.overview,
        seasonNumber = episode.seasonNumber, episodeNumber = episode.episodeNumber,
        episodeAirDate = episode.airDate
    ) else series
    return AlternateSourceRequest(item, if (card.series) CatalogType.SERIES else CatalogType.MOVIES,
        series = series.takeIf { card.series }, season = episode?.seasonNumber?.takeIf { card.series },
        episode = episode?.episodeNumber?.takeIf { card.series },
        releaseYear = card.date?.take(4)?.toIntOrNull()?.takeIf { it in 1800..2199 })
}

internal fun torrentAlternateRequest(entry: TorrentLibraryEntry): AlternateSourceRequest =
    entry.card?.let { torrentAlternateRequest(it, entry.tmdbEpisode) } ?: AlternateSourceRequest(
        MediaItem("torrent-library-metadata", entry.title, entry.poster ?: entry.backdrop, null,
            description = entry.overview, seasonNumber = entry.season, episodeNumber = entry.episode),
        if (entry.series) CatalogType.SERIES else CatalogType.MOVIES,
        series = if (entry.series) MediaItem("torrent-series-metadata", entry.title, entry.poster, null) else null,
        season = entry.season, episode = entry.episode,
        releaseYear = entry.date?.take(4)?.toIntOrNull()?.takeIf { it in 1800..2199 })

internal fun torrentAlternateRequest(source: TorrentSource, card: DiscoveryCard?, episode: TmdbEpisode?,
    series: Boolean): AlternateSourceRequest? {
    if (!source.kind.media) return null
    return card?.let { torrentAlternateRequest(it, episode) } ?: AlternateSourceRequest(
        MediaItem("torrent-search-metadata", source.title, null, null),
        if (series) CatalogType.SERIES else CatalogType.MOVIES)
}
