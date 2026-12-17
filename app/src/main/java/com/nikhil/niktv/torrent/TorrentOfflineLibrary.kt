package com.nikhil.niktv.torrent

import android.content.Context
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

internal const val TORRENT_OFFLINE_PROFILE = "torrents"

@Serializable
internal data class TorrentOfflineEpisode(val season: Int, val number: Int, val name: String?, val date: String?, val still: String?) {
    fun episode() = TmdbEpisode(season, number, name, null, date, still)
}
@Serializable
internal data class TorrentOfflineSequence(val seasons: List<Int> = emptyList(),
    val completeSeasons: Set<Int> = emptySet(), val episodes: List<TorrentOfflineEpisode> = emptyList())

internal fun torrentOfflineMediaId(card: DiscoveryCard, episode: TmdbEpisode?): String {
    require(!card.series || episode != null) { "Choose an episode first." }
    return if (card.series && episode != null) "torrent:tmdb:${card.id}:${episode.seasonNumber}:${episode.episodeNumber}"
        else "torrent:tmdb:movie:${card.id}"
}

/** A title identifies what to watch. The swarm and file index identify which bytes to save. */
internal fun torrentFileVariant(hash: String?, input: String, index: Int): String {
    val swarm = validatedTorrentHash(hash) ?: torrentMagnetHash(input)
        ?: MessageDigest.getInstance("SHA-256").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }
    return "$swarm:$index"
}

internal suspend fun matchingTorrentDownload(
    entries: List<OfflineMediaDownload>, mediaId: String, variant: String,
    legacyVariant: suspend (OfflineMediaDownload) -> String?
): OfflineMediaDownload? {
    val candidates = entries.filter { it.profileKey == TORRENT_OFFLINE_PROFILE && it.media.id == mediaId &&
        it.requestId.startsWith(TorrentOfflineDownloads.PREFIX) }
    return candidates.firstOrNull { it.torrentVariant == variant }
        ?: candidates.firstOrNull { it.torrentVariant == null && legacyVariant(it) == variant }
}

internal fun torrentOfflineMatches(entry: OfflineMediaDownload, card: DiscoveryCard, episode: TmdbEpisode?): Boolean =
    entry.profileKey == TORRENT_OFFLINE_PROFILE && entry.media.id == torrentOfflineMediaId(card, episode) &&
        entry.catalogType == (if (card.series) CatalogType.SERIES else CatalogType.MOVIES)

/** Device-local presentation metadata. A completed file is never advertised to another device. */
internal object TorrentOfflineLibrary {
    private val json = Json { ignoreUnknownKeys = true }
    private const val PREFERENCES = "torrent_offline_metadata_v1"
    private val sequenceEdits = Mutex()
    private fun key(owner: UserScope, request: String): String = MessageDigest.getInstance("SHA-256")
        .digest("${owner.accountId}|${owner.profileId}|$request".toByteArray())
        .joinToString("") { "%02x".format(it) }

    suspend fun clearUnfinishedStreams(context: Context, owner: UserScope, entry: TorrentLibraryEntry) =
        withContext(Dispatchers.IO) {
            val store = ProfileStore(context)
            val cacheOwner = "${owner.accountId}|${owner.profileId}"
            val card = entry.card
            val episode = entry.tmdbEpisode
            val id = card?.takeIf { !it.series || episode != null }?.let { torrentOfflineMediaId(it, episode) }
            val pending = store.scoped(owner).offlineDownloads.first().filter { row ->
                if (row.profileKey != TORRENT_OFFLINE_PROFILE || !row.requestId.startsWith(TorrentOfflineDownloads.PREFIX)) return@filter false
                if (id != null && row.media.id != id) return@filter false
                if (id == null && (card != null || metadata(context, owner, row)?.key != entry.key)) return@filter false
                val job = TorrentOfflineDownloads.load(context, row.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))
                job != null && job.owner == owner && job.streamCacheKey != null && job.state in setOf("paused", "stopped")
            }
            store.deleteOfflineFiles(pending, owner) { row ->
                TorrentOfflineDownloads.removeForOwner(context, row.requestId, owner, unfinishedStreamOnly = true)
            }
            // Include a pre-journal cache, or a separate playback cache for an explicit download.
            val hash = entry.infoHash ?: return@withContext
            val name = entry.fileName ?: return@withContext
            val size = entry.sizeBytes ?: return@withContext
            TorrentStreamCache.clearPlayedFile(context, cacheOwner, hash, name, size)
        }

    suspend fun legacyVariant(context: Context, owner: UserScope, entry: OfflineMediaDownload): String? =
        withContext(Dispatchers.IO) {
            val job = TorrentOfflineDownloads.load(context, entry.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))
                ?.takeIf { it.owner == owner } ?: return@withContext null
            torrentFileVariant(metadata(context, owner, entry)?.infoHash, job.source, job.fileIndex)
        }

    suspend fun register(context: Context, owner: UserScope, handle: OfflineDownloadHandle,
        card: DiscoveryCard, episode: TmdbEpisode?, file: TorrentVideoFile, infoHash: String?, alternateTarget: AlternateSourceTarget? = null,
        seriesChild: Boolean = false, torrentVariant: String? = null, onlyIfAbsent: Boolean = false): OfflineMediaDownload = withContext(Dispatchers.IO) {
        val metadata = torrentLibraryEntry(card, episode, file, infoHash)
        val title = if (episode == null) card.title else "${card.title} · S${episode.seasonNumber}:E${episode.episodeNumber} · ${episode.name.orEmpty()}"
        val media = card.media.copy(id = torrentOfflineMediaId(card, episode), title = title,
            logo = episode?.stillUrl ?: card.poster, command = null, externalTmdbId = card.id,
            seasonNumber = episode?.seasonNumber, episodeNumber = episode?.episodeNumber,
            episodeAirDate = episode?.airDate, description = episode?.overview ?: card.overview)
        val profile = ProfileStore(context)
        // A pre-variant torrent or managed series child may still own the plain title key.
        val slot = if (seriesChild || handle.requestId.startsWith(TorrentOfflineDownloads.PREFIX)) torrentVariant else {
            val copies = profile.scoped(owner).offlineDownloads.first().filter { torrentOfflineMatches(it, card, episode) }
            val server = copies.firstOrNull { !it.requestId.startsWith(TorrentOfflineDownloads.PREFIX) }
            if (server != null) server.torrentVariant else if (copies.any { it.torrentVariant == null }) "server" else null
        }
        val entry = OfflineMediaDownload(requestId = handle.requestId, downloadId = handle.downloadId, profileKey = TORRENT_OFFLINE_PROFILE,
            catalogType = if (card.series) CatalogType.SERIES else CatalogType.MOVIES, media = media,
            series = card.media.takeIf { card.series }, fileType = handle.fileType, alternateTarget = alternateTarget, torrentVariant = slot)
        if (seriesChild) check(profile.registerSeriesEpisode(entry, owner)) { "This episode already has another download" }
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val metadataKey = key(owner, handle.requestId)
        // A recovered child has its original durable source metadata, including the infohash.
        if (!seriesChild || !infoHash.isNullOrBlank() || !preferences.contains(metadataKey)) {
            check(preferences.edit().putString(metadataKey, json.encodeToString(metadata)).commit())
        }
        if (!seriesChild) check(profile.upsertOfflineDownload(entry, owner, onlyIfAbsent = onlyIfAbsent))
        entry
    }
    suspend fun registerRaw(context: Context, owner: UserScope, handle: OfflineDownloadHandle,
        file: TorrentVideoFile, infoHash: String?, onlyIfAbsent: Boolean = false): OfflineMediaDownload = withContext(Dispatchers.IO) {
        val metadata = torrentLibraryEntry(file = file, infoHash = infoHash,
            titleFallback = file.name.substringAfterLast('/'))
        val media = MediaItem("torrent:raw:${infoHash.orEmpty()}:${file.index}",
            file.name.substringAfterLast('/'), logo = null, command = null)
        val entry = OfflineMediaDownload(requestId = handle.requestId, profileKey = TORRENT_OFFLINE_PROFILE,
            catalogType = CatalogType.MOVIES, media = media, fileType = handle.fileType)
        check(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString(key(owner, handle.requestId), json.encodeToString(metadata)).commit())
        check(ProfileStore(context).upsertOfflineDownload(entry, owner, onlyIfAbsent = onlyIfAbsent))
        entry
    }

    suspend fun resolveMetadata(context: Context, owner: UserScope, entry: OfflineMediaDownload,
        file: TorrentVideoFile, hash: String?) = withContext(Dispatchers.IO) {
        val updated = requireNotNull(metadata(context, owner, entry)).copy(infoHash = hash,
            fileName = file.name.substringAfterLast('/'), sizeBytes = file.sizeBytes)
        check(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString(key(owner, entry.requestId), json.encodeToString(updated)).commit())
    }

    suspend fun metadata(context: Context, owner: UserScope, entry: OfflineMediaDownload): TorrentLibraryEntry? = withContext(Dispatchers.IO) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(key(owner, entry.requestId), null)
            ?.let { runCatching { json.decodeFromString<TorrentLibraryEntry>(it) }.getOrNull() }
    }

    suspend fun copyMetadata(context: Context, owner: UserScope, old: OfflineMediaDownload, replacement: OfflineMediaDownload) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        prefs.getString(key(owner, old.requestId), null)?.let { value ->
            check(prefs.edit().putString(key(owner, replacement.requestId), value).commit())
        }
    }

    internal fun forgetMetadata(context: Context, owner: UserScope, requests: List<String>) {
        val editor = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
        requests.forEach { editor.remove(key(owner, it)) }
        editor.commit()
    }

    private fun sequenceFile(context: Context, owner: UserScope, id: Int) =
        File(context.filesDir, "torrent_offline_metadata/${key(owner, "series:$id")}.json")

    suspend fun sequence(context: Context, owner: UserScope, id: Int): TorrentOfflineSequence = withContext(Dispatchers.IO) {
        readSequence(sequenceFile(context, owner, id))
    }

    private fun readSequence(file: File): TorrentOfflineSequence = runCatching {
        if (!file.isFile || file.length() > 4L * 1024 * 1024) return@runCatching TorrentOfflineSequence()
        AtomicFile(file).openRead().use { json.decodeFromString<TorrentOfflineSequence>(it.bufferedReader().readText()) }
    }.getOrDefault(TorrentOfflineSequence())

    /** A downloaded subset never defines episode order. Cache complete TMDB seasons separately. */
    suspend fun rememberSequence(context: Context, owner: UserScope, id: Int, seasons: List<Int>,
        complete: Map<Int, List<TmdbEpisode>>) = withContext(Dispatchers.IO) {
        if (complete.isEmpty()) return@withContext
        sequenceEdits.withLock {
            val file = sequenceFile(context, owner, id)
            val old = readSequence(file)
            val rows = old.episodes.filterNot { it.season in complete } + complete.flatMap { (_, episodes) ->
                episodes.take(10_000).map { TorrentOfflineEpisode(it.seasonNumber, it.episodeNumber, it.name?.take(200), it.airDate, it.stillUrl) }
            }
            val next = TorrentOfflineSequence((old.seasons + seasons + complete.keys).distinct().sorted(), old.completeSeasons + complete.keys, rows)
            val encoded = json.encodeToString(next).toByteArray(Charsets.UTF_8)
            if (encoded.size > 4 * 1024 * 1024) return@withLock
            file.parentFile?.mkdirs()
            val atomic = AtomicFile(file)
            val output = atomic.startWrite()
            try { output.write(encoded); atomic.finishWrite(output) }
            catch (error: Exception) { atomic.failWrite(output); throw error }
        }
    }
}
