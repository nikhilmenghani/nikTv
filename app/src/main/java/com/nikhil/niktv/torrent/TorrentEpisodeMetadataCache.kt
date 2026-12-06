package com.nikhil.niktv.torrent

import android.util.AtomicFile
import com.nikhil.niktv.data.TmdbEpisode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Public TMDB data only. Bulk seasons and individual fallbacks share one durable cache. */
internal class TorrentEpisodeMetadataCache(private val directory: File,
    private val now: () -> Long = System::currentTimeMillis) {
    @Serializable private data class Row(val season: Int, val number: Int, val name: String?,
        val overview: String?, val date: String?, val still: String?) {
        fun episode() = TmdbEpisode(season, number, name, overview, date, still)
    }
    @Serializable private data class Probe(val at: Long, val failed: Boolean = false)
    @Serializable private data class Season(val at: Long = 0, val rows: List<Row> = emptyList(),
        val probes: Map<Int, Probe> = emptyMap())
    private val json = Json { ignoreUnknownKeys = true }
    private val locks = ConcurrentHashMap<Pair<Int, Int>, Mutex>()
    private val memory = object : LinkedHashMap<Pair<Int, Int>, Season>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, Season>?) = size > 8
    }
    private fun TmdbEpisode.row() = Row(seasonNumber, episodeNumber, name, overview, airDate, stillUrl)
    private fun file(key: Pair<Int, Int>) = File(directory, "${key.first}-${key.second}.json")
    private fun read(key: Pair<Int, Int>): Season {
        synchronized(memory) { memory[key]?.let { return it } }
        val result = runCatching {
            val path = file(key)
            if (!path.isFile || path.length() > MAX_BYTES) Season()
            else AtomicFile(path).openRead().use { json.decodeFromString<Season>(it.bufferedReader().readText()) }
        }.getOrDefault(Season())
        synchronized(memory) { memory[key] = result }
        return result
    }
    private fun save(key: Pair<Int, Int>, value: Season) {
        synchronized(memory) { memory[key] = value }
        // Cache persistence must never prevent browsing or playing an episode.
        runCatching {
            directory.mkdirs()
            val body = json.encodeToString(value)
            if (body.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return@runCatching
            val target = file(key)
            val atomic = AtomicFile(target)
            val output = atomic.startWrite()
            try { output.write(body.toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
            catch (error: Exception) { atomic.failWrite(output); throw error }
            directory.listFiles { path -> path.extension == "json" }?.sortedByDescending { it.lastModified() }
                ?.drop(64)?.filter { it != target }?.forEach { it.delete() }
        }
    }
    suspend fun season(series: Int, number: Int, fetch: suspend () -> List<TmdbEpisode>): List<TmdbEpisode> = withContext(Dispatchers.IO) {
        val key = series to number
        locks.getOrPut(key) { Mutex() }.withLock {
            val old = read(key)
            if (old.rows.isNotEmpty() && fresh(old.at, SEASON_TTL)) return@withLock old.rows.map { it.episode() }
            val fetched = try { fetch() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (old.rows.isNotEmpty()) return@withLock old.rows.map { it.episode() }
                throw error
            }
            val previous = old.rows.associateBy { it.number }
            val merged = fetched.map { next -> mergeTorrentEpisodeMetadata(previous[next.episodeNumber]?.episode(), next) }
            save(key, old.copy(at = now(), rows = merged.map { it.row() }))
            merged
        }
    }
    suspend fun canProbe(series: Int, episode: TmdbEpisode, force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val key = series to episode.seasonNumber
        locks.getOrPut(key) { Mutex() }.withLock {
            force || read(key).probes[episode.episodeNumber]?.let {
                !fresh(it.at, if (it.failed) FAILURE_TTL else EPISODE_TTL)
            } != false
        }
    }
    /** A failed or sparse single-episode response never erases useful season fields. */
    suspend fun episode(series: Int, original: TmdbEpisode, force: Boolean = false,
        fetch: suspend () -> TmdbEpisode?): TmdbEpisode? = withContext(Dispatchers.IO) {
        val key = series to original.seasonNumber
        locks.getOrPut(key) { Mutex() }.withLock {
            val old = read(key)
            val probe = old.probes[original.episodeNumber]
            if (!force && probe != null && fresh(probe.at, if (probe.failed) FAILURE_TTL else EPISODE_TTL))
                return@withLock old.rows.firstOrNull { it.number == original.episodeNumber }?.episode() ?: original
            var failed = false
            val fresh = try { fetch() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true; null }
            val previous = old.rows.firstOrNull { it.number == original.episodeNumber }?.episode() ?: original
            val result = fresh?.takeIf { it.seasonNumber == original.seasonNumber && it.episodeNumber == original.episodeNumber }
                ?.let { mergeTorrentEpisodeMetadata(previous, it) } ?: previous
            val rows = if (old.rows.any { it.number == original.episodeNumber }) old.rows.map {
                if (it.number == original.episodeNumber) result.row() else it
            } else old.rows + result.row()
            save(key, old.copy(rows = rows,
                probes = old.probes + (original.episodeNumber to Probe(now(), failed))))
            result
        }
    }
    private fun fresh(at: Long, ttl: Long) = at > 0 && (now() - at) in 0 until ttl
    private companion object {
        const val SEASON_TTL = 6 * 60 * 60_000L
        const val EPISODE_TTL = 24 * 60 * 60_000L
        const val FAILURE_TTL = 10 * 60_000L
        const val MAX_BYTES = 24 * 1024 * 1024L
    }
}

private val genericEpisodeTitle = Regex("(?i)^episode\\s*#?\\s*\\d+$")
internal fun torrentEpisodeNeedsMetadata(episode: TmdbEpisode) = episode.stillUrl.isNullOrBlank() ||
    episode.name.isNullOrBlank() || genericEpisodeTitle.matches(episode.name.trim())

internal fun mergeTorrentEpisodeMetadata(old: TmdbEpisode?, fresh: TmdbEpisode): TmdbEpisode {
    if (old == null) return fresh
    val name = fresh.name?.takeIf { it.isNotBlank() && !genericEpisodeTitle.matches(it.trim()) }
        ?: old.name?.takeIf { it.isNotBlank() } ?: fresh.name
    return fresh.copy(name = name, overview = fresh.overview?.takeIf { it.isNotBlank() } ?: old.overview,
        airDate = fresh.airDate?.takeIf { it.isNotBlank() } ?: old.airDate,
        stillUrl = fresh.stillUrl?.takeIf { it.isNotBlank() } ?: old.stillUrl)
}
