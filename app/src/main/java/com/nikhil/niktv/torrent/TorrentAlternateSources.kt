package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.ui.AlternateSourceRequest

internal fun torrentPrefetchRequestMatches(target: TorrentEpisodeTarget, request: AlternateSourceRequest): Boolean =
    request.type == CatalogType.SERIES &&
        (request.series?.externalTmdbId ?: request.item.externalTmdbId) == target.card.id &&
        (request.season ?: request.item.seasonNumber) == target.episode.seasonNumber &&
        (request.episode ?: request.item.episodeNumber) == target.episode.episodeNumber

/** Resolve by series and episode identity, never by a displayed or generic title. */
internal fun torrentEpisodeForRequest(card: DiscoveryCard?, episodes: List<TmdbEpisode>,
    request: AlternateSourceRequest): TmdbEpisode? {
    if (card?.series != true || request.series?.id != card.media.id) return null
    return episodes.firstOrNull { it.seasonNumber == request.season && it.episodeNumber == request.episode }
}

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

/** Alternate playback still belongs to the Torrent portal's portable library. */
internal fun torrentAlternateProgressEntry(playing: com.nikhil.niktv.model.PlayingMedia,
    card: DiscoveryCard?, position: Long, duration: Long): TorrentLibraryEntry? {
    val source = playing.alternateSource ?: return null
    if (source.profileKey != "alternate:torrents" || position < 5_000 || duration <= 0) return null
    val target = source.target
    val tmdb = target.tmdbId ?: return null
    val metadata = (playing.series ?: playing.media)
    val title = card?.takeIf { it.id == tmdb && it.series == target.series }
        ?: DiscoveryCard(tmdb, target.series, target.title, metadata.description, metadata.logo, null, null)
    val episode = if (target.series && target.season != null && target.episode != null)
        TmdbEpisode(target.season, target.episode, playing.media.title, playing.media.description,
            playing.media.episodeAirDate, playing.media.logo) else null
    return torrentLibraryEntry(title, episode, positionMillis = position, durationMillis = duration)
}
