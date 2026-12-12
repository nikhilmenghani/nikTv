package com.nikhil.niktv.torrent

import android.content.Context
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DiscoveryCard
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException

/** Preparation and full downloads share the same native session budget. */
internal object TorrentDownloadSlots { val slots = Semaphore(2) }

internal fun torrentDownloadWorkerMayUpdate(job: TorrentDownloadJob, generation: Long): Boolean =
    job.generation == generation && job.state !in setOf("paused", "stopped", "cancelled", "complete")

internal fun torrentDownloadWorkerMayPublish(job: TorrentDownloadJob, generation: Long): Boolean =
    job.generation == generation && job.state !in setOf("paused", "stopped", "cancelled")

internal fun torrentSeriesChildMayRun(job: TorrentDownloadJob, parent: SeriesDownloadJob?, activeAccount: String?): Boolean =
    job.parentJobId == null || (parent != null && parent.id == job.parentJobId && parent.owner == job.owner &&
        parent.owner.accountId == activeAccount && parent.backend == SeriesDownloadBackend.TORRENT && parent.runnable &&
        parent.manifestComplete && parent.episodes.any { it.media.id == job.identity && it.state != SeriesDownloadEpisodeState.COMPLETE &&
            (it.requestId.isBlank() || it.requestId == TorrentOfflineDownloads.PREFIX + job.id) })

/** A relative Downloads child only; never accept traversal, empty segments or an absolute path. */
internal fun validatedTorrentDownloadDirectory(value: String): String {
    require(value.length in 1..1024 && '\\' !in value && !value.startsWith('/') && !value.endsWith('/'))
    val parts = value.split('/')
    require(parts.first() == "NikTV" && parts.all { segment ->
        segment.isNotBlank() && segment !in setOf(".", "..") && segment.length <= 160 &&
            segment.none { it.code < 32 || it in ":*?\"<>|" }
    }) { "Choose a folder inside Downloads/NikTV" }
    return value
}

/** A failed season cannot turn an incomplete manifest into an apparently complete series. */
internal suspend fun torrentSeriesManifest(seasons: List<Int>, load: suspend (Int) -> List<TmdbEpisode>): Map<Int, List<TmdbEpisode>> {
    val ordered = seasons.filter { it > 0 }.distinct().sorted()
    require(ordered.isNotEmpty()) { "No available seasons were found" }
    require(ordered.size <= 1_000) { "This series has too many seasons to queue at once" }
    val complete = linkedMapOf<Int, List<TmdbEpisode>>()
    var count = 0
    for (season in ordered) {
        currentCoroutineContext().ensureActive()
        val rows = load(season).filter { it.seasonNumber == season && it.episodeNumber > 0 }
            .distinctBy { it.episodeNumber }.sortedBy { it.episodeNumber }
        count += rows.size
        require(count <= 50_000) { "This series is too large to queue at once" }
        complete[season] = rows
    }
    require(count > 0) { "No available episodes were found" }
    return complete
}

internal data class TorrentSeriesSourceMetadata(val source: TorrentSource, val files: List<TorrentVideoFile>, val infoHash: String?)
internal data class TorrentSeriesSelection(val source: TorrentSource, val file: TorrentVideoFile, val infoHash: String?)

internal suspend fun selectTorrentSeriesSource(candidates: List<TorrentSource>, episode: TmdbEpisode,
    inspect: suspend (TorrentSource) -> TorrentSeriesSourceMetadata): TorrentSeriesSelection {
    if (candidates.isEmpty()) throw IOException("No seeded torrent was found for this episode")
    for (candidate in candidates) {
        currentCoroutineContext().ensureActive()
        val (source, files, hash) = try { inspect(candidate) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { continue }
        val file = if (source.addon != null) selectStremioTorrentFile(files, source.addon, episode)
            else selectTorrentEpisodeFile(files.filter { it.media }, episode)
        if (file != null) return TorrentSeriesSelection(source, file, hash)
    }
    throw IOException("The available torrents did not contain a matching episode. Retry or choose a source manually.")
}

/** One manifest and fresh per-episode torrent selection; no viewing ViewModel is retained. */
internal class TorrentSeriesDownloadResolver(
    context: Context,
    private val repository: TorrentSearchRepository = TorrentSearchRepository(),
) {
    private val app = context.applicationContext

    suspend fun enumerate(card: DiscoveryCard, owner: UserScope): List<TmdbEpisode> {
        require(card.series && !card.adult) { "Choose an available series" }
        val complete = torrentSeriesManifest(repository.seasons(card)) { repository.episodes(card, it) }
        val seasons = complete.keys.toList()
        val episodes = complete.values.flatten()
        TorrentOfflineLibrary.rememberSequence(app, owner, card.id, seasons, complete)
        return episodes
    }

    suspend fun start(card: DiscoveryCard, episode: TmdbEpisode, owner: UserScope,
        destinationPath: String, parentJobId: String? = null, onQueued: suspend (OfflineDownloadHandle) -> Unit = {}): OfflineDownloadHandle =
        withContext(Dispatchers.IO) {
            require(card.series && !card.adult && episode.seasonNumber > 0 && episode.episodeNumber > 0)
            validatedTorrentDownloadDirectory(destinationPath)
            TorrentDownloadSlots.slots.withPermit {
                MyTorrentClubPreferences.load(app)
                StremioAddonPreferences.load(app)
                val snapshot = repository.searchSources(card, episode)
                val candidates = torrentPrefetchCandidates(snapshot, preferredQuality = null, preferSameQuality = false)
                    .filter { it.playable && it.addon?.url == null }
                val selection = selectTorrentSeriesSource(candidates, episode) { candidate ->
                    val source = repository.resolveSource(candidate)
                    val options = TorrentDownloadWorker.regressionOptions.takeIf {
                        com.nikhil.niktv.BuildConfig.DEBUG && app.packageName.endsWith(".regression")
                    } ?: TorrentEngineOptions(downloadLimitBytesPerSecond = 256 * 1024)
                    val engine = TorrentStreamEngine(app, options)
                    try {
                        val files = engine.prepare(source.source)
                        TorrentSeriesSourceMetadata(source, files, engine.sourceInfoHash ?: source.infoHash)
                    } finally { withContext(NonCancellable) { engine.closeAndAwait() } }
                }
                // Enqueue may already have created a durable child if WorkManager times out.
                // Another source must never start once registration has begun.
                val (source, file, hash) = selection
                currentCoroutineContext().ensureActive()
                var handle: OfflineDownloadHandle? = null
                try {
                    withContext(NonCancellable) {
                        val queued = TorrentOfflineDownloads.enqueue(app, torrentOfflineMediaId(card, episode),
                            "${card.title} · S${episode.seasonNumber}:E${episode.episodeNumber}",
                            torrentDownloadInput(source, source.source), file.index, file.name, file.sizeBytes, owner,
                            destinationPath = destinationPath, publicationName =
                                "S%02dE%02d - %s.%s".format(episode.seasonNumber, episode.episodeNumber,
                                    episode.name.orEmpty().ifBlank { card.title }, file.name.substringAfterLast('.', "mp4")),
                            parentJobId = parentJobId)
                        handle = queued
                        onQueued(queued)
                        TorrentOfflineLibrary.register(app, owner, queued, card, episode, file, hash, seriesChild = parentJobId != null)
                    }
                    currentCoroutineContext().ensureActive()
                    requireNotNull(handle)
                } catch (failure: Exception) {
                    handle?.let { withContext(NonCancellable) { TorrentOfflineDownloads.pause(app, it.requestId, owner) } }
                    throw failure
                }
            }
        }
}
