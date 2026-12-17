package com.nikhil.niktv.ui

import android.content.Context
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun playingDownloadStream(media: PlayingMedia): AlternateStream? = media.alternateSource?.let { source ->
    source.streams.firstOrNull { it.id == source.selectedId }
        ?.takeIf { media.streamDrm == null && alternateStreamDownloadable(it) }
}

internal fun playerOfflineEntryMatches(entry: OfflineMediaDownload, media: PlayingMedia): Boolean {
    if (entry.catalogType != media.catalogType) return false
    val target = media.alternateSource?.target
    return if (media.profileKey == "alternate:torrents" && target?.tmdbId != null)
        entry.profileKey == TORRENT_OFFLINE_PROFILE && !entry.requestId.startsWith(TorrentOfflineDownloads.PREFIX) &&
            entry.media.externalTmdbId == target.tmdbId &&
            (!target.series || (entry.media.seasonNumber == target.season && entry.media.episodeNumber == target.episode))
    else entry.profileKey == media.profileKey && entry.media.id == media.media.id
}

private val playingSourceDownloadLock = Mutex()

/** Queue exactly the selected quality, retaining its headers; no server lookup or IPTV authentication. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal suspend fun enqueuePlayingSourceDownload(context: Context, media: PlayingMedia, force: Boolean = false): OfflineMediaDownload =
    withContext(Dispatchers.IO) { playingSourceDownloadLock.withLock {
        val owner = requireNotNull(media.userScope) { "Open a profile before downloading." }
        val stream = requireNotNull(playingDownloadStream(media)) { "This source cannot be saved offline. Choose another source." }
        val store = ProfileStore(context)
        val previous = store.scoped(owner).offlineDownloads.first().firstOrNull { playerOfflineEntryMatches(it, media) }
        if (!force && previous != null && OfflineMediaDownloads.info(context, previous.requestId, previous.downloadId).status !in
            setOf(OfflineDownloadStatus.FAILED, OfflineDownloadStatus.MISSING)) return@withLock previous
        val identity = "${owner.accountId}:${owner.profileId}:${media.profileKey}:${media.catalogType}:${media.media.id}" +
            if (force) ":redownload:${java.util.UUID.randomUUID()}" else ""
        withContext(NonCancellable) {
            val handle = OfflineMediaDownloads.enqueue(context, identity, media.media.title,
                stream.url, stream.headers, stream.format, stream.abibli)
            try {
                val target = selectedAlternateTarget(requireNotNull(media.alternateSource).target, stream).copy(preferredHeight = stream.height)
                val entry = if (media.profileKey == "alternate:torrents" && target.tmdbId != null) {
                    val base = media.series ?: media.media
                    val card = DiscoveryCard(target.tmdbId, target.series, target.title, base.description,
                        base.logo, date = target.year?.toString(), adult = base.isAdult)
                    val episode = if (target.series) TmdbEpisode(requireNotNull(target.season), requireNotNull(target.episode),
                        media.media.title, media.media.description, media.media.episodeAirDate, media.media.logo) else null
                    TorrentOfflineLibrary.register(context, owner, handle, card, episode,
                        TorrentVideoFile(-1, "${media.media.title}.mp4", 0), null, target)
                } else OfflineMediaDownload(handle.downloadId, handle.requestId, stream.url, media.profileKey,
                    media.catalogType, media.media, media.series, handle.fileType, alternateTarget = target).also {
                    check(store.upsertOfflineDownload(it, owner)) { "Could not save the offline entry." }
                }
                previous?.let { runCatching { OfflineMediaDownloads.remove(context, it.requestId, it.downloadId) } }
                entry
            } catch (error: Exception) {
                OfflineMediaDownloads.remove(context, handle.requestId, handle.downloadId)
                throw error
            }
        }
    } }
