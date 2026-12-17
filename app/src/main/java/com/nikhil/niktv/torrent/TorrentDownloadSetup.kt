package com.nikhil.niktv.torrent

import android.content.Context
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DiscoveryCard
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
internal data class TorrentFileChoice(val index: Int, val name: String, val size: Long)

@Serializable
internal data class TorrentDownloadSetup(
    val raw: Boolean, val hash: String?, val index: Int?, val name: String?, val addon: Boolean,
    val season: Int?, val episode: Int?, val choices: List<TorrentFileChoice> = emptyList(),
    val selected: TorrentFileChoice? = null
) {
    fun select(files: List<TorrentVideoFile>): TorrentVideoFile? {
        selected?.let { chosen ->
            return requireNotNull(files.singleOrNull { it.index == chosen.index && it.name == chosen.name && it.sizeBytes == chosen.size })
        }
        if (addon) {
            val target = if (season != null && episode != null) TmdbEpisode(season, episode, null, null, null, null) else null
            val candidate = selectStremioTorrentFile(files, StremioPlayback("download", index, fileName = name), target)
            if (index != null || name != null) return requireNotNull(candidate) { "Selected file unavailable" }
            return candidate
        }
        if (season != null && episode != null) return files.singleOrNull { torrentEpisodeFileMatches(it.name, season, episode) }
        return files.singleOrNull()
    }
}

internal fun TorrentDownloadJob.preparationInfo(status: OfflineDownloadStatus): OfflineDownloadInfo {
    val needsFile = !setup?.choices.isNullOrEmpty()
    val stage = when {
        needsFile -> "Choose file"
        status == OfflineDownloadStatus.PAUSED -> "Paused"
        status == OfflineDownloadStatus.FAILED -> error ?: "Preparation failed"
        state == "downloading" -> "Preparing download…"
        error != null -> "Waiting to retry…"
        else -> "Queued for preparation"
    }
    return OfflineDownloadInfo(status, preparation = stage, needsFile = needsFile)
}

private val setupLock = Mutex()

/** No provider call or torrent session on the browsing path. The durable job owns resolution. */
internal suspend fun enqueueTorrentSource(context: Context, owner: UserScope, card: DiscoveryCard?,
    episode: TmdbEpisode?, source: TorrentSource): String = withContext(Dispatchers.IO) {
    setupLock.withLock {
        val input = torrentDownloadInput(source, source.source)
        val hash = validatedTorrentHash(source.infoHash) ?: torrentMagnetHash(input)
        val index = source.addon?.fileIndex
        val variant = torrentFileVariant(hash, input, index ?: -1)
        val id = card?.let { torrentOfflineMediaId(it, episode) } ?: "torrent:raw:$variant"
        val store = ProfileStore(context)
        val records = store.scoped(owner).offlineDownloads.first()
        val candidates = records.filter { it.requestId.startsWith(TorrentOfflineDownloads.PREFIX) &&
            (it.media.id == id || card == null && hash != null && it.media.id.startsWith("torrent:raw:$hash:")) }
        val existing = candidates.firstOrNull {
            val key = it.torrentVariant ?: TorrentOfflineLibrary.legacyVariant(context, owner, it)
            key == variant || (index == null && key?.substringBefore(':') == variant.substringBefore(':') &&
                (source.addon?.fileName == null || TorrentOfflineLibrary.metadata(context, owner, it)?.fileName == source.addon.fileName?.substringAfterLast('/')))
        }
        val prior = existing?.requestId ?: if (card == null) TorrentOfflineDownloads.files(context, owner)
            .firstOrNull { it.identity == id || it.source == input && (index == null || it.fileIndex == index) }?.let { TorrentOfflineDownloads.PREFIX + it.id } else null
        if (prior != null) {
            val info = TorrentOfflineDownloads.info(context, prior)
            if (info.needsFile) return@withLock "Choose a file in Downloads."
            if (info.status in setOf(OfflineDownloadStatus.FAILED, OfflineDownloadStatus.PAUSED)) {
                TorrentOfflineDownloads.resume(context, prior, owner)
                return@withLock "Resuming download."
            }
            if (info.status != OfflineDownloadStatus.MISSING) return@withLock "Already in Downloads."
            if (existing != null) store.removeOfflineDownloads(listOf(existing), owner)
        }
        val title = card?.title?.let { if (episode == null) it else "$it · S${episode.seasonNumber}:E${episode.episodeNumber}" } ?: source.title
        val setup = TorrentDownloadSetup(card == null, hash, index, source.addon?.fileName, source.addon != null,
            episode?.seasonNumber, episode?.episodeNumber)
        TorrentOfflineDownloads.enqueue(context, id, title, input, index ?: -1, title.ifBlank { "Torrent" }.take(200),
            0L, owner, genericFile = card == null, setup = setup, register = { handle ->
                if (card != null) TorrentOfflineLibrary.register(context, owner, handle, card, episode,
                    TorrentVideoFile(index ?: -1, source.addon?.fileName ?: source.title, 0), hash,
                    torrentVariant = variant, onlyIfAbsent = true)
            })
        "Added to Downloads."
    }
}

/** Resolve exactly once, then reuse the same engine, request and partial directory. */
internal suspend fun finishTorrentSetup(context: Context, job: TorrentDownloadJob, files: List<TorrentVideoFile>,
    actualHash: String?): TorrentDownloadJob? = setupLock.withLock {
    val setup = requireNotNull(job.setup)
    val current = TorrentOfflineDownloads.load(context, job.id)
    if (current == null || !torrentDownloadWorkerMayUpdate(current, job.generation) || current.setup != setup)
        throw CancellationException("Preparation no longer active")
    check(setup.hash == null || actualHash == null || setup.hash == actualHash)
    val hash = actualHash ?: setup.hash
    val file = setup.select(files)
    if (file == null) {
        require(files.isNotEmpty())
        val choices = files.map { TorrentFileChoice(it.index, it.name, it.sizeBytes) }
        TorrentOfflineDownloads.commitPreparation(context, job, job.copy(state = "paused",
            setup = setup.copy(choices = choices), generation = job.generation + 1))
        return@withLock null
    }
    val variant = torrentFileVariant(hash, job.source, file.index)
    val resolved = job.copy(setup = null, fileName = file.name, fileIndex = file.index, sizeBytes = file.sizeBytes,
        identity = if (setup.raw) "torrent:raw:$variant" else job.identity,
        state = "downloading", genericFile = !file.media, error = null)
    val handle = OfflineDownloadHandle(TorrentOfflineDownloads.PREFIX + job.id, fileType = resolved.extension.uppercase())
    if (file.media) {
        val store = ProfileStore(context)
        val entries = store.scoped(job.owner).offlineDownloads.first()
        val entry = entries.firstOrNull { it.requestId == handle.requestId }
        if (setup.raw) {
            if (entry == null) TorrentOfflineLibrary.registerRaw(context, job.owner, handle, file, hash, onlyIfAbsent = true)
        } else {
            requireNotNull(entry)
            TorrentOfflineLibrary.resolveMetadata(context, job.owner, entry, file, hash)
            store.resolveTorrentEntry(job.owner, handle.requestId, variant, handle.fileType)
        }
    }
    TorrentOfflineDownloads.commitPreparation(context, job, resolved)
    resolved
}
