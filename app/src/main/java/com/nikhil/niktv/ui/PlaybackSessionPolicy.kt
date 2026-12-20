package com.nikhil.niktv.ui

import com.nikhil.niktv.model.EpisodeSeasonCache
import com.nikhil.niktv.model.MediaItem

/** Refresh provider references without overwriting either the raw or TMDB titles. */
internal fun EpisodeSeasonCache.repairProviderRecord(old: MediaItem, fresh: MediaItem): EpisodeSeasonCache {
    if (episodes.none { it.id == old.id } || old.id != fresh.id && episodes.any { it.id == fresh.id }) return this
    fun repair(rows: List<MediaItem>) = rows.map { row ->
        if (row.id != old.id) row else row.copy(id = fresh.id, command = fresh.command,
            portalEpisodeId = fresh.portalEpisodeId, portalSeasonId = fresh.portalSeasonId,
            portalCategoryId = fresh.portalCategoryId, streamType = fresh.streamType)
    }
    return copy(episodes = repair(episodes), iptvEpisodes = repair(iptvEpisodes))
}

internal const val MAX_DECODER_RECOVERIES = 3
internal fun allowDecoderRecovery(attempts: Int): Boolean = attempts < MAX_DECODER_RECOVERIES

/** Only a decoder failure can reuse the resolved URL. Network/startup failures
 * need provider Retry, which refreshes the source and resets the decoder too. */
internal fun retryWithoutRefreshingSource(errorCode: Int?, decoderFailure: Boolean, startupTimedOut: Boolean): Boolean =
    decoderFailure && !startupTimedOut && errorCode !in setOf(
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)

/** Historical failures influence order; only failures in this session exclude candidates. */
internal fun decoderCandidateOrder(names: List<String>, failed: Set<String>, preferSoftware: Boolean): List<String> {
    val remaining = names.filterNot { it.lowercase() in failed }
    return if (!preferSoftware) remaining else remaining.sortedBy {
        val name = it.lowercase()
        if (name.startsWith("omx.google.") || name.startsWith("c2.android.")) 0 else 1
    }
}

/** A past failure cannot permanently remove hardware from later episodes/sources.
 * Only failures in this playback session exclude a candidate. This also lets the
 * hardware decoder recover after sleep or a transient seek failure. */
@Suppress("UNUSED_PARAMETER")
internal fun iptvDecoderCandidateOrder(names: List<String>, historicalFailures: Set<String>, sessionFailures: Set<String>,
    preferSoftware: Boolean, live: Boolean = false) =
    decoderCandidateOrder(names, sessionFailures, preferSoftware = false)

/** ExoPlayer can reach READY with audio only when its selector has exhausted all
 * video codecs. Audio-only files are valid; an undecodable video track is not. */
internal fun videoDecoderUnavailable(tracks: androidx.media3.common.Tracks): Boolean {
    val video = tracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }
    return video.isNotEmpty() && video.none { it.isSelected } && video.none { it.isSupported }
}

private val decoderFailurePattern = Regex("(?:decoder failed|decoder init failed):\\s*([^,\\s]+)", RegexOption.IGNORE_CASE)
internal fun decoderFailureName(message: String): String? = decoderFailurePattern.findAll(message)
    .map { it.groupValues[1] }.firstOrNull { !it.startsWith("[") }

/** Only a completion event can advance; timeline estimates while paused/seeking cannot. */
internal class EpisodeCompletionGate {
    private var completed = false
    fun claim(ended: Boolean, requested: Boolean, hasNext: Boolean, cancelled: Boolean): Boolean {
        if (completed || !ended || !requested || !hasNext || cancelled) return false
        completed = true
        return true
    }
}

/** Count only eligible foreground/startup time, not user pauses or focus loss. */
internal class PlaybackStartupDeadline(private val limitMillis: Long = 25_000L,
    private val maximumMillis: Long = limitMillis) {
    private var sampledAt: Long? = null
    private var elapsed = 0L
    private var lastProgressAt = 0L
    private var highWater = 0L
    fun expired(now: Long, eligible: Boolean, ready: Boolean, downloaded: Long = 0L): Boolean {
        if (ready) { sampledAt = null; elapsed = 0L; lastProgressAt = 0L; highWater = 0L; return false }
        if (!eligible) { sampledAt = null; return false }
        sampledAt?.let { elapsed += (now - it).coerceAtLeast(0L) }
        sampledAt = now
        if (downloaded > highWater) {
            highWater = downloaded
            lastProgressAt = elapsed
        }
        return elapsed >= maximumMillis || elapsed - lastProgressAt >= limitMillis
    }
}

/** Suppression never overwrites explicit user intent. */
internal class PlaybackAudioIntent {
    var requested = true
        private set
    var suppressed = false
        private set
    var ducked = false
        private set
    val shouldPlay get() = requested && !suppressed
    fun userRequest(play: Boolean) { requested = play }
    fun transientLoss(duck: Boolean = false) { ducked = duck; suppressed = !duck }
    fun gain() { suppressed = false; ducked = false }
    fun permanentLoss() { requested = false; suppressed = false; ducked = false }
    fun noisy() = permanentLoss()
}

/** Initialization failures and hardware crashes still exclude the codec immediately. */
internal fun recreateSoftwareDecoderOnce(error: Throwable, decoder: String): Boolean {
    val name = decoder.lowercase()
    return (name.startsWith("c2.android.") || name.startsWith("omx.google.")) &&
        generateSequence(error) { it.cause }.filterIsInstance<androidx.media3.common.PlaybackException>()
            .any { it.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED }
}

/** Failed candidates are bounded and isolated to one committed playback session. */
internal class DecoderSessionFailures(private val maxSessions: Int = 8) {
    private class Failures {
        val excluded = mutableSetOf<String>()
        val recreated = mutableSetOf<String>()
    }
    private val bySession = linkedMapOf<String, Failures>()
    @Synchronized fun record(session: String, decoder: String, retryRuntimeOnce: Boolean = false) {
        val failures = bySession.getOrPut(session) { Failures() }
        val name = decoder.lowercase()
        // A software codec can have a broken instance after flushing a seek. Give
        // it one fresh instance before excluding what may be the last usable codec.
        if (!retryRuntimeOnce || !failures.recreated.add(name)) failures.excluded.add(name)
        while (bySession.size > maxSessions) bySession.remove(bySession.keys.first())
    }
    @Synchronized fun failed(session: String): Set<String> = bySession[session]?.excluded?.toSet().orEmpty()
}

internal fun adjacentQueueIndex(index: Int, size: Int, delta: Int, wrap: Boolean): Int? {
    if (size <= 1 || index !in 0 until size) return null
    val target = index + delta
    return if (target in 0 until size) target else if (wrap) Math.floorMod(target, size) else null
}

internal fun samePlaybackAttempt(current: com.nikhil.niktv.model.PlayingMedia, expected: com.nikhil.niktv.model.PlayingMedia): Boolean =
    current.media.id == expected.media.id && current.url == expected.url && current.playbackAttemptId == expected.playbackAttemptId

/** A refreshed file can have a different ID, or be outside the cached page. */
internal fun resolvedEpisodeQueue(
    queue: List<com.nikhil.niktv.model.MediaItem>,
    requested: com.nikhil.niktv.model.MediaItem,
    resolved: com.nikhil.niktv.model.MediaItem
): List<com.nikhil.niktv.model.MediaItem> {
    if (requested == resolved && queue.any { it.id == resolved.id }) return queue
    return queue.filterNot { it.id == requested.id || it.id == resolved.id } + resolved
}

/** Keep pages/metadata that arrived while a selection was resolving in the same context. */
internal fun reconcilePlaybackQueueSnapshot(
    supplied: List<com.nikhil.niktv.model.MediaItem>,
    current: List<com.nikhil.niktv.model.MediaItem>,
    selectedId: String
): List<com.nikhil.niktv.model.MediaItem> {
    if (supplied.isEmpty() || current.none { it.id == selectedId }) return supplied
    val currentIds = current.mapTo(mutableSetOf()) { it.id }
    return if (supplied.all { it.id in currentIds }) current else supplied
}
