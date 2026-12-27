package com.nikhil.niktv.ui

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.media.MediaCodecList
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.PlayingMedia
import com.nikhil.niktv.model.MediaItem as NikMedia
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class MultiPlaybackTile(val slot: Int, media: PlayingMedia, initialSize: VideoResizeMode = VideoResizeMode.FIT) {
    var media by mutableStateOf(media)
    var player by mutableStateOf<ExoPlayer?>(null)
    var resolved = media
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var decoder by mutableStateOf("")
    var muted by mutableStateOf(false)
    var gridSize by mutableStateOf(initialSize)
    var subtitleAppearance by mutableStateOf(SubtitleAppearancePreset.STANDARD)
    var captionSupport: MkvSubtitleSeekSupport? = null
    var hasFrame by mutableStateOf(false)
    var refreshOnRetry = true
    var liveMonitor: Job? = null
    var recovery = MultiLiveRecovery()
    @Volatile var playedLive = false
    var mimeHint: String? = null
    var paused by mutableStateOf(!media.playWhenReady)
    var position = media.resumePositionMillis
    var duration = 0L
}

/** Main-thread owner. URLs and players never enter preferences, sync, or shared history. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class MultiPlaybackController(private val context: Context, private val scope: CoroutineScope,
    val mode: MultiPlaybackMode, primary: PlayingMedia, private val environment: MultiPlaybackEnvironment,
    private val onReplacing: (PlayingMedia, Long, Long) -> Unit = { _, _, _ -> }) : ComponentCallbacks2 {
    private var gridSize = if (mode == MultiPlaybackMode.LIVE_GRID) VideoResizeMode.FILL else VideoResizeMode.FIT
    val tiles = mutableStateListOf(MultiPlaybackTile(0, primary, gridSize))
    fun sizeGrid(mode: VideoResizeMode) {
        gridSize = mode
        tiles.forEach { it.gridSize = mode }
    }
    var selected by mutableIntStateOf(0)
    var notice by mutableStateOf<String?>(null)
    private val initialCapacity = minOf(mode.maximum, deviceCapacity())
    private var decoderMaximum = initialCapacity
    private var memoryLimited = false
    private val memoryPauseIntent = mutableMapOf<Int, Boolean>()
    var maximum by mutableIntStateOf(initialCapacity)
        private set
    private val jobs = mutableMapOf<Int, Job>()
    private val requests = MultiPlaybackRequestGate(SystemClock::elapsedRealtime)
    private val resolutions = Mutex()
    private val renewals = MultiLiveRenewalGate()
    private val window = Timeline.Window()
    private var providerRetryAt = 0L
    private var nextSlot = 1
    private var foreground = false
    private var closed = false
    private val codecLimits = mutableMapOf<String, Int>()
    private val activeCodecs = mutableMapOf<Int, String>()
    private val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    init {
        primary.companionMedia.take((maximum - 1).coerceAtLeast(0)).forEach { tiles += MultiPlaybackTile(nextSlot++, it, gridSize) }
        selected = primary.savedCombination?.selectedIndex?.coerceIn(0, tiles.lastIndex) ?: 0
        context.registerComponentCallbacks(this)
    }

    private fun deviceCapacity(): Int = multiPlaybackDeviceCapacity(context)
    private fun providerWait(): String? = (providerRetryAt - SystemClock.elapsedRealtime()).takeIf { it > 0 }?.let {
        "Provider requests paused for ${com.nikhil.niktv.model.providerSearchWaitLabel((it + 999) / 1000)}. Existing streams are unaffected."
    }
    fun admission(): String? {
        providerWait()?.let { return it }
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        return multiPlaybackAdmission(tiles.size, maximum, memory.availMem, memory.threshold,
            runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory()), memory.lowMemory)
    }
    fun add(channel: NikMedia): Int? {
        if (closed) return null
        tiles.firstOrNull { it.media.catalogType == CatalogType.LIVE_TV && it.media.media.id == channel.id }?.let {
            select(it.slot); notice = "This channel is already open."; return it.slot
        }
        admission()?.let { notice = it; return null }
        val tile = MultiPlaybackTile(nextSlot++, PlayingMedia(channel, "", CatalogType.LIVE_TV), gridSize)
        tiles += tile
        start(tile, fresh = true)
        return tile.slot
    }
    fun replace(slot: Int, item: NikMedia) {
        if (closed) return
        val tile = tiles.firstOrNull { it.slot == slot } ?: return
        if (tile.loading) return
        providerWait()?.let { notice = it; return }
        if (!requests.begin(slot)) return
        tile.loading = true
        val previous = tile.media
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val resolved = resolutions.withLock {
                    providerWait()?.let { error(it) }
                    environment.resolveMedia(previous, item)
                }
                ensureActive()
                if (!foreground || closed || tile !in tiles) return@launch
                // Channel resolution only returns the stream. Keep its local neighbours
                // available for the next double tap, without retaining another category.
                val source = if (previous.catalogType == CatalogType.LIVE_TV && resolved.episodeQueue.isEmpty() &&
                    previous.episodeQueue.any { it.id == item.id }
                ) resolved.copy(episodeQueue = previous.episodeQueue) else resolved
                onReplacing(previous, tile.player?.currentPosition ?: tile.position, tile.player?.duration?.coerceAtLeast(0) ?: tile.duration)
                release(tile)
                tile.media = source; tile.resolved = source; tile.position = source.resumePositionMillis
                tile.paused = false; tile.mimeHint = null
                tile.playedLive = false; tile.recovery = MultiLiveRecovery()
                jobs.remove(slot); start(tile, fresh = false)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                com.nikhil.niktv.data.portalSearchRetryAfterSeconds(failure)?.let { providerRetryAt = SystemClock.elapsedRealtime() + it * 1000 }
                notice = providerWait() ?: "Could not change media. Existing playback is retained."
            } finally {
                if (jobs[slot] === coroutineContext[Job]) { jobs.remove(slot); tile.loading = false }
                requests.finish(slot)
            }
        }
        jobs[slot] = job; job.start()
    }
    fun select(slot: Int) { if (!closed && tiles.any { it.slot == slot }) { selected = slot; updateAudio() } }
    private fun updateAudio() {
        tiles.forEach { tile -> tile.player?.apply {
            volume = if (tile.slot == selected && !tile.muted) 1f else 0f
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), tile.slot == selected)
        } }
    }
    fun toggleMute(slot: Int) {
        if (closed) return
        val tile = tiles.firstOrNull { it.slot == slot } ?: return
        tile.muted = !tile.muted; updateAudio()
    }
    fun restart(slot: Int) {
        if (closed) return
        val tile = tiles.firstOrNull { it.slot == slot } ?: return
        if (tile.media.catalogType == CatalogType.LIVE_TV) return
        tile.position = 0; tile.paused = false
        tile.player?.apply { seekTo(0); playWhenReady = true }
    }
    fun togglePause(slot: Int) {
        if (closed) return
        val tile = tiles.firstOrNull { it.slot == slot } ?: return
        tile.paused = !tile.paused
        if (tile.player == null && !tile.paused) start(tile, fresh = false)
        else tile.player?.playWhenReady = !tile.paused
    }
    fun retry(slot: Int) {
        if (closed) return
        val tile = tiles.firstOrNull { it.slot == slot } ?: return
        if (tile.loading) return
        if (tile.player == null && tiles.count { it.player != null || it.loading } >= maximum) {
            notice = "Decoder capacity reached. Remove another channel before retrying."; return
        }
        val fresh = tile.media.catalogType == CatalogType.LIVE_TV && tile.refreshOnRetry
        if (fresh) providerWait()?.let { notice = it; return }
        tile.recovery = MultiLiveRecovery()
        start(tile, fresh = fresh)
    }
    fun remove(slot: Int) {
        if (closed) return
        if (slot == 0) return
        val tile = tiles.firstOrNull { it.slot == slot } ?: return
        jobs.remove(slot)?.cancel(); requests.forget(slot); release(tile); tiles.remove(tile)
        if (selected == slot) select(tiles.last().slot)
    }
    private fun release(tile: MultiPlaybackTile) {
        tile.liveMonitor?.cancel()
        tile.liveMonitor = null
        tile.captionSupport?.close(); tile.captionSupport = null
        val player = tile.player ?: return
        tile.position = player.currentPosition.coerceAtLeast(0)
        tile.duration = player.duration.coerceAtLeast(0)
        tile.player = null; activeCodecs.remove(tile.slot)
        player.release()
    }
    // Check the retained players in place. A healthy pane needs no provider call on return.
    fun onGridRestored() {
        tiles.filter { it.slot != selected && it.liveMonitor != null }.forEach { tile ->
            tile.player?.let { checkLive(tile, it, returning = true) }
        }
    }

    private fun monitorLive(tile: MultiPlaybackTile, player: ExoPlayer) {
        tile.recovery.started(SystemClock.elapsedRealtime())
        tile.liveMonitor = scope.launch {
            while (tile.player === player && foreground && !closed) {
                delay(2_000)
                checkLive(tile, player, returning = false)
            }
        }
    }

    private fun checkLive(tile: MultiPlaybackTile, player: ExoPlayer, returning: Boolean) {
        if (tile.player !== player || !foreground || closed || tile.error != null) return
        val timeline = player.currentTimeline
        val offset = if (timeline.isEmpty) 0L else
            timeline.getWindow(player.currentMediaItemIndex, window).positionInFirstPeriodMs
        val wait = providerWait()
        when (tile.recovery.check(SystemClock.elapsedRealtime(), liveRecoveryPosition(player.currentPosition, offset),
            playing = player.isPlaying && tile.hasFrame,
            stopped = player.playerError != null || player.playbackState == Player.STATE_ENDED,
            blocked = tile.paused || tile.slot in jobs, returning = returning, providerPaused = wait != null)) {
            MultiLiveRecovery.Action.WAIT -> Unit
            MultiLiveRecovery.Action.STOP -> {
                tile.loading = false
                tile.refreshOnRetry = true
                tile.error = wait ?: "Channel stopped responding. Retry this channel."
                release(tile)
            }
            MultiLiveRecovery.Action.REJOIN -> {
                // Force a new playlist at the live default, without a Stalker create_link request.
                tile.loading = true
                tile.hasFrame = false
                player.currentMediaItem?.let { player.setMediaItem(it) }
                player.prepare()
            }
            MultiLiveRecovery.Action.RENEW -> start(tile, fresh = true, automatic = true)
        }
    }

    private fun start(tile: MultiPlaybackTile, fresh: Boolean, automatic: Boolean = false) {
        if (!foreground || closed || tile !in tiles || tile.slot in jobs) return
        if (tile.slot != 0) {
            val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            val runtime = Runtime.getRuntime()
            val refusal = multiPlaybackAdmission(tiles.count { it !== tile && (it.player != null || it.loading) }, maximum,
                memory.availMem, memory.threshold, runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory()), memory.lowMemory)
            if (refusal != null) { tile.error = refusal; tile.paused = true; tile.loading = false; notice = refusal; return }
        }
        if (fresh && !requests.begin(tile.slot)) return
        tile.loading = true; tile.error = null; tile.hasFrame = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                release(tile)
                val source = if (fresh) resolutions.withLock {
                    if (automatic) delay(renewals.remaining(SystemClock.elapsedRealtime()))
                    providerWait()?.let { error(it) }
                    if (automatic) renewals.record(SystemClock.elapsedRealtime())
                    environment.resolveChannel(tile.media.media)
                } else tile.resolved
                ensureActive()
                if (closed || !foreground || tile !in tiles) return@launch
                check(source.url.isNotBlank()) { "No playback link was returned." }
                if (fresh && tile.media.userScope != source.userScope && source.userScope != null) {
                    tile.media = tile.media.copy(userScope = source.userScope)
                }
                tile.resolved = source
                val live = source.catalogType == CatalogType.LIVE_TV
                val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(source.streamRequestHeaders)
                    .setConnectTimeoutMs(12_000).setReadTimeoutMs(15_000)
                val data = DefaultDataSource.Factory(context, http)
                val captionRecovery = SparseSubtitleCueRecovery()
                val captionSeek = MkvSubtitleSeekSupport(captionRecovery)
                tile.captionSupport = captionSeek
                captionSeek.configureSource(android.net.Uri.parse(source.url), data)
                val detectedMime = java.util.concurrent.atomic.AtomicReference<String?>()
                var correctedMime = false
                val sources = DefaultMediaSourceFactory(androidx.media3.datasource.DataSource.Factory {
                    ManifestMimeDataSource(data.createDataSource(), android.net.Uri.parse(source.url), detectedMime::set)
                }, captionSeek.extractorsFactory).withStreamDrm(source.streamDrm)
                    .setLoadErrorHandlingPolicy(if (live) LiveSegmentLoadErrorPolicy(1) { tile.playedLive }
                        else androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(1))
                val selector = MediaCodecSelector { mime, secure, tunneling ->
                    val infos = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                    if (mime.startsWith("video/")) infos.filter { it.hardwareAccelerated && !it.softwareOnly } else infos
                }
                val renderers = CaptionSeekRenderersFactory(context, captionRecovery).setMediaCodecSelector(selector).setEnableDecoderFallback(false)
                val player = ExoPlayer.Builder(context, renderers)
                    .setMediaSourceFactory(sources)
                    .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(1_500, if (live) 18_000 else 8_000, 500, 1_000)
                        .setTargetBufferBytes(8 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
                    .build()
                tile.player = player
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(1280, 720).setMaxVideoBitrate(2_500_000).build()
                player.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        if (tile.player !== player) return
                        tile.hasFrame = true
                        if (live) tile.playedLive = true
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        if (tile.player !== player) return
                        tile.loading = state == Player.STATE_BUFFERING
                        if (state == Player.STATE_ENDED && tile.liveMonitor != null && !tile.paused) tile.loading = true
                        if (state == Player.STATE_ENDED && tile.media.catalogType == CatalogType.SERIES) {
                            tile.media.nextEpisode?.let { next -> scope.launch { replace(tile.slot, next) } }
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        if (tile.player !== player) return
                        val causes = generateSequence<Throwable>(error) { it.cause }.take(10).toList()
                        val http = causes.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                        val status = http?.responseCode
                        val retryAfter = http?.headerFields?.entries?.firstOrNull { it.key.equals("Retry-After", true) }
                            ?.value?.firstOrNull()?.let { com.nikhil.niktv.data.providerRetryAfterSeconds(it) }
                        if (live && (status == 429 || retryAfter != null)) {
                            val seconds = retryAfter ?: 60L
                            val now = SystemClock.elapsedRealtime()
                            providerRetryAt = maxOf(providerRetryAt, now + seconds.coerceAtMost((Long.MAX_VALUE - now) / 1000) * 1000)
                            notice = providerWait()
                        }
                        val mime = detectedMime.get()
                        val currentItem = player.currentMediaItem
                        if (http == null && !correctedMime && mime != null && currentItem != null && currentItem.localConfiguration?.mimeType != mime) {
                            // The response already opened identifies an opaque HLS/DASH URL. No HEAD or link refresh.
                            correctedMime = true; tile.mimeHint = mime; tile.loading = true
                            player.setMediaItem(currentItem.buildUpon().setMimeType(mime).build(),
                                if (live) C.TIME_UNSET else tile.position)
                            player.prepare(); return
                        }
                        val decoderFailure = error.errorCode in 4000..4999
                        if (tile.liveMonitor != null && !tile.paused && providerWait() == null &&
                            canRecoverMultiLive(tile.playedLive, error.errorCode, status, causes.any {
                                it is androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistStuckException ||
                                    it is androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistResetException
                            })) {
                            tile.loading = true
                            return
                        }
                        tile.refreshOnRetry = !decoderFailure
                        tile.error = providerWait() ?: if (decoderFailure) "Decoder capacity or format is unsupported. Remove a stream or return to single playback."
                            else "Stream stopped. Retry this tile for a fresh link; other streams will continue."
                        tile.loading = false
                        scope.launch {
                            if (tile.player !== player) return@launch
                            if (decoderFailure) {
                                decoderMaximum = minOf(decoderMaximum, (tiles.count { it.player != null } - 1).coerceAtLeast(1))
                                maximum = minOf(maximum, decoderMaximum)
                            }
                            release(tile)
                        }
                    }
                })
                player.addAnalyticsListener(object : AnalyticsListener {
                    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                        initializedTimestampMs: Long, initializationDurationMs: Long) {
                        if (tile.player !== player) return
                        activeCodecs[tile.slot] = decoderName; tile.decoder = decoderName
                        val limit = codecLimits.getOrPut(decoderName) {
                            runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.first { it.name == decoderName }
                                .getCapabilitiesForType(player.videoFormat?.sampleMimeType ?: MimeTypes.VIDEO_H264).maxSupportedInstances }.getOrDefault(1)
                        }
                        if (activeCodecs.values.count { it == decoderName } > limit) {
                            decoderMaximum = minOf(decoderMaximum, (activeCodecs.size - 1).coerceAtLeast(1))
                            maximum = minOf(maximum, decoderMaximum)
                            tile.refreshOnRetry = false
                            tile.error = "Hardware decoder limit reached. Remove another stream before retrying."
                            scope.launch { if (tile.player === player) { release(tile); tile.loading = false } }
                        }
                    }
                })
                val item = MediaItem.Builder().setUri(source.url)
                    .apply { if (live) setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(10_000).build()) }
                    .setMimeType(tile.mimeHint ?: playbackMimeType(source.playbackFormat, source.url))
                    .withStreamDrm(source.streamDrm, source.streamRequestHeaders).build()
                player.setMediaItem(item, if (live) C.TIME_UNSET else tile.position)
                if (source.catalogType == CatalogType.LIVE_TV) monitorLive(tile, player)
                updateAudio(); player.playWhenReady = !tile.paused; player.prepare()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                // Do not log signed URLs or retry auth/rate-limit/provider rejections automatically.
                com.nikhil.niktv.data.portalSearchRetryAfterSeconds(failure)?.let {
                    providerRetryAt = SystemClock.elapsedRealtime() + it * 1000
                    notice = providerWait()
                }
                tile.error = providerWait() ?: "Could not prepare this stream. Check portal diagnostics, then retry this tile."
                release(tile)
            } finally {
                // A cancelled resolver may finish after foreground return has already
                // started a new player for this slot. Only its owner may clear that job.
                if (jobs[tile.slot] === coroutineContext[Job]) {
                    jobs.remove(tile.slot)
                    if (tile.player == null) tile.loading = false
                }
                if (fresh) requests.finish(tile.slot)
            }
        }
        jobs[tile.slot] = job
        job.start()
    }
    fun resume() {
        if (foreground || closed) return
        if (memoryLimited && memoryIsHealthy()) {
            maximum = decoderMaximum
            tiles.take(maximum).forEach { tile -> memoryPauseIntent.remove(tile.slot)?.let { tile.paused = it } }
            memoryLimited = false; memoryPauseIntent.clear()
            notice = "Device memory is available. Restoring retained playback."
        }
        foreground = true
        // A paused retained pane still needs a prepared decoder to display its
        // current frame. start() preserves playWhenReady=false and checks memory.
        tiles.take(maximum).forEach {
            if (it.resolved.url.isBlank()) {
                it.loading = false; it.error = "Preparation was interrupted. Retry this tile when ready."
            } else start(it, fresh = false)
        }
    }
    fun suspendPlayers() {
        foreground = false
        // Detach reservations before cancellation: provider cancellation can unwind
        // asynchronously, while resume must be able to use the retained links now.
        val suspendedJobs = jobs.values.toList()
        jobs.clear()
        suspendedJobs.forEach { it.cancel() }
        tiles.forEach { release(it); it.loading = false }
    }
    fun primaryPosition(): Long = tiles.first().let { it.player?.currentPosition?.coerceAtLeast(0) ?: it.position }
    fun primaryDuration(): Long = tiles.first().let { it.player?.duration?.coerceAtLeast(0) ?: it.duration }
    fun checkMemory() {
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        if (memory.lowMemory && tiles.size > 1) reduceMemory()
    }
    private fun reduceMemory() {
        memoryLimited = true
        tiles.drop(1).forEach {
            if (it.slot !in memoryPauseIntent) memoryPauseIntent[it.slot] = it.paused
            jobs.remove(it.slot)?.cancel(); release(it); it.loading = false; it.refreshOnRetry = false
            it.error = "Paused to protect device memory. Return to playback when memory is available, or remove another stream."
            it.paused = true
        }
        maximum = 1; notice = "Multi-stream playback paused because device memory is low. Primary playback is retained."
        select(0)
    }
    private fun memoryIsHealthy(): Boolean {
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        return multiPlaybackAdmission(0, decoderMaximum, memory.availMem, memory.threshold,
            runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory()), memory.lowMemory) == null
    }
    override fun onTrimMemory(level: Int) {
        if (closed) return
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            if (com.nikhil.niktv.BuildConfig.DEBUG) android.util.Log.d("NikTvMultiPlayback", "memory trim level=$level foreground=$foreground healthy=${memoryIsHealthy()}")
            // Background-pressure callbacks can arrive after the activity is visible
            // again. Check current resources rather than permanently demoting a healthy
            // foreground session because of an obsolete background notification.
            if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || !foreground || !memoryIsHealthy()) reduceMemory()
        }
    }
    override fun onLowMemory() { reduceMemory() }
    override fun onConfigurationChanged(configuration: Configuration) = Unit
    fun close() { if (closed) return; closed = true; suspendPlayers(); context.unregisterComponentCallbacks(this) }
}

internal fun multiPlaybackDeviceCapacity(context: Context): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val instances = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && it.supportedTypes.any { type -> type == MimeTypes.VIDEO_H264 } }
            .filter { android.os.Build.VERSION.SDK_INT < 29 || it.isHardwareAccelerated }
            .map { it.getCapabilitiesForType(MimeTypes.VIDEO_H264).maxSupportedInstances }
            .maxOrNull() ?: 1 }.getOrDefault(1)
        return multiPlaybackCapacity(am.isLowRamDevice, instances, memory.totalMem)
    }
