package com.nikhil.niktv.ui

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val LocalRedownloadOffline = staticCompositionLocalOf<((OfflineMediaDownload) -> Unit)?> { null }
private val offlineRedownloadLock = Mutex()

/** Refresh only the saved backend, queue a clean destination, then replace the owned library entry.
 * Lookup/queue failures leave the previous download intact. Never reuse corrupt cached bytes. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal suspend fun redownloadOfflineMedia(context: Context, owner: UserScope, entry: OfflineMediaDownload,
    sourceLookup: suspend (AlternateSourceTarget) -> List<AlternateStream>,
    iptvUrl: suspend () -> String? = { null }): OfflineMediaDownload = withContext(Dispatchers.IO) {
    offlineRedownloadLock.withLock {
        val store = ProfileStore(context)
        val saved = store.scoped(owner).offlineDownloads.first().firstOrNull { it.key == entry.key }
        check(saved?.requestId == entry.requestId && saved.downloadId == entry.downloadId) { "This download has already changed. Reopen its options." }
        val target = entry.alternateTarget
        val stream = target?.let { value -> sourceLookup(value).filter(::alternateStreamDownloadable).let { sources ->
            sources.firstOrNull { it.height == value.preferredHeight } ?: sources.maxByOrNull { it.height ?: 0 }
                ?: error("This server has no downloadable link. Choose another source from the title's options.")
        } }
        val torrent = if (entry.requestId.startsWith(TorrentOfflineDownloads.PREFIX))
            TorrentOfflineDownloads.jobs(context, owner).firstOrNull { TorrentOfflineDownloads.PREFIX + it.id == entry.requestId } else null
        val torrentSource = torrent?.source?.takeIf { it.isNotBlank() } ?: if (torrent != null) {
            val hash = TorrentOfflineLibrary.metadata(context, owner, entry)?.infoHash
            hash?.takeIf { it.matches(Regex("[a-fA-F0-9]{40}|[a-fA-F0-9]{64}")) }?.let {
                "magnet:?xt=" + if (it.length == 40) "urn:btih:$it" else "urn:btmh:1220$it"
            }
        } else null
        val url = if (stream == null && torrent == null) iptvUrl() ?: entry.sourceUrl.takeIf { it.isNotBlank() } else null
        check(stream != null || torrentSource != null || url != null) {
            "This older download has no saved source. Open the title and choose Download for later again."
        }
        val identity = "${owner.accountId}:${owner.profileId}:${entry.key}:redownload:${java.util.UUID.randomUUID()}"
        withContext(NonCancellable) {
            val handle = if (torrent != null && stream == null) TorrentOfflineDownloads.enqueue(context, identity,
                torrent.title, requireNotNull(torrentSource), torrent.fileIndex, torrent.fileName, torrent.sizeBytes, owner, torrent.genericFile)
            else OfflineMediaDownloads.enqueue(context, owner, entry.media.title, stream?.url ?: requireNotNull(url),
                stream?.headers.orEmpty(), stream?.format ?: entry.media.streamType, stream?.abibli,
                portal = entry.profileKey.takeIf { stream == null })
            val replacement = entry.copy(requestId = handle.requestId, downloadId = handle.downloadId,
                sourceUrl = stream?.url ?: url.orEmpty(), fileType = handle.fileType, queuedAtMillis = System.currentTimeMillis())
            try {
                if (entry.profileKey == TORRENT_OFFLINE_PROFILE) TorrentOfflineLibrary.copyMetadata(context, owner, entry, replacement)
                check(store.upsertOfflineDownload(replacement, owner, entry.requestId, entry.downloadId)) {
                    "This download changed during the lookup. Reopen its options."
                }
            } catch (failure: Exception) {
                store.deleteUnreferencedTransfer(handle.requestId, handle.downloadId, owner)
                throw failure
            }
            // Old physical-file cleanup cannot roll back the successfully registered replacement.
            runCatching { store.deleteReplacedOfflineFile(entry, owner) }
            replacement
        }
    }
}
