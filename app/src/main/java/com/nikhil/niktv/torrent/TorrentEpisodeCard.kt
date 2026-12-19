package com.nikhil.niktv.torrent

import androidx.compose.material.icons.filled.PlayArrow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.discovery.components.ModernEpisodeCard
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlaybackProgress

/** Portal-specific data/actions, rendered by the same card used by IPTV. */
@Composable
internal fun TorrentEpisodeCard(card: DiscoveryCard, episode: TmdbEpisode, saved: TorrentLibraryEntry?,
    listView: Boolean, wide: Boolean, compactList: Boolean = wide, modifier: Modifier = Modifier,
    onClick: () -> Unit, onOptionsRequest: () -> Unit) {
    val media = remember(card.id, card.backdrop, card.poster, episode) {
        MediaItem("torrent:tmdb:${card.id}:${episode.seasonNumber}:${episode.episodeNumber}",
            episode.name.orEmpty().ifBlank { "Episode ${episode.episodeNumber}" },
            episode.stillUrl ?: card.backdrop ?: card.poster, null,
            description = episode.overview, seasonNumber = episode.seasonNumber, episodeNumber = episode.episodeNumber,
            externalTmdbId = card.id, episodeAirDate = episode.airDate)
    }
    val progress = remember(saved, media.id) { saved?.let {
        PlaybackProgress(media.id, it.positionMillis, it.durationMillis, it.updatedAt)
    } }
    if (listView && com.nikhil.niktv.ui.LocalViewerLayout.current == com.nikhil.niktv.data.ViewerLayout.EASY) {
        com.nikhil.niktv.discovery.EasyBrowseTile(com.nikhil.niktv.discovery.EasyBrowseEntry(
            media.id, media.title, androidx.compose.material.icons.Icons.Default.PlayArrow,
            "Season ${episode.seasonNumber}, episode ${episode.episodeNumber}",
            progress = saved?.progress, artwork = media,
            episodeStatus = com.nikhil.niktv.discovery.EasyEpisodeStatus(com.nikhil.niktv.ui.episodeRemainingLabel(progress), saved != null)),
            onClick, modifier, onOptionsRequest)
        return
    }
    ModernEpisodeCard(media, card.media, progress, isCurrentResume = saved != null,
        onClick = onClick, offlineDownload = null, offlineRevision = 0L,
        onDownload = null, onRemoveDownload = null,
        landscapePoster = !listView, wideList = listView && wide, compactList = compactList,
        modifier = modifier, showAlternateSources = false, onOptionsRequest = onOptionsRequest)
}
