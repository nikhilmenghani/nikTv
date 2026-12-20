package com.nikhil.niktv.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.media.AudioManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key as ComposeKey
import androidx.compose.ui.input.key.KeyEventType as ComposeKeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import com.google.android.gms.cast.framework.CastContext
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import com.nikhil.niktv.R
import com.nikhil.niktv.MainActivity
import com.nikhil.niktv.model.PlayingMedia
import com.nikhil.niktv.model.PlaybackEngine
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem as NikMediaItem
import com.nikhil.niktv.data.OfflineMediaDownloads
import com.nikhil.niktv.data.LiveTvRecorder
import com.nikhil.niktv.data.SubtitleSearchRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.io.File

private data class Media3SubtitleTrack(
    val id: String,
    val label: String,
    val group: Tracks.Group,
    val trackIndex: Int
)

private data class Media3AudioTrack(
    val id: String,
    val label: String,
    val group: Tracks.Group,
    val trackIndex: Int
)

private const val DOWNLOADED_SUBTITLE_TRACK_ID = "niktv:downloaded"

internal fun Modifier.playerActivityObserver(onActivity: () -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type == ComposeKeyEventType.KeyDown && event.key != ComposeKey.Back) onActivity()
        false
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed && !it.previousPressed }) onActivity()
            }
        }
    }

/** Observe, without stealing taps, the middle-half swipe used to open the queue. */
internal fun Modifier.playerQueueSwipeObserver(
    enabled: Boolean,
    onOpen: () -> Unit
): Modifier = pointerInput(enabled, onOpen) {
    if (!enabled) return@pointerInput
    awaitPointerEventScope {
        var start = Offset.Zero
        var tracking = false
        var opened = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull() ?: continue
            if (change.pressed && !change.previousPressed) {
                start = change.position
                tracking = com.nikhil.niktv.ui.mediaListStart(start.x, start.y, size.width, size.height)
                opened = false
            } else if (change.pressed && tracking && !opened) {
                val delta = change.position - start
                if (delta.y < -40.dp.toPx() && kotlin.math.abs(delta.y) > kotlin.math.abs(delta.x)) {
                    opened = true
                    onOpen()
                }
            } else if (!change.pressed) {
                tracking = false
                opened = false
            }
        }
    }
}

internal fun PlaybackEngine.nextPlayerChoice(): PlaybackEngine = when (this) {
    PlaybackEngine.AUTO -> PlaybackEngine.MEDIA3
    PlaybackEngine.MEDIA3 -> PlaybackEngine.FLOW
    PlaybackEngine.FLOW -> PlaybackEngine.VLC
    PlaybackEngine.VLC -> if (mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) PlaybackEngine.MPV else PlaybackEngine.AUTO
    PlaybackEngine.MPV -> PlaybackEngine.AUTO
    PlaybackEngine.EXOPLAYER -> PlaybackEngine.MEDIA3
}

internal fun PlaybackEngine.playerChoiceLabel(): String = when (this) {
    PlaybackEngine.AUTO -> "Auto"
    PlaybackEngine.MEDIA3 -> "ExoPlayer"
    PlaybackEngine.FLOW -> "Flow"
    PlaybackEngine.VLC -> "VLC"
    PlaybackEngine.MPV -> "MPV"
    PlaybackEngine.EXOPLAYER -> "ExoPlayer"
}

internal val PLAYER_ENGINE_OPTIONS = listOf(
    PlaybackEngine.AUTO,
    PlaybackEngine.MEDIA3,
    PlaybackEngine.FLOW,
    PlaybackEngine.VLC,
    PlaybackEngine.MPV
)

/*
 * PLAYER_PICTURE_TIMEOUT_FOCUS_V51
 *
 * Zero is the persisted sentinel for Infinite. Keep the existing numeric
 * values unchanged so old preferences/backups remain compatible.
 */
internal const val PLAYER_CONTROLS_TIMEOUT_INFINITE = 0
internal val PLAYER_CONTROLS_TIMEOUT_OPTIONS = listOf(
    3,
    5,
    10,
    15,
    PLAYER_CONTROLS_TIMEOUT_INFINITE
)

internal fun playerControlsTimeoutLabel(seconds: Int): String =
    if (seconds == PLAYER_CONTROLS_TIMEOUT_INFINITE) "Infinite" else "${seconds}s"

internal fun playerControlsTimeoutBadge(seconds: Int): String =
    if (seconds == PLAYER_CONTROLS_TIMEOUT_INFINITE) "∞" else "${seconds}s"

internal fun playerControlsTimeoutFeedback(seconds: Int): String =
    if (seconds == PLAYER_CONTROLS_TIMEOUT_INFINITE) {
        "Controls stay visible"
    } else {
        "Controls hide after ${seconds}s"
    }

internal fun nextPlayerControlsTimeoutSeconds(current: Int): Int {
    val exactIndex = PLAYER_CONTROLS_TIMEOUT_OPTIONS.indexOf(current)
    if (exactIndex >= 0) {
        return PLAYER_CONTROLS_TIMEOUT_OPTIONS[
            (exactIndex + 1) % PLAYER_CONTROLS_TIMEOUT_OPTIONS.size
        ]
    }
    return PLAYER_CONTROLS_TIMEOUT_OPTIONS.firstOrNull { it > current }
        ?: PLAYER_CONTROLS_TIMEOUT_OPTIONS.first()
}

@Composable
internal fun PlayerControlsTimeoutButton(
    seconds: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayValue =
        if (seconds == PLAYER_CONTROLS_TIMEOUT_INFINITE) "∞"
        else seconds.coerceIn(0, 99).toString()
    val badgeWidth = if (displayValue.length > 1) 20.dp else 17.dp

    IconButton(
        onClick = { onChange(nextPlayerControlsTimeoutSeconds(seconds)) },
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.size(30.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Timer,
                playerControlsTimeoutFeedback(seconds),
                Modifier.fillMaxSize(),
                tint = Color.White
            )

            Surface(
                modifier = Modifier
                    .offset(y = 2.dp)
                    .width(badgeWidth)
                    .height(17.dp),
                shape = RoundedCornerShape(9.dp),
                color = Color(0xFF090909),
                contentColor = Color.White
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = displayValue,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}


private fun PlaybackEngine.playerEngineLabel(): String = when (this) {
    PlaybackEngine.FLOW -> "Flow"
    PlaybackEngine.VLC -> "VLC"
    PlaybackEngine.MPV -> "MPV"
    else -> "ExoPlayer"
}

internal fun PlaybackEngine.resolvePlayerEngine(
    context: Context,
    playbackScope: String,
    live: Boolean = false
): PlaybackEngine = when (this) {
    PlaybackEngine.AUTO ->
        if (!live && PlayerEngineFallback.prefersVlc(context, playbackScope)) PlaybackEngine.VLC
        else PlaybackEngine.MEDIA3
    PlaybackEngine.EXOPLAYER -> PlaybackEngine.MEDIA3
    PlaybackEngine.MPV -> if (mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) PlaybackEngine.MPV else PlaybackEngine.MEDIA3
    else -> this
}

@UnstableApi
@Composable
fun PlayerScreen(
    media: PlayingMedia,
    onBack: () -> Unit,
    onRetry: (Long) -> Unit,
    onRetryAlternateDecoder: (Long) -> Unit,
    onPlaybackAuthorizationFailure: (Long) -> Unit,
    onPlayPrevious: () -> Unit,
    onPlayNext: () -> Unit,
    onProgress: (String, Long, Long) -> Unit,
    onDownload: () -> Unit = {},
    offlineDownloadPresent: Boolean = false,
    offlineDownloadInProgress: Boolean = false,
    offlineDownloadProgress: Float? = null,
    offlineDownloadProgressText: String? = null,
    downloadRemovable: Boolean = true,
    torrentDownloadEnabled: Boolean = false,
    onPlayItem: (NikMediaItem) -> Unit = {},
    onPlayQueueItem: ((NikMediaItem, Int) -> Unit)? = null,
    pinnedQueueIds: List<String> = emptyList(),
    queueFavoriteIds: Set<String> = emptySet(),
    onToggleQueueFavorite: ((NikMediaItem) -> Unit)? = null,
    onToggleQueuePin: ((NikMediaItem) -> Unit)? = null,
    onRefreshQueueProgramme: ((NikMediaItem) -> Unit)? = null,
    onVisibleQueueChannels: (List<NikMediaItem>) -> Unit = {},
    liveQueueCategoryTitle: String = "",
    liveQueueXtream: Boolean = false,
    queueHasMore: Boolean = false,
    queueLoadingMore: Boolean = false,
    onLoadMoreQueue: () -> Boolean = { false },
    controlsTimeoutSeconds: Int = 3,
    onControlsTimeoutChanged: (Int) -> Unit = {},
    playbackEngine: PlaybackEngine = PlaybackEngine.AUTO,
    onPlaybackEngineChanged: (PlaybackEngine) -> Unit = {},
    modifier: Modifier = Modifier,
    embeddedMode: Boolean = false,
    embeddedControlsDismissRequest: Int = 0,
    startFullscreen: Boolean = false,
    fullscreenOverride: Boolean? = null,
    onFullscreenChanged: ((Boolean) -> Unit)? = null,
    onPlaybackIntentChanged: (Boolean) -> Unit = {},
    onChooseAlternateSource: ((Long, () -> Long) -> Unit)? = null,
    alternateSourceChooserOpen: Boolean = false,
    onReauthenticate: ((Long) -> Unit)? = null,
    reauthenticating: Boolean = false,
    onVideoFrameRendered: () -> Unit = {},
    onVideoFramesRendered: ((Int) -> Unit)? = null,
    onTerminalPlaybackFailure: (() -> Unit)? = null,
    onRestartDecoderSession: (Long) -> Unit = onRetry
) {
    val context = LocalContext.current
    if (RemotePlaybackStandby(onBack, media.media.id)) return
    val multiEnvironment = LocalMultiPlaybackEnvironment.current
    var multiMedia by remember(media.playbackAttemptId) { mutableStateOf(media.takeIf { it.savedCombination != null }) }
    var returnedPreview by remember(media.playbackAttemptId) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var returnedMedia by remember(media.playbackAttemptId) { mutableStateOf<PlayingMedia?>(null) }
    val media = returnedMedia ?: media
    val multiRequester = remember(media.progressKey) { FocusRequester() }
    val multiMode = if (media.catalogType == CatalogType.LIVE_TV) MultiPlaybackMode.LIVE_GRID else MultiPlaybackMode.SPLIT
    val multiAction: ((Long) -> Unit)? = if (multiEnvironment != null && media.catalogType != CatalogType.RADIO && media.separateAudioUrl == null)
        { position -> multiMedia = media.copy(resumePositionMillis = position) } else null
    multiMedia?.let { primary ->
        if (multiEnvironment != null) {
            var exitPrimary = primary
            MultiPlaybackScreen(primary, multiMode, multiEnvironment, onProgress, onPlaybackIntentChanged, onPrimaryChanged = { exitPrimary = it }) { position, play, preview ->
                returnedPreview = preview
                returnedMedia = exitPrimary.copy(resumePositionMillis = position, playWhenReady = play, savedCombination = null, companionMedia = emptyList(),
                    playbackAttemptId = java.util.UUID.randomUUID().toString(), decoderSessionId = java.util.UUID.randomUUID().toString())
                multiMedia = null
            }
            return
        }
    }
    TrackDownloadPlayback(media)
    val requestLan = LocalRequestLanPlayback.current
    val lanRequester = remember(media.progressKey) { FocusRequester() }
    var playbackSpeed by rememberSaveable(media.progressKey) { mutableFloatStateOf(1f) }
    val cricketScores = rememberCricketScoreController()
    val introSettings = rememberIntroSkipSettings(media)
    val playbackLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val isFireTv = android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true) &&
        context.isTvLikeDevice(LocalConfiguration.current)
    var extraControlsOpen by remember(media.progressKey) { mutableStateOf(false) }
    val settingsRibbon = remember(media.progressKey) { PlayerSettingsRibbonState() }
    val extraControlsRequester = remember(media.progressKey) { FocusRequester() }
    val transportActivity = remember(context) {
        context.findActivity() as? MainActivity
    }

    val channelTransportEnabled =
        media.catalogType == CatalogType.LIVE_TV &&
            (media.episodeQueue.distinctBy { it.id }.size > 1 || queueHasMore || queueLoadingMore)
    DisposableEffect(
        transportActivity,
        channelTransportEnabled,
        onPlayPrevious,
        onPlayNext
    ) {
        val handler: (KeyEvent) -> Boolean = { event ->
            if (!channelTransportEnabled) {
                false
            } else {
                val direction = liveChannelTransportDirection(event.keyCode, event.action, event.repeatCount)
                when (direction) {
                    1 -> onPlayNext()
                    -1 -> onPlayPrevious()
                }
                direction != null
            }
        }
        transportActivity?.playerTransportKeyHandler = handler
        onDispose {
            if (transportActivity?.playerTransportKeyHandler === handler) {
                transportActivity.playerTransportKeyHandler = null
            }
        }
    }
    val liveRecording by LiveTvRecorder.state.collectAsState()
    val recordingThisChannel = liveRecording.active && liveRecording.owner == media.userScope && liveRecording.sourceUrl == media.url
    val playerConfiguration = LocalConfiguration.current
    val playerTelevision = rememberPlayerTvDevice()
    val compactMobileControls = playerConfiguration.usesPhoneLayout(playerTelevision)
    val shortWideControls = playerConfiguration.usesShortWideLayout(playerTelevision)
    val compactPlayerSpacing = compactMobileControls || shortWideControls
    val hideTransportForSettings = compactPlayerSpacing && extraControlsOpen
    val smallTouchDevice = !playerTelevision && playerConfiguration.smallestScreenWidthDp < 600
    var downloadRequested by remember(media.progressKey) { mutableStateOf(false) }
    LaunchedEffect(downloadRequested, offlineDownloadInProgress) {
        if (offlineDownloadInProgress) {
            downloadRequested = false
        } else if (downloadRequested) {
            delay(5_000L)
            downloadRequested = false
        }
    }
    val displayedDownloadInProgress = offlineDownloadInProgress || downloadRequested
    val playbackScope = media.series?.id ?: media.progressKey.ifBlank { media.media.id }
    var videoDecoderMode by remember(context) { mutableStateOf(VideoDecoderPreferences.read(context)) }
    var manualDecoderSession by remember(media.decoderSessionId) { mutableStateOf<String?>(null) }
    val activeDecoderSession = manualDecoderSession ?: media.decoderSessionId
    var sessionEngineOverride by remember(media.media.id) { mutableStateOf<PlaybackEngine?>(null) }
    val engineFallback = remember(media.playbackAttemptId) { AutomaticPlayerFallback() }
    // Keep intent above the engine branch so a subtitle handoff also preserves Pause.
    var playbackRequested by remember(media.progressKey, media.playbackAttemptId) { mutableStateOf(media.playWhenReady) }
    LaunchedEffect(media.playbackAttemptId, media.playWhenReady) {
        playbackRequested = media.playWhenReady
    }
    var subtitleDelayMs by remember(media.media.id) { mutableLongStateOf(0L) }
    var externalSubtitleFile by remember(media.media.id) { mutableStateOf<File?>(null) }
    var externalSubtitleEnabled by remember(media.media.id) { mutableStateOf(false) }
    var subtitleAppearance by remember { mutableStateOf(SubtitleAppearancePreset.STANDARD) }
    var restoreSubtitleSettingsFocus by remember(media.progressKey) { mutableStateOf(false) }
    var subtitleFormatNotice by remember(media.progressKey) { mutableStateOf<String?>(null) }
    DisposableEffect(media.media.id, externalSubtitleFile?.absolutePath) {
        val episodeSubtitleFile = externalSubtitleFile
        onDispose {
            episodeSubtitleFile?.delete()
        }
    }
    var engineSwitchResumePosition by remember(media.progressKey, media.playbackAttemptId) {
        mutableLongStateOf(playbackRestartPosition(media.catalogType, media.resumePositionMillis))
    }
    var restorePlayerSwitchFocus by remember(media.progressKey) {
        mutableStateOf(false)
    }
    var moreOptionsOpen by remember(media.progressKey) { mutableStateOf(false) }
    var selectedPlayerChoice by remember(media.progressKey) { mutableStateOf(playbackEngine) }
    LaunchedEffect(playbackEngine) {
        selectedPlayerChoice = playbackEngine
    }
    val configuredEngine = if (media.offlinePlayback && playbackEngine != PlaybackEngine.FLOW) PlaybackEngine.MEDIA3 else when (playbackEngine) {
        PlaybackEngine.FLOW -> PlaybackEngine.FLOW
        PlaybackEngine.VLC -> PlaybackEngine.VLC
        PlaybackEngine.MPV -> if (mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) PlaybackEngine.MPV else PlaybackEngine.MEDIA3
        PlaybackEngine.MEDIA3 -> PlaybackEngine.MEDIA3
        PlaybackEngine.EXOPLAYER -> PlaybackEngine.MEDIA3
        PlaybackEngine.AUTO -> if (videoDecoderMode != VideoDecoderMode.AUTO) PlaybackEngine.MEDIA3
            else PlaybackEngine.AUTO.resolvePlayerEngine(context, playbackScope, media.catalogType == CatalogType.LIVE_TV)
    }

    fun canSwitchEngines() = !media.offlinePlayback && media.streamDrm == null && media.separateAudioUrl == null &&
        vlcHeaderOptions(media.streamRequestHeaders) != null &&
        alternateSourceSupportsVlc(media.alternateSource)
    fun handleStartupTimeout(engine: PlaybackEngine, position: Long, hasPlayed: Boolean = false): Boolean {
        val next = engineFallback.onTimeout(selectedPlayerChoice, engine, canSwitchEngines()) ?: return false
        engineSwitchResumePosition = containerFallbackPosition(media.catalogType, position, engineSwitchResumePosition, hasPlayed)
        sessionEngineOverride = next
        android.util.Log.w("NikTvPlayback", "Auto startup timeout: $engine to $next")
        return true
    }

    val requestedEngine = sessionEngineOverride ?: configuredEngine

    val effectiveEngine = if (media.separateAudioUrl != null ||

        (requestedEngine == PlaybackEngine.VLC && (vlcHeaderOptions(media.streamRequestHeaders) == null ||
            !alternateSourceSupportsVlc(media.alternateSource)))) PlaybackEngine.MEDIA3 else requestedEngine
    val displayedPlayerChoice = if (requestedEngine != effectiveEngine) effectiveEngine else selectedPlayerChoice
    if (effectiveEngine == PlaybackEngine.VLC) {
        CompositionLocalProvider(LocalPausedMultiPlaybackPreview provides returnedPreview) {
        VlcPlayerScreen(
            media = media.copy(playWhenReady = playbackRequested),
            cricketScores = cricketScores,
            introSettings = introSettings,
            initialResumePosition = engineSwitchResumePosition,
            onBack = onBack,
            onPlayPrevious = onPlayPrevious,
            onPlayNext = onPlayNext,
            onPlayItem = onPlayItem,
            onPlayQueueItem = onPlayQueueItem,
            pinnedQueueIds = pinnedQueueIds,
            queueFavoriteIds = queueFavoriteIds,
            onToggleQueueFavorite = onToggleQueueFavorite,
            onToggleQueuePin = onToggleQueuePin,
            onRefreshQueueProgramme = onRefreshQueueProgramme,
            onVisibleQueueChannels = onVisibleQueueChannels,
            liveQueueCategoryTitle = liveQueueCategoryTitle,
            liveQueueXtream = liveQueueXtream,
            onProgress = onProgress,
            onPlaybackIntentChanged = { requested ->
                playbackRequested = requested
                onPlaybackIntentChanged(requested)
            },
            onChooseAlternateSource = onChooseAlternateSource,
            alternateSourceChooserOpen = alternateSourceChooserOpen,
            onVideoFrameRendered = { returnedPreview = null; onVideoFrameRendered() },
            onTerminalPlaybackFailure = onTerminalPlaybackFailure,
            onDownload = onDownload,
            offlineDownloadPresent = offlineDownloadPresent,
            offlineDownloadInProgress = offlineDownloadInProgress,
            offlineDownloadProgress = offlineDownloadProgress,
            offlineDownloadProgressText = offlineDownloadProgressText,
            downloadRemovable = downloadRemovable,
            torrentDownloadEnabled = torrentDownloadEnabled,
            initialSubtitleDelayMs = subtitleDelayMs,
            initialExternalSubtitleFile = externalSubtitleFile,
            initialExternalSubtitleEnabled = externalSubtitleEnabled,
            initialSubtitleAppearance = subtitleAppearance,
            onSubtitleSettingsChanged = { file, enabled, delay, appearance ->
                externalSubtitleFile = file
                externalSubtitleEnabled = enabled
                subtitleDelayMs = delay
                subtitleAppearance = appearance
            },
            focusSubtitleSettingsOnEnter = restoreSubtitleSettingsFocus,
            onSubtitleSettingsFocusRestored = { restoreSubtitleSettingsFocus = false },
            onRetry = onRetry,
            onPlaybackAuthorizationFailure = onPlaybackAuthorizationFailure,
            onReauthenticate = onReauthenticate,
            reauthenticating = reauthenticating,
            queueHasMore = queueHasMore,
            queueLoadingMore = queueLoadingMore,
            onLoadMoreQueue = onLoadMoreQueue,
            modifier = modifier,
            embeddedMode = embeddedMode,
            controlsTimeoutSeconds = controlsTimeoutSeconds,
            onControlsTimeoutChanged = onControlsTimeoutChanged,
            embeddedControlsDismissRequest = embeddedControlsDismissRequest,
            startFullscreen = startFullscreen,
            fullscreenOverride = fullscreenOverride,
            onFullscreenChanged = onFullscreenChanged,
            moreOptionsOpen = moreOptionsOpen,
            onMoreOptionsOpenChanged = { moreOptionsOpen = it },
            onStartupTimeout = { handleStartupTimeout(PlaybackEngine.VLC, it) },
            onSelectPlayer = { selectedEngine, position ->
                restorePlayerSwitchFocus = true
                selectedPlayerChoice = selectedEngine
                engineSwitchResumePosition = playbackRestartPosition(media.catalogType, position)
                if (selectedEngine.resolvePlayerEngine(context, playbackScope) != PlaybackEngine.VLC &&
                    externalSubtitleEnabled && externalSubtitleFile?.extension?.let(::downloadedSubtitleUsesOverlay) == false) {
                    externalSubtitleEnabled = false
                    subtitleFormatNotice = "This subtitle format needs VLC. Choose SRT or VTT for this player."
                }
                onPlaybackEngineChanged(selectedEngine)
                sessionEngineOverride = selectedEngine.resolvePlayerEngine(context, playbackScope)
            },
            configuredEngine = selectedPlayerChoice,
            playbackSpeed = playbackSpeed,
            onPlaybackSpeedChanged = { playbackSpeed = normalizedPlaybackSpeed(it) },
            focusPlayerSwitchOnEnter = restorePlayerSwitchFocus,
            onPlayerSwitchFocusRestored = { restorePlayerSwitchFocus = false },
            onMultiPlayback = multiAction
        )
        }
        return
    }
    val coroutineScope = rememberCoroutineScope()
    val livePlaybackClock = remember(media.progressKey) { LivePlaybackClock() }
    var livePlaybackElapsedMillis by remember(media.progressKey) { mutableLongStateOf(0L) }
    val currentOnPlayPrevious by rememberUpdatedState(onPlayPrevious)
    val currentOnPlayNext by rememberUpdatedState(onPlayNext)
    val currentNextEpisode by rememberUpdatedState(media.nextEpisode)
    val activity = remember(context) { context.findActivity() }
    var videoScale by remember(media.progressKey) { mutableFloatStateOf(1f) }
    var videoOffset by remember(media.progressKey) { mutableStateOf(Offset.Zero) }
    val pinchToZoomEnabled by rememberPinchToZoomEnabled(rememberPlayerGestureOwner(media))
    val currentPinchToZoomEnabled by rememberUpdatedState(pinchToZoomEnabled)
    LaunchedEffect(pinchToZoomEnabled) {
        if (!pinchToZoomEnabled) { videoScale = 1f; videoOffset = Offset.Zero }
    }
    var autoPlayCancelled by remember(media.progressKey) { mutableStateOf(false) }
    // Suppress duplicate automatic completion only; manual navigation remains retryable.
    var advancing by remember(media.progressKey) { mutableStateOf(false) }
    // Fullscreen belongs to the player session, not to an individual queue item.
    // Preserve it while changing channels/episodes/titles.
    var focusMode by remember { mutableStateOf(startFullscreen) }
    LaunchedEffect(fullscreenOverride) {
        fullscreenOverride?.let { focusMode = it }
    }
    val levels by rememberPlayerLevels(media.playbackAttemptId)
    val savedResizeMode = rememberVideoResizeMode()
    var resizePreview by remember(media.progressKey) { mutableStateOf<VideoResizeMode?>(null) }
    val resizeMode = resizePreview ?: savedResizeMode
    val (appearanceProfiles, persistedAppearanceProfile) =
        rememberVideoAppearanceProfiles(useSchedule = true)
    var appearancePreview by remember { mutableStateOf<VideoAppearanceProfile?>(null) }
    val activeAppearanceProfile =
        appearancePreview ?: persistedAppearanceProfile
    var modeFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(requestedEngine, effectiveEngine, media.playbackAttemptId) {

        if (requestedEngine == PlaybackEngine.VLC && effectiveEngine == PlaybackEngine.MEDIA3 &&
            !alternateSourceSupportsVlc(media.alternateSource))
            modeFeedback = "Using ExoPlayer for this source's stream timing"
        else if (requestedEngine == PlaybackEngine.VLC && effectiveEngine == PlaybackEngine.MEDIA3 &&

            vlcHeaderOptions(media.streamRequestHeaders) == null)

            modeFeedback = "Using ExoPlayer for this stream’s required headers"

    }
    var previousLiveRecordingActive by remember { mutableStateOf(liveRecording.active) }
    LaunchedEffect(liveRecording.active, liveRecording.error, media.url) {
        modeFeedback = when {
            liveRecording.error != null -> "Recording failed · ${liveRecording.error}"
            liveRecording.active && liveRecording.sourceUrl == media.url -> "Recording started · ${liveRecording.title}"
            previousLiveRecordingActive && !liveRecording.active -> "Recording stopped and saved"
            else -> modeFeedback
        }
        previousLiveRecordingActive = liveRecording.active
    }
    var queueVisible by remember(media.progressKey) { mutableStateOf(false) }
    var programmeGuideOpen by remember(media.progressKey) { mutableStateOf(false) }
    var queueRevealProgress by remember(media.progressKey) { mutableFloatStateOf(0f) }
    var queueRevealDragging by remember(media.progressKey) { mutableStateOf(false) }
    var pictureEditorVisible by remember { mutableStateOf(false) }
    var pictureModePickerVisible by remember { mutableStateOf(false) }
    var returnToPictureSettings by remember { mutableStateOf(false) }
    var playerPickerVisible by remember(media.progressKey) { mutableStateOf(false) }
    var decoderPickerVisible by remember(media.progressKey) { mutableStateOf(false) }
    val decoderFocusRequester = remember(media.progressKey) { FocusRequester() }
    var playerPickerFromError by remember(media.progressKey) { mutableStateOf(false) }
    var resizePickerVisible by remember(media.progressKey) { mutableStateOf(false) }
    var speedPickerVisible by remember(media.progressKey) { mutableStateOf(false) }
    var gestureSettingsVisible by remember(media.progressKey) { mutableStateOf(false) }
    var returnControlFocus by remember(media.progressKey) { mutableStateOf<FocusRequester?>(null) }
    // The parent owns this picker, while the player retains its originating
    // control. A replacement playback attempt cannot inherit a pending return.
    var sourceChooserWasOpen by remember(media.progressKey, media.url, media.playbackAttemptId) { mutableStateOf(false) }
    val playerOptionsOpen = extraControlsOpen || gestureSettingsVisible || speedPickerVisible || playerPickerVisible || decoderPickerVisible || pictureModePickerVisible || resizePickerVisible || pictureEditorVisible || alternateSourceChooserOpen || introSettings.editorOpen || cricketScores.pickerOpen || cricketScores.moving || cricketScores.badgeHasFocus
    val currentPlayerOptionsOpen by rememberUpdatedState(playerOptionsOpen)
    val gestureOwner = rememberPlayerGestureOwner(media)
    val swipeControls by com.nikhil.niktv.ui.rememberPlayerSwipeControls(gestureOwner)
    val currentSwipeControls by rememberUpdatedState(swipeControls)
    val seekIntervalAction = com.nikhil.niktv.ui.rememberSeekIntervalAction(gestureOwner, swipeControls.seekSeconds)
    val seekStepMs by rememberUpdatedState(swipeControls.seekSeconds * 1000L)
    val playerQueueItems = remember(media.media.id, media.episodeQueue) {
        val unique = providerPlayerQueue(media.episodeQueue)
        if (unique.any { it.id == media.media.id }) unique
        else listOf(media.media) + unique
    }
    val hasPlaybackQueue =
        playerQueueItems.size > 1 || queueHasMore || queueLoadingMore
    val easyPlayer = LocalViewerLayout.current == com.nikhil.niktv.data.ViewerLayout.EASY
    val showEasyList = easyPlayer && focusMode && hasPlaybackQueue
    val easyListRequester = remember(media.progressKey) { FocusRequester() }
    val queueGesturesAllowed by rememberUpdatedState(swipeControls.channels)
    LaunchedEffect(modeFeedback) {
        if (modeFeedback != null) {
            delay(1_800L)
            modeFeedback = null
        }
    }
    LaunchedEffect(focusMode) {
        if (!focusMode) {
            queueVisible = false
            queueRevealProgress = 0f
            queueRevealDragging = false
        }
    }
    var controlsVisible by remember(media.progressKey) {
        mutableStateOf(
            moreOptionsOpen ||
                (!embeddedMode && !startFullscreen)
        )
    }
    LaunchedEffect(moreOptionsOpen, media.progressKey) {
        if (moreOptionsOpen) {
            controlsVisible = true
        }
    }
    var controlsFocused by remember(media.progressKey) { mutableStateOf(false) }
    val controlsOpeningFocus = remember(media.progressKey) { PlayerControlsOpeningFocus() }
    SideEffect { controlsOpeningFocus.visibilityChanged(controlsVisible, automatic = !embeddedMode) }
    var dpadInteraction by remember(media.progressKey) { mutableIntStateOf(0) }
    var suppressNextEmbeddedPlayerFocusHandoff by remember(media.progressKey) {
        mutableStateOf(false)
    }
    val embeddedPlayerFocusHandoffArmed by rememberUpdatedState(
        embeddedMode && embeddedControlsDismissRequest > 0
    )

    /*
     * EMBEDDED_BROWSE_DISMISSES_CONTROLS_V10
     *
     * The Showcase rail owns browsing focus. Every time focus/touch returns
     * to that rail, Showcase increments embeddedControlsDismissRequest.
     *
     * This is intentionally one-way:
     * - rail -> hides controls;
     * - PlayerView focus -> existing focus listener shows controls again.
     *
     * Using a monotonically increasing request instead of a Boolean matters:
     * the user can enter the player, then return to the rail repeatedly and
     * each transition still produces a new dismissal event.
     */
    LaunchedEffect(embeddedControlsDismissRequest) {
        if (
            embeddedMode &&
            embeddedControlsDismissRequest > 0
        ) {
            controlsVisible = false
            controlsFocused = false
        }
    }

    var isPlaying by remember(media.progressKey) { mutableStateOf(false) }
    var playbackState by remember(media.progressKey) { mutableIntStateOf(Player.STATE_IDLE) }
    var bufferingIndicatorVisible by remember(media.progressKey) { mutableStateOf(true) }
    var position by remember(media.progressKey) { mutableLongStateOf(0L) }
    var duration by remember(media.progressKey) { mutableLongStateOf(0L) }
    val offlineTouch by rememberUpdatedState(remember(media.progressKey) { com.nikhil.niktv.ui.OfflineGestureFeedback() })
    val draggingOffline = offlineTouch.preview != null || offlineTouch.scrubbing
    var videoDetails by remember(media.progressKey) { mutableStateOf("") }
    var playbackError by remember(media.progressKey, media.playbackAttemptId, media.url) { mutableStateOf<String?>(null) }
    var decoderFailurePending by remember(media.progressKey, media.playbackAttemptId, media.url) { mutableStateOf(false) }
    var playbackFailureCode by remember(media.progressKey, media.playbackAttemptId, media.url) { mutableStateOf<Int?>(null) }
    var previewingCaptions by remember { mutableStateOf(false) }
    var subtitleDialogOpen by remember(media.progressKey) { mutableStateOf(false) }
    var subtitleTracks by remember(media.progressKey) { mutableStateOf<List<Media3SubtitleTrack>>(emptyList()) }
    var audioDialogOpen by remember(media.progressKey) { mutableStateOf(false) }
    var audioTracks by remember(media.progressKey) { mutableStateOf<List<Media3AudioTrack>>(emptyList()) }

    /*
     * MTK_AVC_SEAMLESS_RECOVERY_V14
     *
     * MediaTek AVC hardware decoders on some TV/Fire TV devices can fail
     * during an otherwise valid stream. Keep this separate from playbackError
     * so automatic decoder recovery does not flash the fatal error dialog.
     */
    var decoderRecoveryInProgress by remember(media.progressKey) {
        mutableStateOf(false)
    }

    var startupTimedOut by remember(media.progressKey, media.playbackAttemptId, media.url) { mutableStateOf(false) }
    var playerViewRef by remember(media.progressKey) { mutableStateOf<PlayerView?>(null) }
    var inPictureInPicture by remember { mutableStateOf(false) }
    val playNextFocusRequester = remember(media.progressKey) { FocusRequester() }
    val backFocusRequester = remember(media.progressKey) { FocusRequester() }
    val downloadFocusRequester = remember(media.progressKey) { FocusRequester() }
    val recordingPauseFocusRequester = remember(media.progressKey) { FocusRequester() }
    val subtitleFocusRequester = remember(media.progressKey) { FocusRequester() }
    val introFocusRequester = remember(media.progressKey) { FocusRequester() }
    val skipIntroFocusRequester = remember(media.progressKey) { FocusRequester() }
    val audioFocusRequester = remember(media.progressKey) { FocusRequester() }
    val speedFocusRequester = remember(media.progressKey) { FocusRequester() }
    val pipFocusRequester = remember(media.progressKey) { FocusRequester() }
    val playerSwitchFocusRequester = remember(media.progressKey) { FocusRequester() }
    val sourceFocusRequester = remember(media.progressKey) { FocusRequester() }
    val refreshFocusRequester = remember(media.progressKey) { FocusRequester() }
    val resizeFocusRequester = remember(media.progressKey) { FocusRequester() }
    val pictureModeFocusRequester = remember(media.progressKey) { FocusRequester() }
    val programmeGuideFocusRequester = remember(media.progressKey) { FocusRequester() }
    val directionalInput = playerUsesDirectionalInput()
    val pictureSettingsFocusRequester = remember(media.progressKey) { FocusRequester() }
    val controlsTimeoutFocusRequester = remember(media.progressKey) { FocusRequester() }
    val gesturesFocusRequester = remember(media.progressKey) { FocusRequester() }
    val moreFocusRequester = remember(media.progressKey) { FocusRequester() }
    val cricketScoreFocusRequester = remember(media.progressKey) { FocusRequester() }
    val previousFocusRequester = remember(media.progressKey) { FocusRequester() }
    val rewindFocusRequester = remember(media.progressKey) { FocusRequester() }
    val playPauseFocusRequester = remember(media.progressKey) { FocusRequester() }
    val forwardFocusRequester = remember(media.progressKey) { FocusRequester() }
    val nextFocusRequester = remember(media.progressKey) { FocusRequester() }
    val progressFocusRequester = remember(media.progressKey) { FocusRequester() }
    val videoSurfaceFocusRequester = remember(media.progressKey) { FocusRequester() }
    val errorBackFocusRequester = remember(media.progressKey) { FocusRequester() }
    val errorRetryFocusRequester = remember(media.progressKey) { FocusRequester() }
    val errorPlayerFocusRequester = remember(media.progressKey) { FocusRequester() }

    LaunchedEffect(alternateSourceChooserOpen) {
        if (alternateSourceChooserOpen) {
            sourceChooserWasOpen = true
        } else if (sourceChooserWasOpen) {
            sourceChooserWasOpen = false
            returnControlFocus = if (playbackError != null || startupTimedOut) errorRetryFocusRequester else sourceFocusRequester
        }
    }

    LaunchedEffect(returnControlFocus) {
        val target = returnControlFocus ?: return@LaunchedEffect
        controlsVisible = true
        extraControlsOpen = true
        settingsRibbon.restore(target)
        returnControlFocus = null
    }


    LaunchedEffect(restorePlayerSwitchFocus, effectiveEngine) {
        if (restorePlayerSwitchFocus) {
            controlsVisible = true
            extraControlsOpen = true
            settingsRibbon.restore(playerSwitchFocusRequester)
            restorePlayerSwitchFocus = false
        }
    }
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val pipActivity = activity as? PlayerPictureInPictureHost
    val pipAvailable = remember(context) {
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            !context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    }
    val isTvDevice = rememberPlayerTvDevice()
    // Fire TV has no Google Cast module. Local playback must not depend on it.
    val castPlayIntent = rememberUpdatedState(playbackRequested)
    val castPlayer = remember(context, isTvDevice) {
        if (isTvDevice) null
        else runCatching { CastPlayer(CastContext.getSharedInstance(context), com.nikhil.niktv.ui.IntentAwareCastConverter { castPlayIntent.value }) }.getOrNull()
    }
    val castMediaItem = remember(media.url, media.media.title, media.playbackFormat) {
        MediaItem.Builder()
            .setUri(media.url)
            .setMimeType(playbackMimeType(media.playbackFormat, media.url) ?: MimeTypes.VIDEO_MP4)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(media.media.title).build())
            .build()
    }

    var castSessionActive by remember(castPlayer) {
        mutableStateOf(castPlayer?.isCastSessionAvailable == true)
    }
    // A replacement decoder or link for the same channel must pass its own startup deadline.
    val attemptReadiness = remember(media.progressKey, effectiveEngine, videoDecoderMode, activeDecoderSession,
        media.url, media.playbackAttemptId, castSessionActive) { mutableStateOf(false) }
    var playbackHasBeenReady by attemptReadiness
    var pendingCastStartPosition by remember(media.progressKey) {
        mutableStateOf<Long?>(null)
    }
    var pendingLocalResumePosition by remember(media.progressKey) {
        mutableStateOf<Long?>(null)
    }

    val detectedManifestMime = remember(media.url, media.playbackAttemptId) {
        java.util.concurrent.atomic.AtomicReference<String?>(null)
    }
    var manifestFallbackUsed by remember(media.url, media.playbackAttemptId) { mutableStateOf(false) }
    val decoderTelemetry = remember(media.playbackAttemptId, activeDecoderSession, videoDecoderMode, effectiveEngine) { VideoDecoderTelemetry() }
    val createLocalPlayer: (Long?) -> Player = { resumePosition ->
        if (effectiveEngine == PlaybackEngine.MPV && mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) {
            MpvPlayerAdapter(context, media, playbackRestartPosition(media.catalogType,
                resumePosition ?: engineSwitchResumePosition)).apply {
                if (externalSubtitleEnabled) trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                prepare()
                playWhenReady = playbackRequested && (!isTvDevice || playbackLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
            }
        } else {
        val captionRecovery = SparseSubtitleCueRecovery()
        val captionSeek = MkvSubtitleSeekSupport(captionRecovery)
        val renderersFactory = CaptionSeekRenderersFactory(context, captionRecovery).apply {
            if (effectiveEngine == PlaybackEngine.FLOW)
                setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            if (effectiveEngine.isMedia3Player()) {
                setEnableDecoderFallback(true)
                setMediaCodecSelector(decoderTelemetry.selector(FailedDecoderRegistry.selector(context, playbackScope, activeDecoderSession,
                    live = media.catalogType == CatalogType.LIVE_TV || videoDecoderMode != VideoDecoderMode.AUTO), videoDecoderMode))
            }
        }
        val builder = ExoPlayer.Builder(context, renderersFactory)

            .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()

                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)

            .setHandleAudioBecomingNoisy(true)
        if (effectiveEngine == PlaybackEngine.FLOW) {
            configureFlowInspiredPlayer(context, builder, media.catalogType == CatalogType.LIVE_TV)
        } else if (media.catalogType == CatalogType.LIVE_TV && !media.offlinePlayback) {
            // Startup and recovery thresholds are independent of the buffer we
            // accumulate while playing. Keep memory bounded on TV devices.
            builder.setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 30_000, 750, 3_000)
                .setTargetBufferBytes(16 * 1024 * 1024)
                .build())
        }
        val offlineDataSources = if (media.offlinePlayback) OfflineMediaDownloads.cacheDataSourceFactory(context) else null
        if (offlineDataSources != null) {
            builder.setMediaSourceFactory(
                DefaultMediaSourceFactory(offlineDataSources, captionSeek.extractorsFactory)
            )
        }
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(media.streamRequestHeaders)
        // The loopback server may be waiting for a missing hash-verified piece.
        if (torrentDownloadEnabled) http.setReadTimeoutMs((com.nikhil.niktv.torrent.TORRENT_RANGE_WAIT_MS + 5_000L).toInt())
        val upstream = androidx.media3.datasource.DefaultDataSource.Factory(context, http)
        val captionUpstream = androidx.media3.datasource.DefaultDataSource.Factory(context,
            androidx.media3.datasource.DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(media.streamRequestHeaders)
                .setConnectTimeoutMs(2_500).setReadTimeoutMs(1_000))
        captionSeek.configureSource(android.net.Uri.parse(media.url), offlineDataSources ?: captionUpstream)
        val signedStreamSources = DefaultMediaSourceFactory(androidx.media3.datasource.DataSource.Factory {
            ManifestMimeDataSource(upstream.createDataSource(), android.net.Uri.parse(media.url), detectedManifestMime::set)
        }, captionSeek.extractorsFactory)
        if (!media.offlinePlayback) builder.setMediaSourceFactory(signedStreamSources.apply {
            if (media.catalogType == CatalogType.LIVE_TV)
                setLoadErrorHandlingPolicy(LiveSegmentLoadErrorPolicy { playbackHasBeenReady })
        })
        builder.build().apply {
            if (externalSubtitleEnabled) trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            if (com.nikhil.niktv.BuildConfig.DEBUG && com.nikhil.niktv.BuildConfig.PLAYBACK_SYNC_DIAGNOSTICS) volume = 0f
            // HLS supplies its own hold-back/segment timing. A fixed six-second
            // offset puts long-segment streams too close to unfinished media.
            val mediaItemBuilder = MediaItem.Builder().setUri(media.url)

                .setMimeType(playbackMimeType(media.playbackFormat, media.url))
            if (media.separateAudioUrl != null) {
                val sources = signedStreamSources
                setMediaSource(androidx.media3.exoplayer.source.MergingMediaSource(
                    sources.createMediaSource(mediaItemBuilder.build()),
                    sources.createMediaSource(MediaItem.fromUri(media.separateAudioUrl))
                ))
            } else {
                setMediaItem(mediaItemBuilder.build())
            }
            val startPosition = playbackRestartPosition(media.catalogType,
                resumePosition ?: engineSwitchResumePosition)
            if (startPosition > 0L) seekTo(startPosition)
            decoderTelemetry.attach(this)
            prepare()
            playWhenReady = playbackRequested && (!isTvDevice || playbackLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
            repeatMode = Player.REPEAT_MODE_OFF
        }
        }
    }

    /*
     * PLAYER_ACTIVE_OWNERSHIP_V1
     *
     * The local player is a media-scoped lease. It exists only while local
     * playback owns the session, so a channel/media change creates exactly one
     * replacement ExoPlayer and Cast playback does not create an unused local
     * player behind the scenes.
     */
    val localLease = remember(attemptReadiness) {
        if (castSessionActive) {
            null
        } else {
            PlayerLease(
                player = createLocalPlayer(pendingLocalResumePosition),
                releasePlayer = { it.release() }
            )
        }
    }
    val localPlayer = localLease?.player
    var unavailableVideo by remember(localPlayer) { mutableStateOf(false) }
    LaunchedEffect(localPlayer, playbackSpeed) {
        if (media.catalogType != CatalogType.LIVE_TV) localPlayer?.setPlaybackSpeed(normalizedPlaybackSpeed(playbackSpeed))
    }
    DisposableEffect(localPlayer, media.playbackAttemptId) {
        val exoPlayer = localPlayer as? ExoPlayer
        if (!com.nikhil.niktv.BuildConfig.DEBUG || exoPlayer == null || media.catalogType != CatalogType.LIVE_TV || media.offlinePlayback) {
            return@DisposableEffect onDispose { }
        }
        val diagnostics = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onLoadStarted(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData
            ) {
                if (com.nikhil.niktv.data.AppDiagnosticCapture.enabled(context) && com.nikhil.niktv.data.AppDiagnosticCapture.sensitive(context))
                    com.nikhil.niktv.data.AppDiagnosticCapture.recordSensitiveRequest(context,
                        "PLAYER load task=${loadEventInfo.loadTaskId} type=${mediaLoadData.dataType} uri=${loadEventInfo.dataSpec.uri} headers=${media.streamRequestHeaders + loadEventInfo.dataSpec.httpRequestHeaders}")
            }

            override fun onLoadCompleted(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData
            ) {
                val mediaMillis = if (mediaLoadData.mediaStartTimeMs != C.TIME_UNSET &&
                    mediaLoadData.mediaEndTimeMs != C.TIME_UNSET)
                    mediaLoadData.mediaEndTimeMs - mediaLoadData.mediaStartTimeMs else 0L
                android.util.Log.i("NikTvStreamLoad", "type=${mediaLoadData.dataType} bytes=${loadEventInfo.bytesLoaded} elapsedMs=${loadEventInfo.loadDurationMs} mediaMs=$mediaMillis")
                if (com.nikhil.niktv.data.AppDiagnosticCapture.enabled(context))
                    android.util.Log.w("NikTvCapturedLoad", "type=${mediaLoadData.dataType} bytes=${loadEventInfo.bytesLoaded} elapsedMs=${loadEventInfo.loadDurationMs} mediaMs=$mediaMillis")
            }
            override fun onLoadError(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
                error: java.io.IOException,
                wasCanceled: Boolean
            ) {

                val httpStatus = error.causeSequence().filterIsInstance<NativePlaybackFailure>().firstOrNull()?.httpStatus ?: error.causeSequence()
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()?.responseCode
                android.util.Log.w("NikTvStreamLoad", "type=${mediaLoadData.dataType} elapsedMs=${loadEventInfo.loadDurationMs} error=${error.javaClass.simpleName} cause=${error.cause?.javaClass?.simpleName} http=$httpStatus retryStopped=$wasCanceled")
            }
        }
        exoPlayer.addAnalyticsListener(diagnostics)
        onDispose { exoPlayer.removeAnalyticsListener(diagnostics) }
    }
    DisposableEffect(localPlayer) {
        val exo = localPlayer as? ExoPlayer
        val guard = com.nikhil.niktv.ui.VideoDecoderAvailabilityGuard {
            unavailableVideo = true
            decoderRecoveryInProgress = false
            startupTimedOut = false
            decoderFailurePending = true
            playbackFailureCode = PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
            playbackError = "No usable video decoder is available. Restart playback or choose another player."
            controlsVisible = true
            android.util.Log.w("NikTvPlayback", "Stopped audio-only recovery: no usable video decoder")
        }
        exo?.addListener(guard)
        onDispose { exo?.removeListener(guard) }
    }
    val audioFailureFallbackEnabled = remember(context) { AudioFailurePreferences.enabled(context) }
    var audioDisabledAfterFailure by remember(localPlayer) { mutableStateOf(false) }

    fun retryAudioOutput() {
        val activePlayer = localPlayer ?: return
        if (!audioDisabledAfterFailure || castSessionActive) return
        audioDisabledAfterFailure = false
        activePlayer.trackSelectionParameters = activePlayer.trackSelectionParameters
            .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
        if (activePlayer.playerError != null) activePlayer.prepare()
    }

    // Event driven; no periodic audio probing or work on the video rendering path.
    DisposableEffect(localPlayer, audioFailureFallbackEnabled) {
        val knownOutputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { it.id }.toMutableSet()
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                val newOutput = addedDevices.filter { it.isSink }
                    .map { knownOutputs.add(it.id) }.any { it }
                if (newOutput) retryAudioOutput()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                removedDevices.forEach { knownOutputs.remove(it.id) }
            }
        }
        if (audioFailureFallbackEnabled && localPlayer != null) {
            audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        }
        onDispose { audioManager.unregisterAudioDeviceCallback(callback) }
    }
    LaunchedEffect(localLease) {
        if (localLease != null) {
            pendingLocalResumePosition = null
        }
    }

    val currentLocalPlayer by rememberUpdatedState(localPlayer)
    LaunchedEffect(localPlayer, subtitleDelayMs, subtitleAppearance) {
        if (mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) {
            (localPlayer as? MpvPlayerAdapter)?.let {
                it.setSubtitleDelay(subtitleDelayMs)
                it.setSubtitleAppearance(subtitleAppearance)
            }
        }
    }
    DisposableEffect(castPlayer) {
        onDispose { castPlayer?.release() }
    }

    val currentCastSessionActive by rememberUpdatedState(castSessionActive)

    DisposableEffect(castPlayer, media.progressKey) {
        if (castPlayer == null) return@DisposableEffect onDispose {}
        val listener = object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() {
                if (currentCastSessionActive) return
                val transfer = com.nikhil.niktv.ui.playbackTransfer(currentLocalPlayer?.currentPosition,
                    currentLocalPlayer?.playWhenReady ?: playbackRequested)
                playbackRequested = transfer.playWhenReady
                pendingCastStartPosition = transfer.positionMillis
                castSessionActive = true
            }

            override fun onCastSessionUnavailable() {
                if (!currentCastSessionActive) return
                val transfer = com.nikhil.niktv.ui.playbackTransfer(castPlayer.currentPosition, castPlayer.playWhenReady)
                playbackRequested = transfer.playWhenReady
                pendingLocalResumePosition = transfer.positionMillis
                castSessionActive = false
            }
        }

        castPlayer.setSessionAvailabilityListener(listener)

        when {
            castPlayer.isCastSessionAvailable && !currentCastSessionActive ->
                listener.onCastSessionAvailable()
            !castPlayer.isCastSessionAvailable && currentCastSessionActive ->
                listener.onCastSessionUnavailable()
        }

        onDispose {
            castPlayer.setSessionAvailabilityListener(null)
        }
    }

    /*
     * Recomposition alone never restarts Cast playback. Replace the Cast item
     * only for a fresh connection/position transfer or when the current media
     * URL changes.
     */
    var preparedCastAttempt by remember(castPlayer) { mutableStateOf<String?>(null) }
    LaunchedEffect(castSessionActive, castMediaItem, media.playbackAttemptId) {
        if (!castSessionActive || castPlayer == null) return@LaunchedEffect

        val requestedPosition = pendingCastStartPosition
        val currentUri =
            castPlayer.currentMediaItem
                ?.localConfiguration
                ?.uri
        val requestedUri =
            castMediaItem.localConfiguration
                ?.uri

        if (requestedPosition != null || currentUri != requestedUri ||
            preparedCastAttempt != media.playbackAttemptId) {
            castPlayer.preparePlaybackTransfer(castMediaItem,
                com.nikhil.niktv.ui.playbackTransfer(requestedPosition ?: media.resumePositionMillis, playbackRequested))
            preparedCastAttempt = media.playbackAttemptId
        }

        pendingCastStartPosition = null
    }

    val player: Player =
        selectActivePlayer(
            castSessionActive = castSessionActive,
            castPlayer = castPlayer,
            localPlayer = localPlayer
        )
    fun activateDownloadedSubtitle(file: File) {
        subtitleFormatNotice = null
        if (downloadedSubtitleUsesOverlay(file.extension)) {
            externalSubtitleEnabled = true
            return
        }
        // The text overlay only parses SRT/VTT. Hand styled formats to a native
        // renderer once, without changing the saved player choice or retrying a
        // source whose headers/timing cannot be represented by VLC.
        val unavailableReason = when {
            castSessionActive -> "Stop casting or choose SRT or VTT."
            media.separateAudioUrl != null -> "This stream uses separate audio; choose SRT or VTT."
            vlcHeaderOptions(media.streamRequestHeaders) == null -> "This stream requires headers VLC cannot use; choose SRT or VTT."
            !alternateSourceSupportsVlc(media.alternateSource) -> "This source's stream timing requires ExoPlayer; choose SRT or VTT."
            else -> null
        }
        if (unavailableReason != null) {
            externalSubtitleEnabled = false
            subtitleFormatNotice = "This subtitle format needs VLC. $unavailableReason"
            modeFeedback = subtitleFormatNotice
            return
        }
        externalSubtitleEnabled = true
        engineSwitchResumePosition = playbackRestartPosition(media.catalogType, player.currentPosition)
        playbackRequested = player.playWhenReady
        restoreSubtitleSettingsFocus = true
        sessionEngineOverride = PlaybackEngine.VLC
    }
    LaunchedEffect(player, playbackRequested) {
        player.playWhenReady = playbackRequested && (!isTvDevice ||
            playbackLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
    }
    val buttonSeekTarget = remember(player) { com.nikhil.niktv.ui.PlaybackSeekTarget() }
    var buttonSeekRevision by remember(player) { mutableIntStateOf(0) }
    fun seekPlaybackTo(target: Long) {
        val bounded = buttonSeekTarget.absolute(target, duration, android.os.SystemClock.elapsedRealtime())
        player.seekTo(bounded)
        buttonSeekTarget.acknowledge(player.currentPosition)
        position = bounded
    }
    fun skipPlayback(delta: Long) {
        val target = buttonSeekTarget.target(player.currentPosition, duration, delta, android.os.SystemClock.elapsedRealtime())
        seekPlaybackTo(target)
        buttonSeekRevision++
    }
    val finishOfflineSeek by rememberUpdatedState<(Long) -> Unit> { seekPlaybackTo(it); buttonSeekRevision++ }
    val currentOfflineSkip by rememberUpdatedState<(Long) -> Unit> { delta ->
        // A tap can arrive on the first frame, before the progress ticker runs.
        if (duration <= 0L) duration = player.duration.coerceAtLeast(0L)
        if (duration > 0L) skipPlayback(delta)
    }
    val introSecondsRemaining = introSettings.timings.effective?.skipSecondsRemaining(position, duration)
        ?.takeIf { player.isCurrentMediaItemSeekable }
    val introAvailable = introSecondsRemaining != null
    val watching = rememberWatchingCheck(media)
    val playbackControlsVisible = (controlsVisible || (!focusMode && !embeddedMode)) && !inPictureInPicture
    val controlsTransition = rememberPlayerControlsTransition(playbackControlsVisible)
    val remainingSeconds = upNextRemainingSeconds(position, duration,
        media.catalogType == CatalogType.SERIES && media.nextEpisode != null && !autoPlayCancelled)
    val upNextEligible = remainingSeconds != null &&
        !queueVisible && !playerOptionsOpen && !programmeGuideOpen && !moreOptionsOpen &&
        !subtitleDialogOpen && !audioDialogOpen && !inPictureInPicture && !introAvailable &&
        !watching.awaiting && playbackError == null && !startupTimedOut
    val upNextMode = upNextPromptMode(upNextEligible, playbackControlsVisible,
        controlsTransition.currentState || !controlsTransition.isIdle)
    val showAutoPlayPrompt = upNextMode == UpNextPromptMode.FULL
    WatchPlayback(watching, isPlaying = { player.isPlaying }, pause = {
        if (playbackRequested) {
            playbackRequested = false
            onPlaybackIntentChanged(false)
        }
        player.pause()
    })
    val automaticIntro = remember(media.progressKey) { AutoIntroSkipGate() }
    LaunchedEffect(player, position, duration, introSettings.timings, introSettings.editorOpen, playbackRequested, watching.awaiting) {
        automaticIntro.target(introSettings.timings.effective, player.currentPosition, player.duration,
            player.isPlaying && playbackRequested && player.isCurrentMediaItemSeekable, introSettings.editorOpen || watching.awaiting)?.let { end ->
            player.seekTo(end)
            position = end
        }
    }

    val liveRecovery = remember(media.progressKey) { LiveStreamRecovery() }
    val liveEdgeRecovery = remember(media.progressKey) { LiveStreamRecovery() }
    var liveRefreshPending by remember(player) { mutableStateOf(false) }
    val currentStreamRetry by rememberUpdatedState(onRetry)
    LaunchedEffect(player, liveRefreshPending) {
        if (liveRefreshPending) {
            delay(10_000L)
            liveRefreshPending = false
            if (player.playbackState == Player.STATE_IDLE) {
                playbackError = "The live stream could not be refreshed. Retry or choose another player."
                controlsVisible = true
            }
        }
    }
    DisposableEffect(player, attemptReadiness) {

        val retryScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

        val completion = EpisodeCompletionGate()
        /*
         * A replacement player can already be READY before this listener is
         * installed. Adopt its observable state first so Compose never waits
         * for an event that has already happened.
         */
        playbackState = player.playbackState
        isPlaying = player.isPlaying
        playbackRequested = player.playWhenReady
        position =
            player.currentPosition
                .takeUnless { it == C.TIME_UNSET }
                ?.coerceAtLeast(0L)
                ?: 0L
        duration =
            player.duration
                .takeIf { it != C.TIME_UNSET && it > 0L }
                ?: 0L
        if (playbackState == Player.STATE_READY) {
            playbackError = null
            startupTimedOut = false
            playbackHasBeenReady = true
        }

        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { onVideoFrameRendered() }
            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_READY) {
                    playbackError = null
                    decoderFailurePending = false
                    playbackFailureCode = null
                    startupTimedOut = false
                    playbackHasBeenReady = true
                }
                val bufferedMillis = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
                android.util.Log.i(
                    "NikTvPlayback",
                    "engine=$effectiveEngine state=$state bufferedMs=$bufferedMillis positionMs=${player.currentPosition} live=${media.catalogType == CatalogType.LIVE_TV}"
                )
                if (
                    media.catalogType == CatalogType.SERIES && !advancing &&
                    completion.claim(state == Player.STATE_ENDED, playbackRequested, currentNextEpisode != null, autoPlayCancelled)
                ) {
                    subtitleDialogOpen = false
                    watching.completeEpisode {
                        advancing = true
                        currentOnPlayNext()
                    }
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                subtitleTracks = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_TEXT }
                    .flatMap { group ->
                        (0 until group.length).map { index ->
                            val format = group.getTrackFormat(index)
                            Media3SubtitleTrack(
                                id = "${group.mediaTrackGroup.id}:$index",
                                label = format.label
                                    ?: format.language?.let { language -> Locale.forLanguageTag(language).displayName }
                                    ?: "Subtitle ${index + 1}",
                                group = group,
                                trackIndex = index
                            )
                        }
                    }
                audioTracks = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_AUDIO }
                    .flatMap { group ->
                        (0 until group.length).map { index ->
                            val format = group.getTrackFormat(index)
                            val language = format.language
                                ?.let { Locale.forLanguageTag(it).displayName }
                                ?.takeIf(String::isNotBlank)
                            Media3AudioTrack(
                                id = "${group.mediaTrackGroup.id}:$index",
                                label = format.label?.takeIf(String::isNotBlank)
                                    ?: language ?: "Audio ${index + 1}",
                                group = group,
                                trackIndex = index
                            )
                        }
                    }
            }
            override fun onIsPlayingChanged(value: Boolean) { isPlaying = value }
            override fun onPlayWhenReadyChanged(value: Boolean, reason: Int) {
                android.util.Log.i("NikTvPlayback", "playWhenReady=$value reason=$reason decoderRecovery=$decoderRecoveryInProgress")
                playbackRequested = value
                onPlaybackIntentChanged(value)
            }
            override fun onPlayerError(error: PlaybackException) {
                val inferredMime = detectedManifestMime.get()
                if (player === localPlayer && effectiveEngine.isMedia3Player() &&
                    media.separateAudioUrl == null && !manifestFallbackUsed &&
                    inferredMime != null && playbackMimeType(media.playbackFormat, media.url) == null &&
                    error.errorCode in setOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)) {
                    // Opaque endpoints may reveal HLS/DASH only in their response headers.
                    // Retry preparation once with that observed MIME, preserving headers and pause intent.
                    manifestFallbackUsed = true
                    playbackError = null
                    val position = playbackRestartPosition(media.catalogType, player.currentPosition)
                    val requested = playbackRequested
                    player.setMediaItem(MediaItem.Builder().setUri(media.url).setMimeType(inferredMime).build())
                    if (position > 0L) player.seekTo(position)
                    player.prepare()
                    player.playWhenReady = requested
                    return
                }

                val httpStatus = error.causeSequence().filterIsInstance<NativePlaybackFailure>()
                    .firstOrNull()?.httpStatus ?: error.causeSequence()
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()?.responseCode
                if (player === localPlayer && !media.offlinePlayback && playbackRequested &&
                    !liveRefreshPending && playbackLifecycleOwner.lifecycle.currentState.isAtLeast(
                        androidx.lifecycle.Lifecycle.State.STARTED) &&
                    recoverableLiveSourceFailure(media.catalogType == CatalogType.LIVE_TV,
                        playbackHasBeenReady, error.errorCode, httpStatus,
                        playlistStalled = error.causeSequence().any {
                            it is androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistStuckException ||
                                it is androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker.PlaylistResetException
                        })) {
                    val missingLiveSegment = player.currentManifest is androidx.media3.exoplayer.hls.HlsManifest &&
                        httpStatus in setOf(404, 410)
                    if ((missingLiveSegment || error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) &&
                        liveEdgeRecovery.claimRecovery()) {
                        playbackError = null
                        startupTimedOut = false
                        android.util.Log.w("NikTvPlayback", "Recovering live playlist at default position; code=${error.errorCode} http=$httpStatus")
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.play()
                        return
                    }
                    if (liveRecovery.claimRecovery()) {
                        liveRefreshPending = true
                        playbackError = null
                        startupTimedOut = false
                        android.util.Log.w("NikTvPlayback", "Refreshing interrupted live stream; code=${error.errorCode} http=$httpStatus")
                        retryScope.launch {
                            if (currentLocalPlayer === player && playbackRequested) currentStreamRetry(0L)
                        }
                        return
                    }
                }
                if (player === localPlayer && shouldRecoverWithoutAudio(
                        audioFailureFallbackEnabled,
                        audioDisabledAfterFailure,
                        error.errorCode
                    )
                ) {
                    audioDisabledAfterFailure = true
                    playbackError = null
                    startupTimedOut = false
                    decoderRecoveryInProgress = false
                    // Reuse the same player, position, video decoder selection and play intent.
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
                    android.util.Log.w("NikTvAudio", "Audio output failed; continuing video only")
                    player.prepare()
                    return
                }
                val failedDecoder =
                    FailedDecoderRegistry.record(
                        context,
                        error,
                        playbackScope,
                        activeDecoderSession,
                        rememberFailure = media.catalogType != CatalogType.LIVE_TV
                    )

                val authorizationFailure = httpStatus in setOf(401, 403)
                decoderFailurePending = failedDecoder != null
                playbackFailureCode = error.errorCode
                if (failedDecoder != null) android.util.Log.w("NikTvPlayback",
                    "Decoder failure codec=$failedDecoder recoveryCount=${media.decoderRecoveryCount} requested=$playbackRequested code=${error.errorCode}")

                when {
                    authorizationFailure && !media.externalPlayback &&
                        media.authorizationRetryCount == 0 -> {

                        playbackError =
                            "Stream authorization expired. Requesting a fresh playback link…"
                        controlsVisible = true

                        retryScope.launch {
                            delay(350L)

                            if (!playbackRequested) return@launch
                            onPlaybackAuthorizationFailure(
                                player.currentPosition
                                    .coerceAtLeast(0L)
                            )
                        }
                    }

                    player === localPlayer && playbackRequested && httpStatus == null &&
                        error.errorCode in setOf(PlaybackException.ERROR_CODE_TIMEOUT,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT) &&
                        handleStartupTimeout(effectiveEngine, player.currentPosition, playbackHasBeenReady) -> Unit

                    player === localPlayer && effectiveEngine.isMedia3Player() &&
                        engineFallback.claimContainer(selectedPlayerChoice, canSwitchEngines(), error.errorCode, httpStatus) -> {
                        // The same bytes may be supported by VLC even when Media3 cannot
                        // recognize their container. Keep Auto, URL, headers and pause intent.
                        engineSwitchResumePosition = containerFallbackPosition(media.catalogType,
                            player.currentPosition, engineSwitchResumePosition, playbackHasBeenReady)
                        playbackError = null
                        startupTimedOut = false
                        decoderRecoveryInProgress = false
                        sessionEngineOverride = PlaybackEngine.VLC
                        android.util.Log.w("NikTvPlayback", "Auto container fallback to VLC; code=${error.errorCode}")
                    }

                    failedDecoder != null && allowDecoderRecovery(media.decoderRecoveryCount) -> {
                        /*
                         * MTK_AVC_RUNTIME_RECOVERY_V14
                         *
                         * Decoder failure is device-side, not a portal/VOD
                         * failure. Hide the fatal overlay and recreate the player
                         * near its current position. A software runtime failure
                         * gets one fresh instance; other failures exclude the codec.
                         */
                        playbackError = null
                        startupTimedOut = false
                        controlsVisible = false
                        controlsFocused = false
                        decoderRecoveryInProgress = true

                        val recoveryPosition =
                            (
                                player.currentPosition -
                                    1_500L
                                )
                                .coerceAtLeast(0L)

                        retryScope.launch {
                            delay(250L)

                            if (currentLocalPlayer !== player) return@launch
                            // Recreating a failed decoder is also necessary while paused.
                            // Commit the latest intent before the host replaces its player.
                            onPlaybackIntentChanged(playbackRequested)

                            onRetryAlternateDecoder(
                                recoveryPosition
                            )
                        }
                    }

                    effectiveEngine.isMedia3Player() &&
                        media.separateAudioUrl == null &&
                        player === localPlayer && httpStatus == null &&
                        automaticLivePlayerFallback(selectedPlayerChoice, media.catalogType == CatalogType.LIVE_TV,
                            playbackRequested, media.offlinePlayback, vlcHeaderOptions(media.streamRequestHeaders) != null,
                            error.errorCode) && engineFallback.claimSwitch(selectedPlayerChoice, canSwitchEngines()) -> {
                        // One compatible-engine handoff for Auto. Retain the chosen preference,
                        // resolved URL, headers and queue; never retry an authorization failure here.
                        playbackError = null
                        decoderRecoveryInProgress = false
                        engineSwitchResumePosition = 0L
                        sessionEngineOverride = PlaybackEngine.VLC
                        android.util.Log.w("NikTvPlayback", "Auto live decoder fallback to VLC; code=${error.errorCode}")
                    }

                    else -> {
                        decoderRecoveryInProgress = false

                        playbackError = buildString {
                            append(
                                error.errorCodeName
                                    .replace('_', ' ')
                                    .lowercase()
                                    .replaceFirstChar(
                                        Char::uppercase
                                    )
                            )

                            error.cause
                                ?.message
                                ?.takeIf {
                                    it.isNotBlank()
                                }
                                ?.let {
                                    append("\n")
                                    append(it)
                                }
                        }

                        controlsVisible = true
                    }
                }
            }
        }
        player.addListener(listener)

        onDispose { retryScope.coroutineContext[kotlinx.coroutines.Job]?.cancel(); player.removeListener(listener) }
    }
    LaunchedEffect(playbackState, playbackHasBeenReady, decoderRecoveryInProgress) {
        bufferingIndicatorVisible = when {
            decoderRecoveryInProgress -> true
            playbackState == Player.STATE_IDLE -> true
            playbackState != Player.STATE_BUFFERING -> false
            !playbackHasBeenReady -> true
            else -> {
                // Do not flash a full-screen reconnect notice for sub-second
                // jitter. Longer interruptions are still shown to the viewer.
                delay(750L)
                playbackState == Player.STATE_BUFFERING
            }
        }
    }
    DisposableEffect(player, media.progressKey, localLease) {
        onDispose {
            if (media.catalogType in setOf(CatalogType.MOVIES, CatalogType.SERIES)) {
                onProgress(
                    media.progressKey,
                    player.currentPosition,
                    player.duration
                )
            }
            if (player === localLease?.player) {
                localLease.releaseOnce()
            }
        }
    }
    PauseTvPlaybackInBackground {
        if (media.catalogType in setOf(CatalogType.MOVIES, CatalogType.SERIES)) {
            onProgress(media.progressKey, player.currentPosition, player.duration)
        }
        playbackRequested = false
        player.pause()
        controlsVisible = true
    }
    DisposableEffect(pipActivity) {
        pipActivity?.setPlayerActiveForPip(true)
        pipActivity?.pipModeListener = { entered ->
            inPictureInPicture = entered
            if (entered) {
                controlsVisible = false
                controlsFocused = false
            }
        }
        onDispose {
            pipActivity?.pipModeListener = null
            pipActivity?.setPlayerActiveForPip(false)
        }
    }
    DisposableEffect(activity, focusMode) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (focusMode) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(player, media.progressKey) {
        var lastProgressSave = android.os.SystemClock.elapsedRealtime()
        var lastHealthSample = lastProgressSave
        val recoveryWindow = androidx.media3.common.Timeline.Window()
        while (true) {
            delay(1_000)
            if (media.catalogType == CatalogType.LIVE_TV) {
                livePlaybackElapsedMillis = livePlaybackClock.sample(
                    android.os.SystemClock.elapsedRealtime(), player.isPlaying
                )
                LiveTvRecorder.reportPlaybackElapsed(media.url, livePlaybackElapsedMillis, owner = media.userScope)
                if (player === localPlayer && !media.offlinePlayback) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val active = playbackLifecycleOwner.lifecycle.currentState.isAtLeast(
                        androidx.lifecycle.Lifecycle.State.STARTED)
                    val eligible = active && playbackRequested && playbackHasBeenReady &&
                        playbackError == null && !liveRefreshPending &&
                        player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                    // The UI elapsed clock advances when an engine claims it is playing,
                    // even if the native media clock is frozen. Recovery needs real progress.
                    val timeline = player.currentTimeline
                    val windowOffset = if (!timeline.isEmpty && player.currentMediaItemIndex >= 0)
                        timeline.getWindow(player.currentMediaItemIndex, recoveryWindow).positionInFirstPeriodMs else 0L
                    val streamPosition = liveRecoveryPosition(player.currentPosition, windowOffset)
                    liveEdgeRecovery.observePlayback(now, streamPosition, eligible)
                    if (liveRecovery.shouldRecover(now, streamPosition, eligible,
                            player.playbackState == Player.STATE_ENDED)) {
                        liveRefreshPending = true
                        android.util.Log.w("NikTvPlayback", "Refreshing stopped/stalled ${effectiveEngine.playerChoiceLabel()} live stream")
                        currentStreamRetry(0L)
                    } else if (liveRecovery.unrecoverable(now, eligible, player.playbackState == Player.STATE_ENDED)) {
                        playbackError = "The live stream stopped. Retry to refresh the stream, or choose another player."
                        controlsVisible = true
                    }
                }
            }
            if (com.nikhil.niktv.BuildConfig.DEBUG && media.catalogType == CatalogType.LIVE_TV && playbackRequested &&
                android.os.SystemClock.elapsedRealtime() - lastHealthSample >= 15_000L) {
                val exo = player as? ExoPlayer
                val counters = exo?.videoDecoderCounters
                counters?.ensureUpdated()
                android.util.Log.i("NikTvPlaybackHealth", "engine=$effectiveEngine positionMs=${player.currentPosition} " +
                    "bufferedMs=${player.totalBufferedDuration} playing=${player.isPlaying} " +
                    "suppression=${player.playbackSuppressionReason} frames=${counters?.renderedOutputBufferCount} " +
                    "dropped=${counters?.droppedBufferCount}")
                lastHealthSample = android.os.SystemClock.elapsedRealtime()
            }
            position = buttonSeekTarget.displayPosition(player.currentPosition.coerceAtLeast(0L), android.os.SystemClock.elapsedRealtime())
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            if (onVideoFramesRendered != null) {
                (player as? androidx.media3.exoplayer.ExoPlayer)?.videoDecoderCounters?.let { counters ->
                    counters.ensureUpdated()
                    onVideoFramesRendered(counters.renderedOutputBufferCount)
                }
            }
            videoDetails = (player as? androidx.media3.exoplayer.ExoPlayer)?.videoFormat?.let { format ->
                buildList {
                    if (format.width > 0 && format.height > 0) add("${format.width}×${format.height}")
                    format.sampleMimeType?.substringAfter('/')?.uppercase(Locale.ROOT)?.let(::add)
                    if (format.bitrate > 0) add("%.1f Mbps".format(Locale.ROOT, format.bitrate / 1_000_000f))
                }.joinToString(" · ")
            }.orEmpty()
            if (media.catalogType in setOf(CatalogType.MOVIES, CatalogType.SERIES) &&
                android.os.SystemClock.elapsedRealtime() - lastProgressSave >= 5_000L) {
                onProgress(media.progressKey, player.currentPosition, player.duration)
                lastProgressSave = android.os.SystemClock.elapsedRealtime()
            }
        }
    }
    val torrentStartupProgress = LocalPlaybackDownloadProgress.current
    LaunchedEffect(player, attemptReadiness) {
        val deadline = if (torrentDownloadEnabled) PlaybackStartupDeadline(100_000L, 600_000L)
            else PlaybackStartupDeadline()
        while (!playbackHasBeenReady && playbackError == null) {
            if (deadline.expired(android.os.SystemClock.elapsedRealtime(),
                    playbackRequested && playbackLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
                        player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                    playbackState == Player.STATE_READY, torrentStartupProgress?.value?.downloadedBytes ?: 0L)) {
                if (player === localPlayer && handleStartupTimeout(effectiveEngine, player.currentPosition)) break
                startupTimedOut = true
                controlsVisible = true
                player.pause()
                break
            }
            delay(250L)
        }
    }
    // Observe only the final failure after the existing authorization/decoder/live recovery paths.
    if (onTerminalPlaybackFailure != null) {
        val lifecycleState by playbackLifecycleOwner.lifecycle.currentStateFlow.collectAsState()
        var reported by remember(player, media.playbackAttemptId) { mutableStateOf(false) }
        LaunchedEffect(player, media.playbackAttemptId, playbackError, startupTimedOut, playbackRequested,
            decoderRecoveryInProgress, lifecycleState) {
            val authorizationPending = !media.externalPlayback && media.authorizationRetryCount == 0 &&
                playbackError?.startsWith("Stream authorization expired.") == true
            if (!reported && (playbackError != null || startupTimedOut) && !authorizationPending &&
                !decoderRecoveryInProgress && (playbackRequested || startupTimedOut) &&
                lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                reported = true
                onTerminalPlaybackFailure()
            }
        }
    }
    /*
     * SHOWCASE_EMBEDDED_CONTROLS_TIMEOUT_V11
     *
     * Player controls already used controlsTimeoutSeconds for standalone /
     * fullscreen playback (3 seconds by default). Apply the same timeout to
     * the Showcase embedded player.
     *
     * Do not dismiss controls while the user is actively focused on one of
     * the embedded control buttons. When focus is on the video surface, the
     * overlay disappears after the configured timeout.
     */
    LaunchedEffect(
        controlsVisible,
        controlsFocused,
        dpadInteraction,
        isPlaying,
        draggingOffline,
        controlsTimeoutSeconds,
        media.progressKey,
        embeddedMode,
        queueVisible,
        pictureEditorVisible,
        playerOptionsOpen,
        programmeGuideOpen,
        moreOptionsOpen,
        watching.awaiting
    ) {
        val canAutoHide =
            !draggingOffline &&
            controlsVisible &&
                isPlaying &&
                playbackError == null &&
                !startupTimedOut
                && !queueVisible
                && !pictureEditorVisible
                && !playerOptionsOpen
                && !programmeGuideOpen
                && !moreOptionsOpen
                && !watching.awaiting

        if (
            canAutoHide &&
            controlsTimeoutSeconds != PLAYER_CONTROLS_TIMEOUT_INFINITE
        ) {
            delay(
                controlsTimeoutSeconds
                    .coerceIn(1, 30) * 1_000L
            )

            controlsVisible = false
            controlsFocused = false

            /*
             * Standalone/fullscreen keeps the previous behavior of returning
             * focus to PlayerView. In embedded Showcase mode the video surface
             * already owns focus when this timeout normally fires; requesting
             * focus again would trigger its focus listener and immediately
             * show the controls again.
             */
            if (embeddedMode) {
                suppressNextEmbeddedPlayerFocusHandoff = true
                playerViewRef?.requestFocus()
            }
        }
    }
    LaunchedEffect(playbackError, startupTimedOut, media.progressKey, watching.awaiting) {
        if ((playbackError != null || startupTimedOut) && !currentPlayerOptionsOpen && !watching.awaiting) {
            delay(120L)
            if (!currentPlayerOptionsOpen && !watching.awaiting) runCatching { errorRetryFocusRequester.requestFocus() }
        }
    }
    fun showControlsAndFocusPlayPause() {
        controlsOpeningFocus.requestFromVideo()
        controlsVisible = true
    }

    fun showEpisodeQueue() {
        if (!focusMode || !hasPlaybackQueue) return
        if (!easyPlayer) {
            controlsVisible = false
            controlsFocused = false
        }
        queueRevealDragging = false
        queueRevealProgress = 1f
        queueVisible = true
    }

    /*
     * FULLSCREEN_COMPOSE_VIDEO_FOCUS_V19
     *
     * Standalone/fullscreen playback must not leave Android PlayerView as the
     * resting D-pad focus target. Some TV devices draw a focused-view treatment
     * over PlayerView, which makes the video look selected/dim.
     *
     * Hidden controls therefore park focus on a transparent Compose target.
     * Embedded Showcase playback keeps its native PlayerView focus bridge.
     */
    LaunchedEffect(
        controlsVisible,
        queueVisible,
        pictureEditorVisible,
        playerOptionsOpen,
        embeddedMode,
        inPictureInPicture,
        introAvailable,
        showAutoPlayPrompt,
        media.progressKey,
        watching.awaiting
    ) {
        if (
            !embeddedMode &&
            !controlsVisible &&
            !showAutoPlayPrompt &&
            !queueVisible &&
            !pictureEditorVisible &&
            !playerOptionsOpen &&
            !inPictureInPicture &&
            !watching.awaiting
        ) {
            delay(40L)
            runCatching { (if (introAvailable && directionalInput) skipIntroFocusRequester else videoSurfaceFocusRequester).requestFocus() }
        }
    }

    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) extraControlsOpen = false
    }
    fun skipIntro() {
        val actualDuration = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: return
        val range = introSettings.timings.effective ?: return
        if (!player.isCurrentMediaItemSeekable || !range.contains(player.currentPosition, actualDuration)) return
        player.seekTo(range.endMillis)
        position = range.endMillis
        // A seek preserves playWhenReady, including a user's explicit pause.
        runCatching { if (controlsVisible) playPauseFocusRequester.requestFocus() else videoSurfaceFocusRequester.requestFocus() }
    }
    BackHandler {
        watching.interact()
        when {
            programmeGuideOpen -> programmeGuideOpen = false
            moreOptionsOpen -> moreOptionsOpen = false
            queueVisible -> queueVisible = false
            pictureEditorVisible -> {
                pictureEditorVisible = false
                appearancePreview = null
            }
            controlsVisible -> {
                if (embeddedMode && playerViewRef != null) {
                    suppressNextEmbeddedPlayerFocusHandoff = true
                    playerViewRef?.requestFocus()
                } else {
                    runCatching { videoSurfaceFocusRequester.requestFocus() }
                }
                controlsVisible = false
                controlsFocused = false
            }
            // Hide visible controls first; the next Back leaves playback.
            startFullscreen -> onBack()
            focusMode -> {
                focusMode = false
                onFullscreenChanged?.invoke(false)
                controlsVisible = true
            }
            else -> onBack()
        }
    }
    PlayerSurfaceHost(
        modifier
            .fillMaxSize()
            .playerQueueSwipeObserver(
                enabled = swipeControls.channels && focusMode && hasPlaybackQueue && !pictureEditorVisible,
                onOpen = ::showEpisodeQueue
            )
            .playerRemoteBack(controlsVisible || showAutoPlayPrompt)
            .playerUpNextControls(showAutoPlayPrompt, ::showControlsAndFocusPlayPause)
            .playerActivityObserver {
                dpadInteraction++
                watching.interact()
            }
            .cricketScoreEntry(cricketScores, !controlsVisible && !queueVisible && !playerOptionsOpen && !inPictureInPicture) { showControlsAndFocusPlayPause() }
            .cricketScoreMovement(cricketScores)
            .playerMediaKeys(playbackRequested) { requested ->
                playbackRequested = requested
                if (requested) player.play() else player.pause()
                controlsVisible = true
                dpadInteraction++
            }
            .background(Color.Black)
            .then(if (focusMode || inPictureInPicture) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
            .clipToBounds()
    ) {
        PlayerVideoLayer {
        // AndroidView instances survive recomposition by default. When autoplay advances to
        // another episode, recreate PlayerView so its touch/key listeners capture the new
        // episode's player and Compose control state instead of the disposed episode's state.
        key(media.progressKey) {
            AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    val playerView = this
                    playerViewRef = this
                    this.player = player
                    useController = false
                    // Embedded Showcase needs native View focus as its
                    // rail-to-player bridge. Standalone/fullscreen keeps focus
                    // in Compose so the video surface never looks selected.
                    isFocusable = embeddedMode
                    isFocusableInTouchMode = embeddedMode
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        defaultFocusHighlightEnabled = false
                    }
                    setOnFocusChangeListener { _, hasFocus ->
                        if (hasFocus && embeddedMode) {
                            if (suppressNextEmbeddedPlayerFocusHandoff) {
                                suppressNextEmbeddedPlayerFocusHandoff = false
                            } else {
                                controlsVisible = true

                                /*
                                 * The Showcase rail intentionally dismisses the
                                 * embedded overlay whenever browsing owns focus.
                                 * Once that has happened, a non-touch focus entry
                                 * into PlayerView is a deliberate D-pad move into
                                 * the player, so bridge native View focus back to
                                 * Compose by focusing Play/Pause.
                                 *
                                 * Keeping the handoff armed by the existing
                                 * dismiss counter avoids recreating the old
                                 * startup focus-steal that embedded mode was
                                 * designed to prevent.
                                 */
                                if (
                                    embeddedPlayerFocusHandoffArmed &&
                                    !playerView.isInTouchMode
                                ) {
                                    showControlsAndFocusPlayPause()
                                }
                            }
                        }
                    }
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    var lastFocus = Offset.Zero
                    var lastTouch = Offset.Zero
                    var gestureStartY = 0f
                    var gestureStartValue = 0f
                    var brightnessGesture = false
                    var levelGestureEligible = false
                    var adjustingLevel = false
                    var gestureConsumed = false
                    var tapCandidate = false
                    var gestureStartX = 0f
                    var lastTapAtMillis = 0L
                    var lastTapOnRight = false
                    var pendingSingleTap: Runnable? = null
                    var queueGestureOwned = false
                    val tapSlop = 14f * resources.displayMetrics.density
                    fun applyVideoTransform() {
                        videoSurfaceView?.apply {
                            scaleX = videoScale
                            scaleY = videoScale
                            translationX = videoOffset.x
                            translationY = videoOffset.y
                        }
                    }
                    fun moveVideoBy(delta: Offset) {
                        val maxX = playerView.width * (videoScale - 1f) / 2f
                        val maxY = playerView.height * (videoScale - 1f) / 2f
                        videoOffset = Offset(
                            (videoOffset.x + delta.x).coerceIn(-maxX, maxX),
                            (videoOffset.y + delta.y).coerceIn(-maxY, maxY)
                        )
                        applyVideoTransform()
                    }
                    val scaleDetector = ScaleGestureDetector(viewContext, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                            if (!currentPinchToZoomEnabled) return false
                            lastFocus = Offset(detector.focusX, detector.focusY)
                            return true
                        }

                        override fun onScale(detector: ScaleGestureDetector): Boolean {
                            if (!currentPinchToZoomEnabled) return false
                            val newScale = (videoScale * detector.scaleFactor).coerceIn(1f, 3f)
                            val focus = Offset(detector.focusX, detector.focusY)
                            if (newScale == 1f) videoOffset = Offset.Zero
                            else {
                                val pan = focus - lastFocus
                                val maxX = playerView.width * (newScale - 1f) / 2f
                                val maxY = playerView.height * (newScale - 1f) / 2f
                                videoOffset = Offset(
                                    (videoOffset.x + pan.x).coerceIn(-maxX, maxX),
                                    (videoOffset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            }
                            videoScale = newScale
                            lastFocus = focus
                            applyVideoTransform()
                            return true
                        }
                    })
                    setOnKeyListener { _, keyCode, keyEvent ->
                        if (keyEvent.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && keyEvent.repeatCount > 0) return@setOnKeyListener true
                        if (
                            keyCode in setOf(
                                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                                KeyEvent.KEYCODE_MEDIA_REWIND
                            ) &&
                            keyEvent.repeatCount > 0
                        ) return@setOnKeyListener true

                        /*
                         * AndroidView's factory listener survives ordinary
                         * recomposition. Always control the PlayerView's
                         * currently adopted player rather than the player that
                         * happened to be captured when the View was created.
                         */
                        val keyPlayer =
                            playerView.player
                                ?: return@setOnKeyListener false

                        if (keyCode != KeyEvent.KEYCODE_BACK) { dpadInteraction++; watching.interact() }
                        when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                showControlsAndFocusPlayPause()
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                playbackRequested = !playbackRequested
                                if (playbackRequested) keyPlayer.play()
                                else keyPlayer.pause()
                                controlsVisible = true
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                playbackRequested = true
                                keyPlayer.play()
                                controlsVisible = true
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                playbackRequested = false
                                keyPlayer.pause()
                                controlsVisible = true
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                if (
                                    media.catalogType == CatalogType.LIVE_TV &&
                                    hasPlaybackQueue
                                ) {
                                    onPlayNext()
                                } else if (media.catalogType != CatalogType.LIVE_TV) {
                                    val maxPosition =
                                        keyPlayer.duration
                                            .takeIf { it > 0L }
                                            ?: Long.MAX_VALUE
                                    keyPlayer.seekTo(
                                        (keyPlayer.currentPosition + seekStepMs)
                                            .coerceAtMost(maxPosition)
                                    )
                                    controlsVisible = true
                                }
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                                if (
                                    media.catalogType == CatalogType.LIVE_TV &&
                                    hasPlaybackQueue
                                ) {
                                    onPlayPrevious()
                                } else if (media.catalogType != CatalogType.LIVE_TV) {
                                    keyPlayer.seekTo(
                                        (keyPlayer.currentPosition - seekStepMs)
                                            .coerceAtLeast(0L)
                                    )
                                    controlsVisible = true
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT,
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                showControlsAndFocusPlayPause()
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                showControlsAndFocusPlayPause()
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                showControlsAndFocusPlayPause()
                                true
                            }
                            else -> false
                        }
                    }
                    setOnTouchListener { touchedView, event ->
                        if (queueGestureOwned && !currentSwipeControls.channels) {
                            queueGestureOwned = false
                            queueRevealDragging = false
                            queueRevealProgress = 0f
                        }
                        scaleDetector.onTouchEvent(event)
                        var panned = false
                        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_CANCEL ||
                            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) offlineTouch.cancel()
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                val topSystemGestureInset =
                                    48f * resources.displayMetrics.density
                                if (
                                    focusMode &&
                                    event.y < topSystemGestureInset
                                ) {
                                    // Reserve the top edge for Android's transient
                                    // status/navigation-bar reveal gesture.
                                    return@setOnTouchListener false
                                }
                                dpadInteraction++
                                watching.interact()
                                lastTouch = Offset(event.x, event.y)
                                gestureStartX = event.x
                                gestureStartY = event.y
                                // Reserve the outer quarters for level gestures. The
                                // entire middle half belongs to the playback queue,
                                // even while the controls are visible.
                                val sideBand = playerView.width * 0.25f
                                val brightnessBand = currentSwipeControls.brightness && event.x <= sideBand
                                val volumeBand = currentSwipeControls.volume && event.x >= playerView.width - sideBand
                                levelGestureEligible = brightnessBand || volumeBand
                                brightnessGesture = brightnessBand
                                adjustingLevel = false
                                gestureConsumed = false
                                tapCandidate = true
                                queueGestureOwned =
                                    currentSwipeControls.channels && focusMode &&
                                        queueGesturesAllowed && hasPlaybackQueue &&
                                        !pictureEditorVisible &&
                                        !playerOptionsOpen &&
                                        com.nikhil.niktv.ui.mediaListStart(event.x, event.y, playerView.width, playerView.height)
                                gestureStartValue = when {
                                    !levelGestureEligible -> 0f
                                    brightnessGesture -> {
                                        val windowValue = activity?.window?.attributes?.screenBrightness ?: -1f
                                        if (windowValue >= 0f) windowValue else {
                                            Settings.System.getInt(viewContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
                                        }
                                    }
                                    else -> {
                                        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                                            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    }
                                }
                            }
                            MotionEvent.ACTION_POINTER_DOWN -> {
                                lastTouch = Offset(event.x, event.y)
                                // A disabled pinch must not become a tap when the fingers lift.
                                tapCandidate = false
                                gestureConsumed = true
                            }
                            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                                val movement = Offset(event.x, event.y) - lastTouch
                                if (movement.getDistance() > tapSlop) tapCandidate = false
                                val queueSwipeDistance = gestureStartY - event.y
                                if (media.offlinePlayback && !adjustingLevel && !gestureConsumed && videoScale <= 1f && player.isCurrentMediaItemSeekable &&
                                    offlineTouch.drag(position, duration, event.x - gestureStartX, event.y - gestureStartY,
                                        playerView.width, playerView.resources.displayMetrics.density, seekStepMs)) {
                                    pendingSingleTap?.let(playerView::removeCallbacks)
                                    pendingSingleTap = null
                                    tapCandidate = false
                                    queueGestureOwned = false
                                    controlsVisible = true
                                    return@setOnTouchListener true
                                }
                                if (queueGestureOwned) {
                                    val progress =
                                        (queueSwipeDistance / (playerView.height * 0.32f))
                                            .coerceIn(0f, 1f)
                                    if (progress > 0f && gestureStartY - event.y > maxOf(tapSlop.toFloat(), kotlin.math.abs(event.x - gestureStartX))) {
                                        queueVisible = true
                                        queueRevealDragging = true
                                        queueRevealProgress = progress
                                        controlsVisible = false
                                        controlsFocused = false
                                        gestureConsumed = true
                                    }
                                    Unit
                                } else if (currentPinchToZoomEnabled && videoScale > 1f) {
                                    val current = Offset(event.x, event.y)
                                    val delta = current - lastTouch
                                    if (delta.getDistance() > 1f) {
                                        moveVideoBy(delta)
                                        panned = true
                                    }
                                    lastTouch = current
                                } else {
                                    val deltaY = gestureStartY - event.y
                                    if (
                                        levelGestureEligible && (if (brightnessGesture) currentSwipeControls.brightness else currentSwipeControls.volume) &&
                                        (adjustingLevel || kotlin.math.abs(deltaY) > 24f * resources.displayMetrics.density)
                                    ) {
                                        adjustingLevel = true
                                        val level = (gestureStartValue + deltaY / playerView.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        if (brightnessGesture) {
                                            activity?.window?.attributes = activity?.window?.attributes?.apply { screenBrightness = level.coerceAtLeast(0.01f) }
                                        } else {
                                            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (level * max).toInt(), 0)
                                        }
                                        levels.show(brightnessGesture, level)
                                    }
                                }
                            }
                            MotionEvent.ACTION_CANCEL -> {
                                tapCandidate = false
                                adjustingLevel = false
                                levels.clear()
                            }
                            MotionEvent.ACTION_UP -> {
                                if (offlineTouch.finish(finishOfflineSeek)) {
                                    dpadInteraction++
                                    return@setOnTouchListener true
                                }
                                if (queueGestureOwned) {
                                    queueRevealDragging = false
                                    if (queueRevealProgress >= 0.18f) {
                                        queueRevealProgress = 1f
                                        queueVisible = true
                                    } else {
                                        queueRevealProgress = 0f
                                        queueVisible = false
                                    }
                                    queueGestureOwned = false
                                }
                                val offlineSwipe = if (media.offlinePlayback && !adjustingLevel && !gestureConsumed && !panned && !scaleDetector.isInProgress)
                                    com.nikhil.niktv.ui.offlineSwipeDirection(event.x - gestureStartX, event.y - gestureStartY, playerView.resources.displayMetrics.density)
                                else 0
                                if (offlineSwipe != 0) {
                                    controlsVisible = true
                                    pendingSingleTap?.let(playerView::removeCallbacks)
                                    pendingSingleTap = null
                                    currentOfflineSkip(offlineSwipe * seekStepMs)
                                    return@setOnTouchListener true
                                }
                                if (tapCandidate && !gestureConsumed && !adjustingLevel && !scaleDetector.isInProgress) {
                                    if (media.offlinePlayback) offlineTouch.ripple(event.x, event.y)
                                    if (media.offlinePlayback && com.nikhil.niktv.ui.offlineTapSide(event.x, playerView.width) == 0) {
                                        pendingSingleTap?.let(playerView::removeCallbacks)
                                        pendingSingleTap = null
                                        playbackRequested = !playbackRequested
                                        if (playbackRequested) player.play() else player.pause()
                                        return@setOnTouchListener true
                                    }
                                    val tappedOnRight = event.x >= playerView.width / 2f
                                    val doubleTap =
                                        (media.offlinePlayback || hasPlaybackQueue) && pendingSingleTap != null &&
                                            tappedOnRight == lastTapOnRight &&
                                            event.eventTime - lastTapAtMillis in
                                                1..ViewConfiguration.getDoubleTapTimeout().toLong()
                                    if (doubleTap) {
                                        pendingSingleTap?.let(playerView::removeCallbacks)
                                        pendingSingleTap = null
                                        if (media.offlinePlayback) {
                                            controlsVisible = true
                                            currentOfflineSkip(if (tappedOnRight) seekStepMs else -seekStepMs)
                                            return@setOnTouchListener true
                                        }
                                        lastTapAtMillis = 0L
                                        advancing = true
                                        if (tappedOnRight) currentOnPlayNext()
                                        else currentOnPlayPrevious()
                                    } else {
                                        lastTapAtMillis = event.eventTime
                                        lastTapOnRight = tappedOnRight
                                        val targetVisibility = !controlsVisible
                                        if (media.offlinePlayback || hasPlaybackQueue) {
                                            pendingSingleTap?.let(playerView::removeCallbacks)
                                            val singleTapAction = Runnable {
                                                controlsVisible = targetVisibility
                                                pendingSingleTap = null
                                            }
                                            pendingSingleTap = singleTapAction
                                            playerView.postDelayed(
                                                singleTapAction,
                                                ViewConfiguration.getDoubleTapTimeout().toLong(),
                                            )
                                        } else {
                                            controlsVisible = targetVisibility
                                        }
                                    }
                                    gestureConsumed = true
                                }
                            }
                        }
                        // Claim the gesture at ACTION_DOWN. The old Media3 controller
                        // used to do this for us; without it Android would stop sending
                        // pointer-down/move/up events, breaking tap, pinch and pan.
                        val ownsGesture = event.actionMasked == MotionEvent.ACTION_DOWN
                        val consumed = ownsGesture ||
                            gestureConsumed || scaleDetector.isInProgress || event.pointerCount > 1 || panned || adjustingLevel
                        if (consumed && !ownsGesture) gestureConsumed = true
                        consumed
                    }
                }
            },
            update = { playerView ->
                if (playerView.player !== player) playerView.player = player
                playerView.subtitleView?.applySubtitleAppearance(subtitleAppearance, bottomInsetDp = if (controlsVisible && !previewingCaptions) 118 else 24)
                val mpvPlayer = player as? MpvPlayerAdapter
                if (mpvSupportedSdk(android.os.Build.VERSION.SDK_INT)) mpvPlayer?.setVideoSizing(resizeMode)
                val requestedResizeMode = if (mpvPlayer != null) AspectRatioFrameLayout.RESIZE_MODE_FILL else when (resizeMode) {
                    VideoResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    VideoResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    VideoResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    VideoResizeMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
                if (playerView.resizeMode != requestedResizeMode) {
                    playerView.resizeMode = requestedResizeMode
                }
                playerView.videoSurfaceView?.apply {
                    val modeScale = if (mpvPlayer == null && resizeMode == VideoResizeMode.ZOOM) 1.25f else 1f
                    val gestureScale = if (resizePreview != null || !pinchToZoomEnabled) 1f else videoScale
                    val gestureOffset = if (resizePreview != null || !pinchToZoomEnabled) Offset.Zero else videoOffset
                    scaleX = gestureScale * modeScale
                    scaleY = gestureScale * modeScale
                    translationX = gestureOffset.x
                    translationY = gestureOffset.y
                }
            },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (!focusMode && !inPictureInPicture && !embeddedMode) Modifier.padding(
                        top = if (compactPlayerSpacing) 58.dp else 76.dp,
                        bottom = if (compactPlayerSpacing) 112.dp else 148.dp
                    ) else Modifier)
            )
        }
        DownloadedSubtitleOverlay(
            file = externalSubtitleFile,
            positionMs = position,
            delayMs = subtitleDelayMs,
            enabled = externalSubtitleEnabled && externalSubtitleFile?.extension?.let(::downloadedSubtitleUsesOverlay) == true,
            appearance = subtitleAppearance,
            modifier = Modifier.fillMaxSize().padding(bottom = if (controlsVisible && !previewingCaptions) 118.dp else 24.dp)
        )
        // Keep the video focus target mounted while controls are visible.
        // Back must transfer ownership before removing the focused controls;
        // otherwise a score badge or another overlay becomes the fallback.
        if (
            !embeddedMode &&
            !queueVisible &&
            !pictureEditorVisible &&
            (!playerOptionsOpen || cricketScores.badgeHasFocus) &&
            !inPictureInPicture
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(videoSurfaceFocusRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.type != ComposeKeyEventType.KeyDown) {
                            false
                        } else {
                            when (event.key) {
                                ComposeKey.DirectionDown -> {
                                    val entered = introAvailable && runCatching { skipIntroFocusRequester.requestFocus() }.getOrDefault(false)
                                    if (!entered) { dpadInteraction++; showControlsAndFocusPlayPause() }
                                    true
                                }
                                ComposeKey.DirectionCenter,
                                ComposeKey.Enter,
                                ComposeKey.DirectionLeft,
                                ComposeKey.DirectionRight,
                                ComposeKey.DirectionUp -> {
                                    dpadInteraction++
                                watching.interact()
                                    showControlsAndFocusPlayPause()
                                    true
                                }
                                else -> false
                            }
                        }
                    }
                    .focusable()
            )
        }

        VideoAppearanceOverlay(activeAppearanceProfile)

        }
        PlayerControlsLayer(transition = controlsTransition, previewingCaptions = previewingCaptions, openingFocus = controlsOpeningFocus,
            entryRequester = playPauseFocusRequester,
            entryAllowed = controlsVisible && !playerOptionsOpen && returnControlFocus == null &&
                !restorePlayerSwitchFocus && playbackError == null && !startupTimedOut && !watching.awaiting) {
            val seekable = duration > 0L && media.catalogType != CatalogType.LIVE_TV
            val topDownRequester = if (seekable) progressFocusRequester else if (hideTransportForSettings) extraControlsRequester else playPauseFocusRequester
            val firstMediaActionRequester = if (media.catalogType == CatalogType.LIVE_TV && recordingThisChannel) {
                recordingPauseFocusRequester
            } else {
                downloadFocusRequester
            }


            val firstQuickActionRequester = when {
                !easyPlayer && media.catalogType == CatalogType.LIVE_TV -> programmeGuideFocusRequester
                introAvailable -> skipIntroFocusRequester
                showEasyList -> easyListRequester
                extraControlsOpen -> settingsRibbon.firstOr(extraControlsRequester)
                else -> extraControlsRequester
            }
            val lastPlaybackActionRequester = when {
                media.nextEpisode != null -> nextFocusRequester
                seekable -> forwardFocusRequester
                else -> playPauseFocusRequester
            }
            val lastQuickActionRequester = when {
                hideTransportForSettings -> extraControlsRequester
                showEasyList -> easyListRequester
                !easyPlayer && media.catalogType == CatalogType.LIVE_TV -> downloadFocusRequester
                introAvailable -> skipIntroFocusRequester
                else -> lastPlaybackActionRequester
            }
            val controlRowScrollState = rememberScrollState()
            val playbackDetailLines = buildList {
                add(playerSourceInformation(media))
                videoDetails.takeIf { it.isNotBlank() }?.let { add(it) }
                decoderTelemetry.active?.let { add("Video decoder · ${it.description}") }
                add("${if (media.externalPlayback) "Opened video" else if (media.offlinePlayback) "Offline" else if (onChooseAlternateSource != null) "Alternate source" else "IPTV stream"} · ${media.playbackFormat.ifBlank { mediaFormatLabel(media.url) }}")
                add("Player · ${effectiveEngine.playerEngineLabel()} · Video fit · ${resizeMode.label}")
                add("Picture · ${activeAppearanceProfile.name} · Controls · ${controlsTimeoutSeconds}s")
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.00f to Color.Black.copy(alpha = 0.76f),
                            0.22f to Color.Transparent,
                            0.68f to Color.Transparent,
                            1.00f to Color.Black.copy(alpha = 0.88f)
                        )
                    )
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(2f)
                        .then(if (focusMode) Modifier.statusBarsPadding() else Modifier)
                        .padding(
                            horizontal = if (compactPlayerSpacing) 10.dp else 20.dp,
                            vertical = if (compactPlayerSpacing) 4.dp else 14.dp
                        ),
                    verticalAlignment = Alignment.Top
                ) {
                    PlayerChromeIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = onBack,
                        modifier = Modifier
                            .focusRequester(backFocusRequester)
                            .focusProperties {
                                right = if (requestLan != null) lanRequester else firstQuickActionRequester
                                down = topDownRequester
                            }
                            .playerDpadFocusRoutes(
                                right = if (requestLan != null) lanRequester else firstQuickActionRequester,
                                down = topDownRequester
                            ),
                        onFocused = { controlsFocused = it }
                    )
                    Spacer(Modifier.width(if (compactMobileControls) 8.dp else 12.dp))
                    if (requestLan != null) PlayerChromeIconButton(
                        icon = Icons.Default.Cast, contentDescription = "Play on NikTV",
                        onClick = { requestLan(media, player.currentPosition.coerceAtLeast(0)) { player.pause(); onPlaybackIntentChanged(false) } },
                        modifier = Modifier.focusRequester(lanRequester).playerDpadFocusRoutes(left = backFocusRequester,
                            right = FocusRequester.Cancel, down = topDownRequester), onFocused = { controlsFocused = it })
                    Column(
                        Modifier.weight(1f).padding(
                            top = 2.dp,
                            end = if (compactMobileControls) 44.dp else 56.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            media.media.title,
                            color = Color.White,
                            style = if (compactPlayerSpacing) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            maxLines = 1,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End
                        )
                        media.playerSeriesSubtitle()?.let {
                            Text(
                                it,
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End
                            )
                        }
                        PlayerDateTime(
                            compact = compactPlayerSpacing,
                            modifier = Modifier.align(Alignment.End)
                        )
                        PlayerDownloadStatusPill(
                            if (recordingThisChannel) LiveTvRecorder.statusText(liveRecording)
                            else offlineDownloadProgressText.orEmpty()
                        )
                    }
                }

                val settingsActionsFactory: @Composable () -> List<PlayerSettingAction> = {
                    buildList {
                        if (introSettings.target != null) add(PlayerSettingAction(
                                kind = PlayerSettingKind.INTRO,
                                requester = introFocusRequester,
                                icon = Icons.Default.Flag,
                                contentDescription = "Intro timing",
                                onClick = {
                                    if (seekable && player.isCurrentMediaItemSeekable) introSettings.open(player.currentPosition)
                                    else modeFeedback = "Intro timing needs a seekable video"
                                }
                            ))
                        if (media.catalogType == CatalogType.LIVE_TV && !castSessionActive) {
                            add(PlayerSettingAction(
                                    kind = PlayerSettingKind.REFRESH,
                                    requester = refreshFocusRequester,
                                    icon = Icons.Default.Refresh,
                                    contentDescription = "Refresh stream",
                                    onClick = { onRetry(0L) }
                                ))
                        }
                        if (media.catalogType != CatalogType.LIVE_TV) {
                            add(PlayerSettingAction(
                                    kind = PlayerSettingKind.SUBTITLES,
                                    requester = subtitleFocusRequester,
                                    icon = Icons.Default.Subtitles,
                                    contentDescription = "Subtitles",
                                    onClick = { subtitleDialogOpen = true },
                                    value = if (externalSubtitleEnabled) "Downloaded" else subtitleTracks.firstOrNull { it.group.isTrackSelected(it.trackIndex) }?.label ?: "Off"
                                ))
                        }
                        if (media.catalogType != CatalogType.LIVE_TV && audioTracks.size > 1) {
                            add(PlayerSettingAction(
                                    kind = PlayerSettingKind.AUDIO,
                                    requester = audioFocusRequester,
                                    icon = Icons.Default.AudioFile,
                                    contentDescription = "Audio language",
                                    onClick = { audioDialogOpen = true },
                                    value = audioTracks.firstOrNull { it.group.isTrackSelected(it.trackIndex) }?.label ?: "Default"
                                ))
                        }
                        if (torrentDownloadEnabled || !media.externalPlayback && media.catalogType != CatalogType.LIVE_TV &&
                            (onChooseAlternateSource == null || playingDownloadStream(media) != null)) {
                            add(PlayerSettingAction(
                                    kind = PlayerSettingKind.DOWNLOAD,
                                    requester = downloadFocusRequester,
                                    icon = if (offlineDownloadPresent && !displayedDownloadInProgress) Icons.Default.DownloadDone else Icons.Default.DownloadForOffline,
                                    contentDescription = if (offlineDownloadPresent && !downloadRemovable) "Saved in Offline downloads"
                                        else if (offlineDownloadPresent) "Cancel or remove offline download" else "Download for offline playback",
                                    onClick = {
                                        if (!offlineDownloadPresent || downloadRemovable) {
                                            if (!offlineDownloadPresent) downloadRequested = true
                                            onDownload()
                                        }
                                    },
                                    selected = offlineDownloadPresent,
                                    progress = offlineDownloadProgress.takeIf { displayedDownloadInProgress },
                                    indeterminateProgress = displayedDownloadInProgress && offlineDownloadProgress == null
                                ))
                        }
                        if (media.catalogType != CatalogType.LIVE_TV) add(PlayerSettingAction(
                                kind = PlayerSettingKind.SPEED,
                                requester = speedFocusRequester,
                                icon = Icons.Default.Speed,
                                badgeText = playbackSpeedLabel(playbackSpeed),
                                contentDescription = "Playback speed",
                                onClick = { speedPickerVisible = true }
                            ))
                        add(PlayerSettingAction(
                                kind = PlayerSettingKind.FIT,
                                requester = resizeFocusRequester,
                                icon = when (resizeMode) {
                                    VideoResizeMode.FIT -> Icons.Default.FitScreen
                                    VideoResizeMode.FILL -> Icons.Default.CropFree
                                    VideoResizeMode.ZOOM -> Icons.Default.ZoomIn
                                    VideoResizeMode.STRETCH -> Icons.Default.AspectRatio
                                },
                                badgeText = resizeMode.badge,
                                contentDescription = "Video fit: ${resizeMode.label}",
                                onClick = {
                                    resizePreview = savedResizeMode
                                    resizePickerVisible = true
                                },
                                selected = false
                            ))
                        add(PlayerSettingAction(
                                kind = PlayerSettingKind.PICTURE,
                                requester = pictureModeFocusRequester,
                                icon = videoAppearanceIcon(activeAppearanceProfile.id),
                                contentDescription = "Choose picture mode: ${activeAppearanceProfile.name}",
                                onClick = {
                                    returnToPictureSettings = false
                                    pictureModePickerVisible = true
                                }
                            ))
                        add(PlayerSettingAction(
                                kind = PlayerSettingKind.PLAYER,
                                requester = playerSwitchFocusRequester,
                                icon = Icons.Default.SmartDisplay,
                                badgeText = displayedPlayerChoice.playerChoiceBadge(),
                                contentDescription = "Player: ${displayedPlayerChoice.playerChoiceLabel()}",
                                onClick = { playerPickerVisible = true },
                                selected = false
                            ))
                        if (localPlayer is ExoPlayer && !castSessionActive) add(PlayerSettingAction(
                            kind = PlayerSettingKind.DECODER, requester = decoderFocusRequester,
                            icon = Icons.Default.Memory, badgeText = decoderTelemetry.active?.badge ?: "…",
                            contentDescription = "Video decoder", value = decoderTelemetry.active?.description ?: "Starting",
                            onClick = { runCatching { decoderFocusRequester.requestFocus() }; decoderPickerVisible = true }))
                        if (onChooseAlternateSource != null) {
                            add(PlayerSettingAction(
                                    kind = PlayerSettingKind.SOURCE,
                                    requester = sourceFocusRequester,
                                    icon = Icons.Default.VideoSettings,
                                    contentDescription = "Source and quality",
                                    value = media.portalQuality?.variants?.firstOrNull { it.id == media.portalQuality?.selectedId }
                                        ?.height?.takeIf { it > 0 }?.let { "${it}p" },
                                    onClick = {
                                        onChooseAlternateSource(player.currentPosition.coerceAtLeast(0L)) {
                                            player.currentPosition.coerceAtLeast(0L)
                                        }
                                    }
                                ))
                        }

                        add(PlayerSettingAction(
                                kind = PlayerSettingKind.TIMEOUT,
                                requester = controlsTimeoutFocusRequester,
                                icon = Icons.Default.Timer,
                                badgeText = playerControlsTimeoutBadge(controlsTimeoutSeconds),
                                contentDescription = "Controls timeout: ${playerControlsTimeoutLabel(controlsTimeoutSeconds)}",
                                onClick = {
                                    val seconds = nextPlayerControlsTimeoutSeconds(controlsTimeoutSeconds)
                                    onControlsTimeoutChanged(seconds)
                                    modeFeedback = playerControlsTimeoutFeedback(seconds)
                                }
                            ))
                        if (multiAction != null) add(PlayerSettingAction(
                            kind = PlayerSettingKind.MULTI_VIEW, requester = multiRequester,
                            icon = if (multiMode == MultiPlaybackMode.LIVE_GRID) Icons.Default.GridView else Icons.Default.Splitscreen,
                            contentDescription = multiMode.title,
                            onClick = { multiAction(player.currentPosition.coerceAtLeast(0)) }))
                        if (seekable) add(seekIntervalAction)
                        if (gestureOwner != null) add(PlayerSettingAction(
                            kind = PlayerSettingKind.GESTURES, requester = gesturesFocusRequester,
                            icon = Icons.Default.TouchApp, contentDescription = "Gestures",
                            onClick = { gestureSettingsVisible = true }))
                        add(PlayerSettingAction(
                                kind = PlayerSettingKind.CRICKET,
                                requester = cricketScoreFocusRequester,
                                icon = Icons.Default.SportsCricket,
                                contentDescription = "Live cricket scores",
                                onClick = { cricketScores.pickerOpen = true },
                                modifier = Modifier.cricketScoreEntry(cricketScores, true, enter = { action ->
                                        extraControlsOpen = false
                                        coroutineScope.launch { delay(80L); action() }
                                    }) { showControlsAndFocusPlayPause() }
                            ))
                        if (!easyPlayer) add(PlayerSettingAction(
                                kind = PlayerSettingKind.INFORMATION,
                                requester = moreFocusRequester,
                                icon = Icons.Default.Info,
                                contentDescription = "Playback information",
                                onClick = { moreOptionsOpen = true }
                            ))

                        if (pipAvailable) { add(PlayerSettingAction(
                                    kind = PlayerSettingKind.PIP,
                                    requester = pipFocusRequester,
                                    icon = Icons.Default.PictureInPictureAlt,
                                    contentDescription = "Picture in Picture",
                                    onClick = {
                                        controlsVisible = false
                                        controlsFocused = false
                                        pipActivity?.enterPlayerPictureInPicture()
                                    }
                                )) }

                    }
                }
                val settingsActions = settingsActionsFactory()

                val liveActions: @Composable RowScope.() -> Unit = {
                    PlayerChromeIconButton(
                        icon = Icons.Default.EventNote,
                        badgeText = media.media.liveSchedule.size.takeIf { it > 0 }?.toString(),
                        contentDescription = "Programme guide",
                        onClick = { programmeGuideOpen = true },
                        modifier = Modifier
                            .focusRequester(programmeGuideFocusRequester)
                            .playerDpadFocusRoutes(
                                left = lastPlaybackActionRequester,
                                right = if (recordingThisChannel) recordingPauseFocusRequester else downloadFocusRequester,
                                up = if (seekable) progressFocusRequester else backFocusRequester
                            ),
                        onFocused = { controlsFocused = it }
                    )
                    if (recordingThisChannel) {
                        PlayerChromeIconButton(
                            icon = if (liveRecording.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (liveRecording.paused) "Resume recording" else "Pause recording",
                            onClick = {
                                if (liveRecording.paused) LiveTvRecorder.resume(
                                    context,
                                    player.currentLiveOffset.takeIf { it != C.TIME_UNSET && it >= 0L },
                                    livePlaybackClock.sample(android.os.SystemClock.elapsedRealtime(), player.isPlaying)
                                )
                                else LiveTvRecorder.pause(context,
                                    livePlaybackClock.sample(android.os.SystemClock.elapsedRealtime(), player.isPlaying))
                            },
                            modifier = Modifier
                                .focusRequester(recordingPauseFocusRequester)
                                .playerDpadFocusRoutes(
                                    left = programmeGuideFocusRequester,
                                    right = downloadFocusRequester,
                                    up = backFocusRequester
                                ),
                            onFocused = { controlsFocused = it }
                        )
                    }
                    PlayerChromeIconButton(
                        icon = if (recordingThisChannel) Icons.Default.StopCircle else Icons.Default.FiberManualRecord,
                        contentDescription = if (recordingThisChannel) "Stop recording" else "Record live TV",
                        onClick = {
                            if (liveRecording.active && liveRecording.owner == media.userScope) LiveTvRecorder.stop(context,
                                livePlaybackClock.sample(android.os.SystemClock.elapsedRealtime(), player.isPlaying))
                            else LiveTvRecorder.start(
                                context,
                                media.media.title,
                                media.url,
                                player.currentLiveOffset.takeIf { it != C.TIME_UNSET && it >= 0L },
                                livePlaybackClock.sample(android.os.SystemClock.elapsedRealtime(), player.isPlaying),
                                owner = media.userScope, portalKey = media.profileKey
                            )
                        },
                        modifier = Modifier
                            .focusRequester(downloadFocusRequester)
                            .playerDpadFocusRoutes(
                                left = if (recordingThisChannel) recordingPauseFocusRequester else programmeGuideFocusRequester,
                                right = if (extraControlsOpen) settingsRibbon.firstOr(extraControlsRequester) else extraControlsRequester,
                                up = backFocusRequester
                            ),
                        onFocused = { controlsFocused = it }
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(if (focusMode) Modifier.navigationBarsPadding() else Modifier)
                        .padding(
                            horizontal = if (compactPlayerSpacing) 10.dp else 24.dp,
                            vertical = if (compactPlayerSpacing) 8.dp else 14.dp
                        ),
                    shape = RoundedCornerShape(if (compactPlayerSpacing) 18.dp else 22.dp),
                    color = Color.Black.copy(alpha = 0.58f),
                    contentColor = Color.White,
                    shadowElevation = if (focusMode) 8.dp else 2.dp
                ) {
                    Column(
                        Modifier.padding(
                            horizontal = if (compactPlayerSpacing) 10.dp else 16.dp,
                            vertical = if (compactPlayerSpacing) 4.dp else 11.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (compactPlayerSpacing) 3.dp else 8.dp)
                    ) {
                        if (seekable) {
                            PlaybackProgressBar(
                                mediaKey = "${media.progressKey}:${media.playbackAttemptId}",
                                active = controlsVisible || (!focusMode && !embeddedMode),
                                commitOnRelease = com.nikhil.niktv.ui.localPlaybackSource(media.url, media.offlinePlayback),
                                position = offlineTouch.preview ?: position,
                                offlineFeedback = offlineTouch.takeIf { media.offlinePlayback },
                                duration = duration,
                                externalSeekRevision = buttonSeekRevision,
                                onSeek = { seekPlaybackTo(it) },
                                compact = compactPlayerSpacing,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(progressFocusRequester)
                                    .focusProperties {
                                        up = backFocusRequester
                                        down = if (hideTransportForSettings) extraControlsRequester else playPauseFocusRequester
                                    }
                                    .playerControlFocus(
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = false
                                    ) { controlsFocused = it }
                            )
                        } else if (media.catalogType == CatalogType.LIVE_TV) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    "LIVE",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    formatLivePlaybackElapsed(livePlaybackElapsedMillis),
                                    color = Color.White.copy(alpha = 0.86f),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        if (playbackError == null && !startupTimedOut) {
                            Row(
                                Modifier
                                    .fillMaxWidth()

                                    .onPreviewKeyEvent { event ->
                                        if (
                                            event.type == ComposeKeyEventType.KeyDown &&
                                            event.key == ComposeKey.DirectionDown &&
                                            focusMode &&
                                            hasPlaybackQueue && !easyPlayer
                                        ) {
                                            dpadInteraction++
                                watching.interact()
                                            showEpisodeQueue()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                horizontalArrangement = Arrangement.spacedBy(
                                    if (compactMobileControls) 4.dp else 8.dp,
                                    Alignment.CenterHorizontally
                                ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val utilityButtonSize = if (compactMobileControls) 44.dp else 48.dp
                                val isTv = LocalContext.current.isTvLikeDevice(LocalConfiguration.current)

                                PlayerBottomActions(controlRowScrollState) {

                                if (!hideTransportForSettings) {
                                Row(horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 0.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                                    if (media.previousEpisode != null) {
                                        PlayerChromeIconButton(
                                            icon = Icons.Default.SkipPrevious,
                                            contentDescription = "Previous",
                                            onClick = { advancing = true; onPlayPrevious() },
                                            modifier = Modifier.focusRequester(previousFocusRequester)
                                                .focusProperties {
                                                    up = if (seekable) progressFocusRequester else backFocusRequester
                                                    right = if (seekable) rewindFocusRequester else playPauseFocusRequester
                                                }
                                                .playerDpadFocusRoutes(
                                                    right = if (seekable) rewindFocusRequester else playPauseFocusRequester,
                                                    up = if (seekable) progressFocusRequester else backFocusRequester
                                                ),
                                            size = if (compactMobileControls) 44.dp else 48.dp,
                                            onFocused = { controlsFocused = it }
                                        )
                                    }
                                    if (seekable) {
                                        PlayerChromeIconButton(
                                            icon = Icons.Default.FastRewind,
                                            badgeText = "${swipeControls.seekSeconds}s",
                                            contentDescription = "Back ${swipeControls.seekSeconds} seconds",
                                            onClick = {
                                                skipPlayback(-seekStepMs)
                                            },
                                            modifier = Modifier.focusRequester(rewindFocusRequester)
                                                .focusProperties {
                                                    up = progressFocusRequester
                                                    left = if (media.previousEpisode != null) previousFocusRequester else FocusRequester.Default
                                                    right = playPauseFocusRequester
                                                }
                                                .playerDpadFocusRoutes(
                                                    left = if (media.previousEpisode != null) previousFocusRequester else null,
                                                    right = playPauseFocusRequester,
                                                    up = progressFocusRequester
                                                ),
                                            size = if (compactMobileControls) 44.dp else 48.dp,
                                            onFocused = { controlsFocused = it }
                                        )
                                    }
                                    PlayerChromeIconButton(
                                        icon = if (playbackRequested) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (playbackRequested) "Pause" else "Play",
                                        onClick = {
                                            playbackRequested = !playbackRequested
                                            if (playbackRequested) player.play() else player.pause()
                                        },
                                        modifier = Modifier
                                            .focusRequester(playPauseFocusRequester)
                                            .focusProperties {
                                                up = if (seekable) progressFocusRequester else backFocusRequester
                                                left = when {
                                                    seekable -> rewindFocusRequester
                                                    media.previousEpisode != null -> previousFocusRequester
                                                    else -> FocusRequester.Default
                                                }
                                                right = when {
                                                    seekable -> forwardFocusRequester
                                                    media.nextEpisode != null -> nextFocusRequester
                                                    else -> firstQuickActionRequester
                                                }
                                            }
                                            .playerDpadFocusRoutes(
                                                left = when {
                                                    seekable -> rewindFocusRequester
                                                    media.previousEpisode != null -> previousFocusRequester
                                                    else -> null
                                                },
                                                right = when {
                                                    seekable -> forwardFocusRequester
                                                    media.nextEpisode != null -> nextFocusRequester
                                                    else -> firstQuickActionRequester
                                                },
                                                up = if (seekable) progressFocusRequester else backFocusRequester
                                            ),
                                        primaryAction = true,
                                        size = if (compactMobileControls) 50.dp else if (shortWideControls) 56.dp else 58.dp,
                                        iconSize = if (compactMobileControls || shortWideControls) 27.dp else 30.dp,
                                        onFocused = { controlsFocused = it }
                                    )
                                    if (seekable) {
                                        PlayerChromeIconButton(
                                            icon = Icons.Default.FastForward,
                                            badgeText = "${swipeControls.seekSeconds}s",
                                            contentDescription = "Forward ${swipeControls.seekSeconds} seconds",
                                            onClick = { skipPlayback(seekStepMs) },
                                            modifier = Modifier.focusRequester(forwardFocusRequester)
                                                .focusProperties {
                                                    up = progressFocusRequester
                                                    left = playPauseFocusRequester
                                                    right = if (media.nextEpisode != null) nextFocusRequester else firstQuickActionRequester
                                                }
                                                .playerDpadFocusRoutes(
                                                    left = playPauseFocusRequester,
                                                    right = if (media.nextEpisode != null) nextFocusRequester else firstQuickActionRequester,
                                                    up = progressFocusRequester
                                                ),
                                            size = if (compactMobileControls) 44.dp else 48.dp,
                                            onFocused = { controlsFocused = it }
                                        )
                                    }
                                    if (media.nextEpisode != null) {
                                        PlayerChromeIconButton(
                                            icon = Icons.Default.SkipNext,
                                            contentDescription = "Next",
                                            onClick = { advancing = true; onPlayNext() },
                                            modifier = Modifier.focusRequester(nextFocusRequester)
                                                .focusProperties {
                                                    up = if (seekable) progressFocusRequester else backFocusRequester
                                                    left = if (seekable) forwardFocusRequester else playPauseFocusRequester
                                                    right = firstQuickActionRequester
                                                }
                                                .playerDpadFocusRoutes(
                                                    left = if (seekable) forwardFocusRequester else playPauseFocusRequester,
                                                    right = firstQuickActionRequester,
                                                    up = if (seekable) progressFocusRequester else backFocusRequester
                                                ),
                                            size = if (compactMobileControls) 44.dp else 48.dp,
                                            onFocused = { controlsFocused = it }
                                        )
                                    }
                                }

                                if (introAvailable) PlayerChromeIconButton(
                                    icon = Icons.Default.SkipNext, contentDescription = "Skip intro", onClick = ::skipIntro,
                                    modifier = Modifier.focusRequester(skipIntroFocusRequester).playerDpadFocusRoutes(
                                        left = lastPlaybackActionRequester, right = if (showEasyList) easyListRequester
                                            else if (extraControlsOpen) settingsRibbon.firstOr(extraControlsRequester) else extraControlsRequester,
                                        up = if (seekable) progressFocusRequester else backFocusRequester),
                                    size = if (compactMobileControls) 44.dp else 48.dp,
                                    onFocused = { controlsFocused = it })

                                if (showEasyList) EasyPlayerListButton(media.catalogType,
                                    Modifier.focusRequester(easyListRequester).playerDpadFocusRoutes(
                                        left = if (introAvailable) skipIntroFocusRequester else lastPlaybackActionRequester,
                                        right = if (extraControlsOpen) settingsRibbon.firstOr(extraControlsRequester) else extraControlsRequester,
                                        up = if (seekable) progressFocusRequester else backFocusRequester)
                                        .onFocusChanged { controlsFocused = it.isFocused },
                                    open = ::showEpisodeQueue)
                                if (!easyPlayer && media.catalogType == CatalogType.LIVE_TV) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        content = liveActions
                                    )
                                }

                                }
                                if (!extraControlsOpen) Spacer(Modifier.weight(1f))
                                PlayerSettingsRibbon(
                                    visible = extraControlsOpen, actions = settingsActions, state = settingsRibbon,
                                    toggle = extraControlsRequester, left = lastQuickActionRequester,
                                    up = if (seekable) progressFocusRequester else backFocusRequester,
                                    onDismiss = { extraControlsOpen = false }, onFocused = { controlsFocused = it }
                                )
                                }
                                PlayerChromeIconButton(
                                    icon = Icons.Default.Tune,
                                    contentDescription = if (extraControlsOpen) "Hide extra controls" else "More controls",
                                    onClick = {
                                        if (extraControlsOpen) { runCatching { extraControlsRequester.requestFocus() }; extraControlsOpen = false }
                                        else { runCatching { extraControlsRequester.requestFocus() }; settingsRibbon.open(settingsActions, directionalInput); extraControlsOpen = true }
                                    },
                                    selected = extraControlsOpen,
                                    modifier = Modifier.focusRequester(extraControlsRequester)
                                        .focusProperties {
                                            left = if (extraControlsOpen) settingsRibbon.entry(settingsActions) else lastQuickActionRequester
                                            right = FocusRequester.Cancel
                                            up = if (seekable) progressFocusRequester else backFocusRequester
                                        }
                                        .playerDpadFocusRoutes(
                                            left = if (extraControlsOpen) settingsRibbon.entry(settingsActions) else lastQuickActionRequester,
                                            right = FocusRequester.Cancel,
                                            up = if (seekable) progressFocusRequester else backFocusRequester
                                        ),
                                    onFocused = { controlsFocused = it }
                                )
                            }
                        }
                    }
                }
            }
            if (moreOptionsOpen) {
                PlayerMoreOptionsDialog(
                    detailLines = playbackDetailLines,
                    onDismiss = {
                        moreOptionsOpen = false
                        settingsRibbon.restore(moreFocusRequester)
                    }
                )
            }
            if (programmeGuideOpen) {
                PlayerLiveScheduleOverlay(media.media) {
                    programmeGuideOpen = false
                    if (directionalInput) coroutineScope.launch { delay(80L); runCatching { programmeGuideFocusRequester.requestFocus() } }
                }
            }
        }
        PlayerOverlayLayer {
        CricketScoreOverlay(cricketScores, visible = !inPictureInPicture)
        StillWatchingPrompt(watching, onContinue = {
            val advance = watching.confirm()
            playbackRequested = true
            onPlaybackIntentChanged(true)
            if (advance) { advancing = true; currentOnPlayNext() }
            else if (playbackError != null || startupTimedOut || player.playerError != null) {
                // A buffered request can fail while the question has paused playback.
                // Resuming an errored player cannot reopen its expired source.
                currentStreamRetry(playbackRestartPosition(media.catalogType, player.currentPosition))
            }
            else {
                player.play()
            }
        }, onStop = {
            watching.confirm()
            autoPlayCancelled = true
            onBack()
        })

        if (introAvailable && !controlsVisible && (focusMode || embeddedMode) && !queueVisible &&
            !playerOptionsOpen && !programmeGuideOpen && !moreOptionsOpen && !inPictureInPicture &&
            playbackError == null && !startupTimedOut) IntroSkipButton(skipIntroFocusRequester,
            onSkip = ::skipIntro, onControls = ::showControlsAndFocusPlayPause,
            onReturnToVideo = { runCatching { videoSurfaceFocusRequester.requestFocus() }; Unit },
            remainingSeconds = introSecondsRemaining ?: 0L,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(24.dp))
        if (introSettings.editorOpen) IntroTimingDialog(introSettings, duration,
            currentPosition = { player.currentPosition.coerceAtLeast(0L) }, onDismiss = {
                watching.interact()
                introSettings.close()
                returnControlFocus = introFocusRequester
            })
        if (queueVisible && focusMode && !pictureEditorVisible) PlayerQueueOverlay(
            items = playerQueueItems,
            catalogType = media.catalogType,
            alternateSeries = media.series,
            pinnedIds = if (media.catalogType == CatalogType.LIVE_TV) pinnedQueueIds else emptyList(),
            playingId = media.media.id,
            favoriteIds = queueFavoriteIds,
            onToggleFavorite = onToggleQueueFavorite,
            onTogglePin = if (media.catalogType == CatalogType.LIVE_TV) onToggleQueuePin else null,
            onRefreshProgramme = if (media.catalogType == CatalogType.LIVE_TV) onRefreshQueueProgramme else null,
            onVisibleChannels = onVisibleQueueChannels,
            liveCategoryTitle = liveQueueCategoryTitle,
            availabilityProfile = media.profileKey.takeIf { media.catalogType == CatalogType.LIVE_TV && media.alternateSource == null }.orEmpty(),
            liveXtream = liveQueueXtream,
            hasMore = queueHasMore,
            loadingMore = queueLoadingMore,
            onLoadMore = onLoadMoreQueue,
            revealProgress = queueRevealProgress,
            revealDragging = queueRevealDragging,
            onDismiss = {
                queueVisible = false
                queueRevealProgress = 0f
                queueRevealDragging = false
                dpadInteraction++
                if (easyPlayer) {
                    controlsVisible = true
                    settingsRibbon.restore(easyListRequester)
                } else {
                    controlsVisible = false
                    controlsFocused = false
                    coroutineScope.launch { delay(80L); runCatching { videoSurfaceFocusRequester.requestFocus() } }
                }
            },
            onSelect = { item, index ->
                queueVisible = false
                if (onPlayQueueItem != null) onPlayQueueItem(item, index) else onPlayItem(item)
            }
        )
        if (pictureEditorVisible) PlayerPictureModeEditor(
            profiles = appearanceProfiles,
            selectedId = activeAppearanceProfile.id,
            onDismiss = {
                pictureEditorVisible = false
                returnToPictureSettings = true
                pictureModePickerVisible = true
            },
            onPreview = { appearancePreview = it },
            onSelected = {
                VideoAppearancePreferences.setActive(context, it)
            }
        )
        if (decoderPickerVisible) VideoDecoderQuickOverlay(videoDecoderMode, decoderTelemetry.active,
            onDismiss = { decoderPickerVisible = false; controlsVisible = true; settingsRibbon.restore(decoderFocusRequester) },
            onSelect = { choice ->
                if (choice != videoDecoderMode || (choice == VideoDecoderMode.HARDWARE && decoderTelemetry.active?.hardware != true)) {
                    engineSwitchResumePosition = playbackRestartPosition(media.catalogType, player.currentPosition)
                    pendingLocalResumePosition = engineSwitchResumePosition
                    videoDecoderMode = choice
                    VideoDecoderPreferences.save(context, choice)
                    manualDecoderSession = java.util.UUID.randomUUID().toString()
                    playbackError = null; startupTimedOut = false
                    modeFeedback = "Decoder · ${choice.label}"
                }
                decoderPickerVisible = false; controlsVisible = true; settingsRibbon.restore(decoderFocusRequester)
            })
        if (playerPickerVisible) PlayerEngineQuickOverlay(
            selectedEngine = displayedPlayerChoice,
            unavailable = playerEngineUnavailableReasons(media),
            onDismiss = {
                playerPickerVisible = false
                controlsVisible = true
                val origin = if (playerPickerFromError) errorPlayerFocusRequester else playerSwitchFocusRequester
                playerPickerFromError = false
                settingsRibbon.restore(origin)
            },
            onSelect = { selectedEngine ->
                val fromError = playerPickerFromError
                playerPickerFromError = false
                playerPickerVisible = false
                controlsVisible = true
                if (fromError && selectedEngine.resolvePlayerEngine(context, playbackScope, media.catalogType == CatalogType.LIVE_TV) == effectiveEngine) {
                    selectedPlayerChoice = selectedEngine
                    onPlaybackEngineChanged(selectedEngine)
                    onRetry(playbackRestartPosition(media.catalogType, player.currentPosition))
                } else if (selectedEngine != selectedPlayerChoice.pickerChoice()) {
                    if (fromError && startupTimedOut) {
                        playbackRequested = true
                        onPlaybackIntentChanged(true)
                    }
                    restorePlayerSwitchFocus = true
                    selectedPlayerChoice = selectedEngine
                    modeFeedback = "Player · ${selectedEngine.playerChoiceLabel()}"
                    engineSwitchResumePosition = playbackRestartPosition(media.catalogType, player.currentPosition)
                    onPlaybackEngineChanged(selectedEngine)
                    sessionEngineOverride = selectedEngine.resolvePlayerEngine(context, playbackScope, media.catalogType == CatalogType.LIVE_TV)
                } else if (fromError) {
                    onRetry(playbackRestartPosition(media.catalogType, player.currentPosition))
                } else {
                    settingsRibbon.restore(playerSwitchFocusRequester)
                }
            }
        )
        if (gestureSettingsVisible && gestureOwner != null) PlayerGestureControlsDialog(gestureOwner) {
            settingsRibbon.restore(gesturesFocusRequester)
            gestureSettingsVisible = false; controlsVisible = true
        }
        if (speedPickerVisible) PlaybackSpeedOverlay(playbackSpeed, { playbackSpeed = it }, {
            settingsRibbon.restore(speedFocusRequester); speedPickerVisible = false; controlsVisible = true
        })
        if (resizePickerVisible) VideoResizeQuickOverlay(
            preview = resizeMode,
            onPreview = { resizePreview = it },
            onSave = {
                VideoResizePreferences.save(context, resizeMode)
                videoScale = 1f
                videoOffset = Offset.Zero
                resizePreview = null
                resizePickerVisible = false
                returnControlFocus = resizeFocusRequester
            },
            onSkip = {
                resizePreview = null
                resizePickerVisible = false
                returnControlFocus = resizeFocusRequester
            }
        )
        if (pictureModePickerVisible) PictureModeQuickOverlay(
            profiles = appearanceProfiles,
            preview = activeAppearanceProfile,
            focusSettingsOnEnter = returnToPictureSettings,
            onPreview = { appearancePreview = it },
            onSettings = {
                pictureModePickerVisible = false
                pictureEditorVisible = true
            },
            onApply = {
                VideoAppearancePreferences.setActive(context, activeAppearanceProfile.id)
                pictureModePickerVisible = false
                appearancePreview = null
                returnControlFocus = pictureModeFocusRequester
            },
            onSkip = {
                appearancePreview = null
                pictureModePickerVisible = false
                returnControlFocus = pictureModeFocusRequester
            }
        )
        if (
            (bufferingIndicatorVisible || decoderRecoveryInProgress) &&
            playbackError == null &&
            !startupTimedOut
        ) {
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    color = Color(0xFFE50914)
                )

                Text(
                    if (decoderRecoveryInProgress) {
                        "Switching to a compatible decoder…"
                    } else if (playbackHasBeenReady) {
                        "Buffering stream…"
                    } else {
                        "Connecting to stream…"
                    },
                    color = Color.White
                )
            }
        }
        if (audioDisabledAfterFailure && !castSessionActive && !inPictureInPicture) {
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                shape = RoundedCornerShape(8.dp),
                color = Color(0xDD181818)
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.VolumeOff, contentDescription = "Audio disabled after output failure",
                        tint = Color(0xFFFFCC80), modifier = Modifier.size(20.dp))
                    if (controlsVisible) {
                        Text("Audio unavailable · video only", color = Color.White,
                            style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = { retryAudioOutput() }) { Text("Retry audio") }
                    }
                }

            }
        }
        val failure = playbackError ?: if (startupTimedOut) {
            if (torrentDownloadEnabled) "Torrent startup timeout" else "The stream did not start within 25 seconds."
        } else null
        if (failure != null) {
            val restartSession = retryWithoutRefreshingSource(playbackFailureCode, decoderFailurePending, startupTimedOut)
            PlayerErrorPanel(failure, errorRetryFocusRequester, Modifier.align(Alignment.Center).padding(16.dp),
                torrent = torrentDownloadEnabled, playing = media, engine = effectiveEngine.name) { copyLogs ->
                    PlayerErrorActions(
                        onCopyLogs = copyLogs,
                        compact = compactPlayerSpacing,
                        canNavigate = hasPlaybackQueue,
                        onPrevious = onPlayPrevious,
                        onBack = onBack,
                        onRetry = {
                            liveRecovery.reset(); liveEdgeRecovery.reset()
                            if (unavailableVideo) {
                                // Retry the resolved source in a fresh decoder session; a
                                // device-side failure never needs portal authentication.
                                pendingLocalResumePosition = playbackRestartPosition(media.catalogType, player.currentPosition)
                                manualDecoderSession = java.util.UUID.randomUUID().toString()
                                playbackError = null
                                startupTimedOut = false
                            } else {
                            val retry = if (restartSession) onRestartDecoderSession else onRetry
                            retry(playbackRestartPosition(media.catalogType, player.currentPosition))
                            }
                        },
                        onNext = onPlayNext,
                        retryLabel = if (restartSession) "Restart playback" else null,
                        showAlternatePlayer = true,
                        onSwitchPlayer = {
                            playerPickerFromError = true
                            playerPickerVisible = true
                        },
                        switchPlayerModifier = Modifier.focusRequester(errorPlayerFocusRequester),
                        onReauthenticate = onReauthenticate?.let { authenticate ->
                            { authenticate(playbackRestartPosition(media.catalogType, player.currentPosition)) }
                        },
                        reauthenticating = reauthenticating,
                        onChooseSource = onChooseAlternateSource?.let { choose -> {
                            choose(player.currentPosition.coerceAtLeast(0L)) { player.currentPosition.coerceAtLeast(0L) }
                        } },
                        retryModifier = Modifier.focusRequester(errorRetryFocusRequester)
                    )
            }
        }
        if (media.offlinePlayback) offlineTouch.Overlay()
        levels.event?.let { event ->
            val isBrightness = event.brightness
            val level = event.level
            Surface(
                modifier = Modifier
                    .align(if (isBrightness) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = if (compactPlayerSpacing) 12.dp else 20.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)
            ) {
                Column(
                    Modifier
                        .padding(
                            horizontal = if (compactPlayerSpacing) 10.dp else 18.dp,
                            vertical = if (compactPlayerSpacing) 12.dp else 16.dp
                        )
                        .width(if (compactMobileControls) 88.dp else 136.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        if (isBrightness) Icons.Default.Brightness6 else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null
                    )
                    Text(if (isBrightness) "Brightness" else "Volume", style = MaterialTheme.typography.labelLarge)
                    Box(
                        modifier = Modifier
                            .height(120.dp)
                            .width(14.dp)
                            .clip(RoundedCornerShape(999.dp))
                            // Track container for the vertical level meter.
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                // Fill from the bottom so the meter behaves like a vertical slider.
                                .fillMaxHeight(level)
                                .align(Alignment.BottomCenter)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Text("${(level * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        val countdown = remainingSeconds
        modeFeedback?.let { PlayerModeFeedback(it) }
        if (countdown != null && upNextMode == UpNextPromptMode.COMPACT) {
            PlayerUpNextCountdown(countdown, Modifier.align(Alignment.TopEnd).zIndex(20f)
                .statusBarsPadding().padding(top = 56.dp, end = 16.dp))
        }
        if (countdown != null && showAutoPlayPrompt) {
            PlayerUpNextPrompt(media, countdown, playNextFocusRequester,
                onCancel = { autoPlayCancelled = true; playerViewRef?.requestFocus() },
                onPlay = { advancing = true; onPlayNext() },
                modifier = Modifier.align(Alignment.BottomCenter).zIndex(20f)
                    .then(if (focusMode) Modifier.navigationBarsPadding() else Modifier).padding(16.dp),
                onShowControls = ::showControlsAndFocusPlayPause)
        }
        if (subtitleDialogOpen) {
            SubtitleSelectionDialog(
                onSyncVisibility = { previewingCaptions = it },
                playbackClock = { player.currentPosition.takeIf { it >= 0L } ?: position },
                activeCueFile = externalSubtitleFile.takeIf { externalSubtitleEnabled },
                sidecarSubtitles = media.sidecarSubtitles,
                downloadedSubtitlePath = externalSubtitleFile?.absolutePath,
                tracks = buildList {
                    addAll(subtitleTracks.map { track ->
                        SubtitleTrackOption(track.id, track.label, !externalSubtitleEnabled && track.group.isTrackSelected(track.trackIndex))
                    })
                    externalSubtitleFile?.let {
                        add(SubtitleTrackOption(DOWNLOADED_SUBTITLE_TRACK_ID, "Downloaded - ${it.name}", externalSubtitleEnabled))
                    }
                },
                delayMs = subtitleDelayMs,
                onSelect = { id ->
                    val builder = player.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    if (id == DOWNLOADED_SUBTITLE_TRACK_ID) {
                        externalSubtitleFile?.let(::activateDownloadedSubtitle)
                        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    } else if (id == null) {
                        externalSubtitleEnabled = false
                        subtitleFormatNotice = null
                        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    } else {
                        externalSubtitleEnabled = false
                        subtitleFormatNotice = null
                        subtitleTracks.firstOrNull { it.id == id }?.let { track ->
                            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(
                                    TrackSelectionOverride(track.group.mediaTrackGroup, listOf(track.trackIndex))
                                )
                        }
                    }
                    player.trackSelectionParameters = builder.build()
                },
                onDelayChange = { delay ->
                    subtitleDelayMs = delay
                },
                onDismiss = {
                    settingsRibbon.restore(subtitleFocusRequester)
                    subtitleDialogOpen = false
                },
                delaySupported = externalSubtitleEnabled || (effectiveEngine == PlaybackEngine.MPV && !castSessionActive),
                limitationMessage = subtitleFormatNotice ?: if (!externalSubtitleEnabled &&
                    (effectiveEngine != PlaybackEngine.MPV || castSessionActive) && subtitleTracks.isNotEmpty())
                    "Embedded caption timing is unavailable in ExoPlayer. Use VLC or MPV, or download SRT or VTT."
                    else null,
                appearance = subtitleAppearance,
                onAppearanceChange = { subtitleAppearance = it },
                internetSearch = SubtitleSearchRequest(
                    query = media.suggestedSubtitleSearchTitle(),
                    seasonNumber = media.media.seasonNumber,
                    episodeNumber = media.media.episodeNumber,
                    episodeTitle = media.media.title
                ),
                onExternalSubtitle = { file ->
                    externalSubtitleFile?.takeIf { it != file }?.delete()
                    externalSubtitleFile = file
                    activateDownloadedSubtitle(file)
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                },
                downloadedSubtitleName = externalSubtitleFile?.let { playbackSubtitleDisplayName(it, media.sidecarSubtitles) },
                onDeleteDownloadedSubtitle = externalSubtitleFile?.let { file ->
                    {
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                        file.delete()
                        externalSubtitleFile = null
                        externalSubtitleEnabled = false
                        subtitleFormatNotice = null
                    }
                }
            )
        }
        if (audioDialogOpen) {
            PlayerAudioTrackDialog(
                tracks = audioTracks.map { track ->
                    PlayerAudioTrackOption(
                        track.id,
                        track.label,
                        track.group.isTrackSelected(track.trackIndex)
                    )
                },
                onSelect = { id ->
                    audioTracks.firstOrNull { it.id == id }?.let { track ->
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                            .setOverrideForType(
                                TrackSelectionOverride(track.group.mediaTrackGroup, listOf(track.trackIndex))
                            )
                            .build()
                    }
                    audioDialogOpen = false
                },
                onDismiss = { audioDialogOpen = false }
            )
        }
        }
    }
}

internal fun PlaybackEngine.playerChoiceBadge(): String = when (this) {
    PlaybackEngine.AUTO -> "AUTO"
    PlaybackEngine.MEDIA3, PlaybackEngine.EXOPLAYER -> "EXO"
    PlaybackEngine.FLOW -> "FLOW"
    PlaybackEngine.VLC -> "VLC"
    PlaybackEngine.MPV -> "MPV"
}

private object FailedDecoderRegistry {
    private val sessions = DecoderSessionFailures()

    /*
     * Accept both runtime and initialization failure wording emitted by
     * different Media3/Android codec layers.
     */
    private val decoderPattern =
        Regex(
            "(?:decoder failed|decoder init failed):\\s*([^,\\s]+)",
            RegexOption.IGNORE_CASE
        )

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun selector(
        context: Context,
        playbackScope: String,
        sessionId: String,
        live: Boolean
    ): MediaCodecSelector {
        val rememberedMtk = context
                .getSharedPreferences(
                    "player_decoder_fallbacks",
                    Context.MODE_PRIVATE
                )
                .getStringSet(
                    "failed_decoders",
                    emptySet()
                )
                .orEmpty().filter { it == "omx.mtk.video.decoder.avc" }.toSet()

        return MediaCodecSelector {
                mimeType,
                secure,
                tunneling ->

            val candidates =
                MediaCodecSelector.DEFAULT
                    .getDecoderInfos(
                        mimeType,
                        secure,
                        tunneling
                    )

            val failedNames = rememberedMtk + sessions.failed(sessionId)
            val mtkAvcPreviouslyFailed =
                mimeType.equals(
                    "video/avc",
                    ignoreCase = true
                ) &&
                    ("omx.mtk.video.decoder.avc" in failedNames ||
                        PlayerEngineFallback.prefersSoftwareAvc(context, playbackScope))

            val candidatesByName = candidates.associateBy { it.name }
            val ordered = iptvDecoderCandidateOrder(candidates.map { it.name }, rememberedMtk, sessions.failed(sessionId),
                preferSoftware = mtkAvcPreviouslyFailed, live = live).mapNotNull(candidatesByName::get)

            // Exhaustion is final for this selection: do not restore failed candidates.
            ordered
        }
    }

    fun record(
        context: Context,
        error: Throwable,
        playbackScope: String,
        sessionId: String,
        rememberFailure: Boolean
    ): String? {
        val messages =
            generateSequence(
                error as Throwable?
            ) {
                it.cause
            }
                .mapNotNull {
                    it.message
                }
                .joinToString("\n")

        val decoder =
            decoderPattern
                .find(messages)
                ?.groupValues
                ?.getOrNull(1)
                ?: return null

        val normalized =
            decoder.lowercase()

        sessions.record(sessionId, normalized, retryRuntimeOnce = recreateSoftwareDecoderOnce(error, normalized))

        if (rememberFailure && normalized == "omx.mtk.video.decoder.avc") {
            context
                .getSharedPreferences(
                    "player_decoder_fallbacks",
                    Context.MODE_PRIVATE
                )
                .edit()
                .putStringSet(
                    "failed_decoders",
                    setOf(normalized).filter { it == "omx.mtk.video.decoder.avc" }.toSet()
                )
                .apply()
            PlayerEngineFallback.recordMtkAvcFailure(context, playbackScope)
        }

        return decoder
    }
}

private object PlayerEngineFallback {
    private const val PREFS = "player_engine_fallbacks"

    fun prefersSoftwareAvc(context: Context, scope: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("mtk:$scope", 0) >= 1

    fun prefersVlc(context: Context, scope: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("mtk:$scope", 0) >= 2

    fun recordMtkAvcFailure(context: Context, scope: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "mtk:$scope"
        prefs.edit().putInt(key, (prefs.getInt(key, 0) + 1).coerceAtMost(3)).apply()
    }
}

/*
 * MODERN_PLAYER_CHROME_V48
 *
 * One visual system for Media3/ExoPlayer and VLC:
 * - cinematic top/bottom scrims instead of opaque toolbars;
 * - compact identity metadata with download progress as a pill;
 * - a small primary action strip, with secondary/technical controls in More;
 * - an inset transport dock with a slim scrubber and separate time readout;
 * - TV-only focus chrome so touch devices do not retain a TV-style focus ring.
 */
/*
 * PLAYER_FOCUS_AND_ENGINE_SELECTOR_V49
 *
 * The visible player control surface and the TV focus surface intentionally
 * share one exact size and RoundedCornerShape. This avoids a 48dp button
 * receiving a 56dp focus ring. Surface owns both the click target and shape.
 */
@Composable
internal fun PlayerChromeIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    primaryAction: Boolean = false,
    progress: Float? = null,
    indeterminateProgress: Boolean = false,
    badgeText: String? = null,
    size: Dp = if (primaryAction) 56.dp else 48.dp,
    iconSize: Dp = if (primaryAction) 28.dp else 23.dp,
    scaleOnFocus: Boolean = true,
    compact: Boolean = false,
    onFocused: (Boolean) -> Unit = {}
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val minimumFocusSize = when {
        compact && rememberPlayerTvDevice() -> 40.dp
        compact -> 44.dp
        rememberPlayerTvDevice() -> 48.dp
        configuration.usesPhoneLayout() -> 44.dp
        else -> 48.dp
    }
    val requestedSize = if (minimumFocusSize == 44.dp && size == 48.dp) 44.dp else size
    val controlSize = if (requestedSize < minimumFocusSize) minimumFocusSize else requestedSize
    val shape = RoundedCornerShape(if (primaryAction) 16.dp else 12.dp)
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(controlSize)
            .playerControlFocus(
                shape = shape,
                scaleOnFocus = scaleOnFocus,
                minimumTargetSize = controlSize,
                onFocused = {
                    isFocused = it
                    onFocused(it)
                }
            ),
        shape = shape,
        color = when {
            isFocused -> Color(0xFF3B4D68)
            selected -> Color(0xFF303A49)
            primaryAction -> Color.Black.copy(alpha = 0.64f)
            else -> Color.Black.copy(alpha = 0.46f)
        },
        border = if (selected) {
            androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF9AA9BD))
        } else null,
        contentColor = Color.White
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (indeterminateProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.White.copy(alpha = 0.18f)
                )
            } else if (progress != null) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.White.copy(alpha = 0.18f)
                )
            }
            Icon(
                icon,
                contentDescription,
                // A mode badge must never shift the glyph away from the common
                // center line shared by the surrounding player controls.
                modifier = Modifier.size(iconSize),
                tint = Color.White
            )
            badgeText?.let { label ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 3.dp, bottom = 3.dp),
                    shape = RoundedCornerShape(4.dp),
                    color = Color.Black.copy(alpha = 0.82f),
                    contentColor = Color.White
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 7.sp,
                        lineHeight = 8.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlayerDownloadStatusPill(text: String) {
    if (text.isBlank()) return
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.Black.copy(alpha = 0.52f),
        contentColor = MaterialTheme.colorScheme.primary
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                Icons.Default.Download,
                null,
                Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PlayerMoreOptionRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .playerControlFocus(shape) {},
        shape = shape,
        color = Color.White.copy(alpha = 0.055f),
        contentColor = Color.White
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.92f))
            Text(
                label,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White
            )
            value?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.66f),
                    maxLines = 1
                )
            }
        }
    }
}

/*
 * PLAYER_ENGINE_ROW_AND_POPUP_RESTORE_V50
 *
 * Keep every player choice in one equal-width row. Selection is persistent
 * styling; D-pad focus remains a separate TV-only treatment. The compact
 * label keeps Auto / Media3 / VLC / ExoPlayer visually balanced in one row.
 */
@Composable
private fun PlayerEngineChoiceButton(
    engine: PlaybackEngine,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = context.isTvLikeDevice(configuration)
    val controlHeight = if (isTv) 44.dp else 40.dp
    val shape = RoundedCornerShape(10.dp)

    Surface(
        onClick = onClick,
        modifier = modifier
            .height(controlHeight)
            .playerControlFocus(shape) {},
        shape = shape,
        color = if (selected) {
            Color(0xFF303A49)
        } else {
            Color.White.copy(alpha = 0.055f)
        },
        border = androidx.compose.foundation.BorderStroke(
            if (selected) 1.5.dp else 1.dp,
            if (selected) {
                Color(0xFF9AA9BD)
            } else {
                Color.White.copy(alpha = 0.10f)
            }
        ),
        contentColor = Color.White
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                engine.playerChoiceLabel(),
                style = if (isTv) {
                    MaterialTheme.typography.labelMedium
                } else {
                    MaterialTheme.typography.labelSmall
                },
                fontWeight = if (selected) {
                    androidx.compose.ui.text.font.FontWeight.SemiBold
                } else {
                    androidx.compose.ui.text.font.FontWeight.Medium
                },
                color = Color.White.copy(alpha = if (selected) 1f else 0.90f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}


/*
 * Picture mode uses the same selected-vs-focused visual language as Player.
 * Eight presets are shown as two uniform rows of four so every choice remains
 * visible without shrinking long labels into unreadable chips.
 */
@Composable
internal fun PlayerVisualChoiceButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = context.isTvLikeDevice(configuration)
    val controlHeight = if (isTv && !compact) 56.dp else 44.dp
    val shape = RoundedCornerShape(10.dp)

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(controlHeight).focusProperties { canFocus = enabled }
            // Preview choices share a compact grid and own their exact bounds.
            // Zooming a focused choice paints over its neighbours in a corner dialog.
            .playerControlFocus(shape, scaleOnFocus = false, minimumTargetSize = controlHeight) {},
        shape = shape,
        color = if (selected) {
            Color(0xFF303A49)
        } else {
            Color.White.copy(alpha = 0.055f)
        },
        border = androidx.compose.foundation.BorderStroke(
            if (selected) 1.5.dp else 1.dp,
            if (selected) {
                Color(0xFF9AA9BD)
            } else {
                Color.White.copy(alpha = 0.10f)
            }
        ),
        contentColor = Color.White
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (isTv) 11.sp else 10.sp,
                    lineHeight = if (isTv) 13.sp else 11.sp
                ),
                fontWeight = if (selected) {
                    androidx.compose.ui.text.font.FontWeight.SemiBold
                } else {
                    androidx.compose.ui.text.font.FontWeight.Medium
                },
                color = Color.White.copy(alpha = if (!enabled) .45f else if (selected) 1f else 0.90f),
                maxLines = 2,
                softWrap = true
            )
        }
    }
}

@Composable
private fun PlayerPictureModeActionButton(
    label: String,
    modifier: Modifier,
    primary: Boolean = false,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    NikTvActionButton(
        label = label,
        modifier = modifier,
        primary = primary,
        icon = icon,
        onClick = onClick
    )
}

@Composable
internal fun PictureModeQuickOverlay(
    profiles: List<VideoAppearanceProfile>,
    preview: VideoAppearanceProfile,
    focusSettingsOnEnter: Boolean,
    onPreview: (VideoAppearanceProfile) -> Unit,
    onSettings: () -> Unit,
    onApply: () -> Unit,
    onSkip: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = context.isTvLikeDevice(configuration)
    val compactPhone = configuration.usesPhoneLayout(isTv)
    val columns = if (compactPhone) 2 else 4
    val modeRequesters = remember(profiles.map { it.id }) { profiles.map { FocusRequester() } }
    val skipRequester = remember { FocusRequester() }
    val settingsRequester = remember { FocusRequester() }
    val applyRequester = remember { FocusRequester() }
    val selectedModeRequester = modeRequesters.getOrNull(profiles.indexOfFirst { it.id == preview.id }.coerceAtLeast(0)) ?: settingsRequester
    val entry = if (focusSettingsOnEnter) settingsRequester else selectedModeRequester
    PlayerPreviewOverlay(title = "Picture mode", subtitle = "Preview: ${preview.name} | Apply to save",
        onDismissRequest = onSkip,
        modifier = Modifier.playerChoiceFocusEntry(entry),
        content = {
            Column(
                Modifier.then(
                    if (compactPhone) {
                        Modifier
                    } else {
                        // Match the mode grid to the dialog/action width on
                        // tablets and TVs. A fixed 420dp grid left an empty
                        // column directly above the right-aligned Apply button.
                        Modifier.fillMaxWidth()
                    }
                ),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                profiles.chunked(columns).forEachIndexed { row, rowModes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        rowModes.forEachIndexed { column, profile ->
                            val index = row * columns + column
                            PlayerVisualChoiceButton(
                                label = profile.name,
                                selected = profile.id == preview.id,
                                modifier = Modifier.weight(1f).focusRequester(modeRequesters[index]).focusProperties {
                                    left = if (column > 0) modeRequesters[index - 1] else FocusRequester.Cancel
                                    right = if (column < rowModes.lastIndex) modeRequesters[index + 1] else FocusRequester.Cancel
                                    up = if (row > 0) modeRequesters[index - columns] else FocusRequester.Cancel
                                    down = modeRequesters.getOrNull(index + columns) ?: applyRequester
                                },
                                onClick = { onPreview(profile) }
                            )
                        }
                        repeat(columns - rowModes.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        },
        actions = {
            PlayerPicturePreviewActions(selectedModeRequester, settingsRequester, skipRequester, applyRequester,
                onSettings, onSkip, onApply)
        })
}


@Composable
internal fun PlayerMoreOptionsDialog(
    detailLines: List<String>,
    onDismiss: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val compactLandscape = configuration.usesShortWideLayout(rememberPlayerTvDevice())
    val optionsBodyMaxHeight =
        (configuration.screenHeightDp * if (compactLandscape) .55f else .68f).dp
    val closeRequester = remember { FocusRequester() }

    NikChoiceSheet(onDismissRequest = onDismiss,
        modifier = Modifier.initialFocusEntry(closeRequester, enabled = playerUsesDirectionalInput()),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Playback information", color = Color.White)
                Text(
                    "Details for the current stream",
                    color = Color.White.copy(alpha = 0.62f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth()

                    .heightIn(max = optionsBodyMaxHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (detailLines.any { it.isNotBlank() }) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Black.copy(alpha = 0.34f)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            detailLines.filter(String::isNotBlank).forEach { line ->
                                Text(
                                    line,
                                    color = Color.White.copy(alpha = 0.72f),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }

            }
        },
        confirmButton = {
            NikTvTextActionButton(
                onClick = onDismiss,
                modifier = Modifier
                    .focusRequester(closeRequester)
                    .playerControlFocus(RoundedCornerShape(12.dp)) {},
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Close")
            }
        }, scrollBody = false)
}

/**
 * A seek bar with an Android 16-style vertical indicator. The left-aligned
 * readout is clipped into active/inactive layers as the fill passes beneath it.
 */
/**
 * MODERN_PLAYER_CHROME_V48
 * Slim full-width scrubber with time readouts above the rail. D-pad Left/Right
 * batches quick D-pad previews; leaving or hiding the rail commits its final target.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun PlaybackProgressBar(
    position: Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    mediaKey: String,
    compact: Boolean = false,
    active: Boolean = true,
    modifier: Modifier = Modifier,
    commitOnRelease: Boolean = false,
    bufferedPosition: Long? = null,
    externalSeekRevision: Int = 0,
    offlineFeedback: OfflineGestureFeedback? = null
) {
    val download = rememberPlayerDownloadedData()
    val safeDuration = duration.coerceAtLeast(0L)
    var preview by remember(mediaKey, externalSeekRevision) { mutableStateOf<Long?>(null) }
    var pendingSeek by remember(mediaKey, externalSeekRevision) { mutableStateOf<Long?>(null) }
    var revision by remember(mediaKey, externalSeekRevision) { mutableIntStateOf(0) }
    var commitRevision by remember(mediaKey, externalSeekRevision) { mutableIntStateOf(0) }
    var directionHeld by remember(mediaKey, externalSeekRevision) { mutableStateOf(false) }
    val holdAcceleration = remember(mediaKey, externalSeekRevision) { SeekHoldAcceleration() }
    var dragging by remember(mediaKey, externalSeekRevision) { mutableStateOf(false) }
    val scrubbing = active && (dragging || directionHeld)
    val scrubOrigin = remember(scrubbing, mediaKey) { position }
    DisposableEffect(offlineFeedback, scrubbing) {
        offlineFeedback?.scrubbing = scrubbing
        onDispose { offlineFeedback?.scrubbing = false }
    }
    val seek by rememberUpdatedState(onSeek)
    val currentMediaKey by rememberUpdatedState(mediaKey)
    val currentExternalRevision by rememberUpdatedState(externalSeekRevision)
    fun commitPendingSeek() {
        val target = pendingSeek ?: return
        pendingSeek = null
        commitRevision++
        seek(target.coerceIn(0L, safeDuration))
    }
    DisposableEffect(mediaKey, externalSeekRevision) {
        val ownedSeek = onSeek
        onDispose {
            // A hidden controls overlay still owes the user's final seek. A
            // different episode/retry must never inherit the old cursor target.
            if (currentMediaKey == mediaKey && currentExternalRevision == externalSeekRevision) pendingSeek?.let { target ->
                pendingSeek = null
                runCatching { ownedSeek(target) }
            }
        }
    }
    LaunchedEffect(mediaKey, externalSeekRevision, revision, directionHeld, dragging, active) {
        if (!active) {
            commitPendingSeek()
            preview = null; directionHeld = false; dragging = false; holdAcceleration.reset()
            return@LaunchedEffect
        }
        if (pendingSeek == null || directionHeld || dragging) return@LaunchedEffect
        delay(450L)
        commitPendingSeek()
    }
    LaunchedEffect(mediaKey, externalSeekRevision, commitRevision) {
        if (commitRevision == 0) return@LaunchedEffect
        delay(1_000L)
        if (pendingSeek == null) preview = null
    }
    LaunchedEffect(mediaKey, externalSeekRevision, position, commitRevision, commitOnRelease) {
        if (commitOnRelease && pendingSeek == null && !directionHeld && !dragging &&
            preview?.let { kotlin.math.abs(position - it) <= 500L } == true) preview = null
    }
    val safePosition = (preview ?: position).coerceIn(0L, safeDuration)
    val fraction = if (safeDuration > 0L) safePosition.toFloat() / safeDuration else 0f
    val elapsed = formatPlayerTime(safePosition)
    val remaining = formatPlayerTime(safeDuration - safePosition)
    val total = formatPlayerTime(safeDuration)
    Column(
        modifier
            .height(if (compact) 40.dp else 58.dp)
            .padding(horizontal = if (compact) 5.dp else 7.dp, vertical = 3.dp)
            .onPreviewKeyEvent { event ->
                if (!active) return@onPreviewKeyEvent true
                if (event.key in listOf(ComposeKey.DirectionCenter, ComposeKey.Enter, ComposeKey.NumPadEnter)) {
                    if (event.type == ComposeKeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) commitPendingSeek()
                    return@onPreviewKeyEvent true
                }
                val direction = when (event.key) {
                    ComposeKey.DirectionLeft, ComposeKey.MediaRewind -> -1
                    ComposeKey.DirectionRight, ComposeKey.MediaFastForward -> 1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == ComposeKeyEventType.KeyDown) {
                    val step = holdAcceleration.step(direction, event.nativeKeyEvent.eventTime,
                        event.nativeKeyEvent.repeatCount > 0, safeDuration)
                    directionHeld = true
                    preview = seekPreviewPosition(preview ?: position, direction, safeDuration, step)
                    pendingSeek = preview
                    revision++
                } else if (event.type == ComposeKeyEventType.KeyUp) {
                    holdAcceleration.release(direction)
                    directionHeld = holdAcceleration.isHeld
                    // Local seeks do not need the network-request batching window.
                    // A held key still produces a single seek at its final cursor.
                    if (commitOnRelease && !directionHeld) commitPendingSeek()
                    revision++
                }
                true
            }
            .onFocusChanged { if (!it.hasFocus) {
                directionHeld = false
                holdAcceleration.reset()
                commitPendingSeek()
            } }
            .focusProperties { canFocus = active }
            .focusable(),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f).padding(end = 8.dp)) {
                if (scrubbing && offlineFeedback != null) {
                    Text(offlineSeekLabel(safePosition - scrubOrigin), color = Color.White,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                } else if (download != null) PlayerDownloadedDataLabel(download)
            }
            Text(
                "−$remaining  /  $total",
                color = Color.White.copy(alpha = 0.70f),
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
            )
        }
        Slider(
            // Use one normalized unit for the thumb, painted track and accessibility range.
            // Millisecond values were being clamped at the range endpoint on device.
            value = fraction,
            onValueChange = {
                holdAcceleration.reset()
                directionHeld = false
                dragging = true
                preview = (it.toDouble() * safeDuration).toLong().coerceIn(0L, safeDuration)
                pendingSeek = preview
                revision++
            },
            onValueChangeFinished = { dragging = false; revision++; commitPendingSeek() },
            enabled = active && safeDuration > 0L,
            valueRange = 0f..1f,
            modifier = Modifier.fillMaxWidth().height(if (compact) 20.dp else 28.dp)
                .focusProperties { canFocus = false },
            thumb = {
                Text(
                    elapsed,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.primary)
                        .semantics { contentDescription = "Current playback time $elapsed" }
                        .padding(horizontal = 6.dp, vertical = if (compact) 1.dp else 3.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false
                )
            },
            track = {
                PlayerProgressTrack(fraction, compact,
                    bufferedFraction = bufferedPosition?.let { if (safeDuration > 0L) it.toFloat() / safeDuration else 0f }) {
                    if (download != null && safeDuration > 0L) PlayerDownloadedTrackMarks(download, Modifier.matchParentSize())
                }
            },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent
            )
        )
    }
}

private fun Throwable.causeSequence(): Sequence<Throwable> = generateSequence(this) { it.cause }

private fun formatPlayerTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1_000L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    else "%d:%02d".format(Locale.ROOT, minutes, seconds)
}

@Composable
internal fun Modifier.playerControlFocus(
    shape: Shape = RoundedCornerShape(12.dp),
    scaleOnFocus: Boolean = true,
    minimumTargetSize: Dp? = null,
    onFocused: (Boolean) -> Unit = {}
): Modifier {
    var focused by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = rememberPlayerTvDevice()
    val directionalInput = playerUsesDirectionalInput()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inSheet = LocalNikBottomSheet.current
    val showFocus = focused && directionalInput && windowFocused
    LaunchedEffect(showFocus) { onFocused(showFocus) }
    val minimumSize = minimumTargetSize ?: when {
        isTv -> 56.dp
        configuration.usesPhoneLayout() -> 44.dp
        else -> 48.dp
    }
    return this
        // Choice rows own their measured bounds. A required minimum or scaled
        // focus frame must not paint over an adjacent sheet option.
        .then(if (inSheet) Modifier.sizeIn(minWidth = minimumSize, minHeight = minimumSize)
            else Modifier.requiredSizeIn(minWidth = minimumSize, minHeight = minimumSize))
        .onFocusChanged {
            focused = it.isFocused

        }
        .then(
            if (showFocus) {
                Modifier
                    .zIndex(2f)
                    .then(
                        if (scaleOnFocus && !inSheet) Modifier.graphicsLayer {
                            scaleX = 1.10f
                            scaleY = 1.10f
                        } else Modifier
                    )
                    .border(2.5.dp, Color.White, shape)
                    .background(Color.White.copy(alpha = 0.15f), shape)
            } else {
                Modifier
            }
        )
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
