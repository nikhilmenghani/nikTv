package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard

/** Rehydrate the candidate after opening the source picker cleared navigation state.
 * For unresolved descriptors, torrentCanResume still checks the native hash and file. */
internal fun torrentResumeForSelection(history: List<TorrentLibraryEntry>, card: DiscoveryCard,
    episode: TmdbEpisode?, hash: String?) = history.firstOrNull {
    it.tmdbId == card.id && it.series == card.series && !it.infoHash.isNullOrBlank() &&
        (hash == null || it.infoHash == hash) &&
        (!card.series || episode != null && it.season == episode.seasonNumber && it.episode == episode.episodeNumber)
}

/** Only the exact torrent file inherits saved time: another encode may be a different cut. */
internal fun torrentCanResume(saved: TorrentLibraryEntry, card: DiscoveryCard?, episode: TmdbEpisode?,
    file: TorrentVideoFile, infoHash: String?): Boolean {
    if (saved.infoHash.isNullOrBlank() || saved.infoHash != infoHash || saved.sizeBytes != file.sizeBytes ||
        saved.fileName != file.name.substringAfterLast('/').substringAfterLast('\\')) return false
    return if (saved.card == null) card == null else saved.tmdbId == card?.id && saved.series == card?.series &&
        (!saved.series || saved.season == episode?.seasonNumber && saved.episode == episode?.episodeNumber)
}
