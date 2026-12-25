package com.nikhil.niktv.torrent

import android.app.ActivityOptions
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.nikhil.niktv.MainActivity
import com.nikhil.niktv.discovery.ShortcutAction
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.PortalType
import com.nikhil.niktv.sports.openPlayfy
import com.nikhil.niktv.sports.openSports
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

private const val EXTRA_PORTAL_FOCUS = "niktv.focus_opened_portal"
private const val EXTRA_TORRENT_DOWNLOAD = "torrent_download_key"
// The exported file handler cannot accept a media object supplied by another app.
private const val EXTRA_HANDOFF = "niktv.authorized_handoff"
private val shortcutHandoff = java.util.concurrent.atomic.AtomicReference<Pair<String, com.nikhil.niktv.discovery.MediaShortcut>?>(null)

/** Both playback routes share the timeout of the viewer who opened the portal. */
internal class TorrentControlsTimeout(private val store: ProfileStore, private val scope: kotlinx.coroutines.CoroutineScope) {
    var seconds by mutableIntStateOf(3)
        private set

    suspend fun observe() = store.playerControlsTimeoutSeconds.collect { seconds = it }

    fun change(value: Int) {
        seconds = value
        scope.launch { store.setPlayerControlsTimeoutSeconds(value) }
    }
}

/** The torrent session and its local HTTP lease belong to this activity's retained model. */
class TorrentActivity : ComponentActivity(), PlayerPictureInPictureHost {
    private val model by viewModels<TorrentPortalViewModel>()
    private val alternateModel by lazy {
        ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                NikTvViewModel(application, alternateOnlyProfileKey = "alternate:torrents") as T
        })["torrent-alternate", NikTvViewModel::class.java]
    }
    private var offlineDownloadKey by mutableStateOf<String?>(null)
    private var incomingTorrentJob: kotlinx.coroutines.Job? = null
    private var playerActive = false
    override var pipModeListener: ((Boolean) -> Unit)? = null
    private val pipSupported get() = Build.VERSION.SDK_INT >= 26 &&
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
        !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    private fun pipParams() = if (Build.VERSION.SDK_INT >= 26) PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9)).apply {
            if (Build.VERSION.SDK_INT >= 31) { setAutoEnterEnabled(playerActive); setSeamlessResizeEnabled(true) }
        }.build() else null
    override fun setPlayerActiveForPip(active: Boolean) {
        playerActive = active
        if (Build.VERSION.SDK_INT >= 26 && pipSupported) pipParams()?.let(::setPictureInPictureParams)
    }
    override fun enterPlayerPictureInPicture(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || !pipSupported || !playerActive) return false
        val params = pipParams() ?: return false
        return runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)
    }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (Build.VERSION.SDK_INT in 26 until 31 && playerActive) enterPlayerPictureInPicture() }
    override fun onPictureInPictureModeChanged(inPip: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(inPip, config); pipModeListener?.invoke(inPip)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // NikTV always uses a dark surface, even when Android's system theme is
        // light. Automatic bar styling would draw black icons on this backdrop.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        val users = UserSyncStore.get(applicationContext)
        val capturedOwner = users.selectedScope.value
        val handoff = shortcutHandoff.get()?.takeIf { it.first == intent.getStringExtra(EXTRA_HANDOFF) &&
            it.second.owner == capturedOwner && shortcutHandoff.compareAndSet(it, null) }?.second
        val playerStore = ProfileStore(applicationContext).let { store ->
            capturedOwner?.let(store::scoped) ?: store
        }
        lifecycleScope.launch { users.selectedScope.collect { if (it != capturedOwner) finish() } }
        offlineDownloadKey = intent.getStringExtra(EXTRA_TORRENT_DOWNLOAD)?.takeIf { it.isNotBlank() }
        if (savedInstanceState == null) {
            if (offlineDownloadKey != null) model.openDownload(requireNotNull(offlineDownloadKey))
            else receiveTorrentFile(intent)
        }
        val focusOpenedPortal = intent.getBooleanExtra(EXTRA_PORTAL_FOCUS, false)
        intent.removeExtra(EXTRA_PORTAL_FOCUS)
        setContent { MaterialTheme(colorScheme = NikColors) {
            val controlsTimeout = remember(playerStore) { TorrentControlsTimeout(playerStore, lifecycleScope) }
            LaunchedEffect(controlsTimeout) { controlsTimeout.observe() }
            val scope by users.selectedScope.collectAsStateWithLifecycle()
            val loadedHidden: Set<String>? by remember(scope) { ProfilePortalAccess.observe(applicationContext, scope) }
                .collectAsStateWithLifecycle(initialValue = null)
            val hidden = loadedHidden ?: setOf(ProfilePortalAccess.TORRENTS)
            LaunchedEffect(loadedHidden, scope, offlineDownloadKey) {
                if (loadedHidden != null && ProfilePortalAccess.TORRENTS in hidden)
                    openMain(PortalNavigationRequests.PROFILE_CHOOSER)
            }
            val portals by remember { ProfileStore(applicationContext).profiles }.collectAsStateWithLifecycle(initialValue = emptyList())
            val viewers by users.profiles.collectAsStateWithLifecycle(initialValue = emptyList())
            val viewer = viewers.firstOrNull { it.id == scope?.profileId }
            val viewerLayout by rememberViewerLayout(scope)
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(handoff) {
                val card = handoff?.discoveryCard() ?: return@LaunchedEffect
                val access = ProfilePortalAccess.hidden(applicationContext, handoff.owner)
                if (ProfilePortalAccess.TORRENTS in access || handoff.type.title in ProfilePortalAccess.blocked(access, ProfilePortalAccess.TORRENTS)) return@LaunchedEffect
                val history = TorrentLibraryStore.observe(application, capturedOwner).first().continueWatching
                if (users.selectedScope.value != handoff.owner) return@LaunchedEffect
                val recent = history.firstOrNull { it.card?.key == card.key }
                val current = recent?.card ?: card
                when (handoff.action) {
                    ShortcutAction.DETAILS -> model.open(current, initialEpisode = recent?.tmdbEpisode)
                    ShortcutAction.PLAY -> if (recent != null) model.resumeLibrary(recent) else model.open(card, startPlayback = true)
                    ShortcutAction.TORRENTS -> model.open(current, preferAlternate = false,
                        initialEpisode = recent?.tmdbEpisode, startPlayback = true)
                    ShortcutAction.ASK -> return@LaunchedEffect
                    else -> alternateModel.openShortcutSource(handoff.action,
                        torrentAlternateRequest(current, recent?.tmdbEpisode).copy(resumePositionMillis = recent?.positionMillis))
                }
            }
            val alternateState by alternateModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(alternateState.error, alternateState.nowPlaying?.playbackAttemptId) {
                if (alternateState.nowPlaying != null && alternateState.error != null) {
                    android.widget.Toast.makeText(this@TorrentActivity, alternateState.error, android.widget.Toast.LENGTH_LONG).show()
                    alternateModel.dismissError()
                }
            }
            DisposableEffect(model, alternateModel) {
                model.alternateStarter = alternateModel::openAlternateSourcesAutomatically
                model.alternateDownloadStarter = alternateModel::openAlternateDownloadSources
                onDispose { model.alternateStarter = null; model.alternateDownloadStarter = null }
            }
            val orientation by rememberUiOrientationMode()
            ApplyUiOrientation(orientation, playingVideo = state.playing != null || alternateState.nowPlaying != null)
            val browserState = rememberSaveableStateHolder()
            val portalFocus = remember { PortalFocusReturn() }
            val view = LocalView.current
            val actions = portals.filter { ProfilePortalAccess.key(it) !in hidden }.map { portal ->
                DirectPortalAction(portal.displayName, if (portal.portalType == PortalType.STALKER) Icons.Default.Tv else Icons.Default.Key,
                    id = portal.cacheKey(), open = { openMain(portal.cacheKey(), !view.isInTouchMode) })
            } + listOfNotNull(
                com.nikhil.niktv.sports.flixQuestLivePortalAction(this, hidden, lifecycleScope),
                DirectPortalAction("Sports", Icons.Default.SportsCricket, id = "sports", opensNewWindow = true, open = {
                    lifecycleScope.launch { scope?.let { users.rememberDestination(it, ViewerDestination(ViewerDestinationKind.SPORTS)) }; openSports(!view.isInTouchMode); finish() }
                }).takeIf { ProfilePortalAccess.sportsAllowed(hidden) },
                DirectPortalAction("Torrents", Icons.Default.Download, selected = true, id = "torrents", opensNewWindow = true, open = {})
                    .takeIf { ProfilePortalAccess.TORRENTS !in hidden })
            val entryFocus = if (focusOpenedPortal && actions.size > 1) portalFocus.requester("torrents") else null
            LaunchedEffect(entryFocus, loadedHidden, portals) {
                if (entryFocus != null && loadedHidden != null && ProfilePortalAccess.TORRENTS !in hidden) {
                    withFrameNanos { }
                    runCatching { entryFocus.requestFocus() }
                }
            }
            CompositionLocalProvider(com.nikhil.niktv.discovery.LocalShortcutPicker provides remember(scope) {
                com.nikhil.niktv.discovery.ShortcutPicker(ProfilePortalAccess.TORRENTS)
            },
                com.nikhil.niktv.data.ProfilePortalAccess.LocalBlockedTabs provides ProfilePortalAccess.blocked(hidden, ProfilePortalAccess.TORRENTS), LocalViewingOwner provides scope, LocalSelectedUserProfile provides viewer,
                LocalViewerLayout provides viewerLayout,
                LocalOpenUserProfiles provides { openMain(PortalNavigationRequests.PROFILE_CHOOSER) },
                LocalPlayAlternateSource provides alternateModel::playAlternateSourceAutomatically,
                LocalSearchAlternateSource provides alternateModel::searchAlternateSources,
                LocalRedownloadOffline provides alternateModel::redownloadOffline,
                LocalEpisodePrefetchActions provides { request -> if (state.nextTarget == null) null else model.nextEpisodeDownloadActions(request) },
                LocalSearchMovieBox provides if (com.nikhil.niktv.data.movieBoxSigningKey().isNotBlank()) alternateModel::searchMovieBoxSources else null,
                com.nikhil.niktv.ui.LocalResetTileSources provides alternateModel::resetTileSources,
                LocalUpNextEpisodeTitle provides remember { alternateModel::observeUpNextEpisodeTitle },
                LocalDirectPortalActions provides actions, LocalPortalFocusReturn provides portalFocus) {
                com.nikhil.niktv.discovery.MediaShortcutSheet()
                Surface(color = NikColors.background, contentColor = NikColors.onBackground) {
                    Box(Modifier.fillMaxSize()) {
                    if (state.playing != null) {
                        Box(Modifier.fillMaxSize()) {
                            CompositionLocalProvider(LocalPlaybackDownloadProgress provides model.downloadProgress.takeUnless { state.playing!!.offlinePlayback }) {
                            LaunchedEffect(state.notice) {
                                state.notice?.let {
                                    android.widget.Toast.makeText(this@TorrentActivity, it, android.widget.Toast.LENGTH_SHORT).show()
                                    model.dismissNotice()
                                }
                            }
                            // Discard the previous request immediately while legacy metadata resolves.
                            val transferKey by key(state.playing!!.url, state.downloads) {
                                produceState<String?>(null) { value = model.playingDownloadKey(state) }
                            }
                            val transferInfo = transferKey?.let { state.downloadInfo[it] }
                            PlayerScreen(state.playing!!, if (offlineDownloadKey != null) ::finish else model::exitPlayer,
                                model::retry, model::retryDecoder, model::retry,
                                {}, model::nextEpisode, model::progress, playbackEngine = state.playbackEngine,
                                torrentDownloadEnabled = !state.playing!!.offlinePlayback && state.transfer != null,
                                onDownload = model::downloadPlayingTorrent, downloadRemovable = false,
                                offlineDownloadPresent = transferInfo?.status == OfflineDownloadStatus.COMPLETE,
                                offlineDownloadInProgress = transferInfo?.status in setOf(OfflineDownloadStatus.QUEUED, OfflineDownloadStatus.DOWNLOADING),
                                offlineDownloadProgress = transferInfo?.percent?.div(100f),
                                offlineDownloadProgressText = transferInfo?.takeIf { it.status == OfflineDownloadStatus.DOWNLOADING }
                                    ?.progressLabel() ?: state.transfer?.takeIf { it.totalBytes > 0 && !state.playing!!.offlinePlayback }
                                    ?.let { "Stream cache · ${torrentSize(it.downloadedBytes)} / ${torrentSize(it.totalBytes)}" },
                                controlsTimeoutSeconds = controlsTimeout.seconds,
                                onControlsTimeoutChanged = controlsTimeout::change,
                                onChooseAlternateSource = if (state.title != null && offlineDownloadKey == null) { position, _ -> model.chooseSource(position) } else null,
                                onPlayItem = model::queueEpisode, onVideoFrameRendered = model::playbackStarted,
                                onPlaybackEngineChanged = model::playbackEngine, startFullscreen = true)
                            }
                            (state.transfer?.storageWarning ?: state.nextStorageWarning?.let { "Next episode: $it" })?.let { warning ->
                                Surface(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(16.dp).widthIn(max = 640.dp),
                                    shape = RoundedCornerShape(12.dp), color = Color(0xDC231C13), contentColor = Color(0xFFFFCC80)) {
                                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.WarningAmber, contentDescription = null, Modifier.size(18.dp))
                                        Text(warning, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            if (state.advanceRequested && !state.nextReady) Surface(
                                Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(16.dp).widthIn(max = 640.dp),
                                shape = RoundedCornerShape(12.dp), color = Color(0xEE171B24), contentColor = Color.White) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (state.nextFailed) Icon(Icons.Default.ErrorOutline, contentDescription = "Preparation failed", Modifier.size(18.dp))
                                        else CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Text(state.nextStatus ?: "Preparing the next episode…", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        NikTvActionButton("Choose source", model::chooseNextSource)
                                        NikTvActionButton("Retry next", model::retryNext)
                                    }
                                }
                            }
                        }
                    } else if (offlineDownloadKey != null) {
                        // An owned local download remains playable without enabling
                        // the portal. Never expose its online browser through this route.
                        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                            if (state.error == null) CircularProgressIndicator()
                            Text(state.error ?: state.loading ?: "Opening downloaded video…")
                            state.error?.let { com.nikhil.niktv.ui.ErrorRecovery(it, "Offline playback") }
                            NikTvActionButton("Close", ::finish)
                        }
                    } else if (loadedHidden != null && ProfilePortalAccess.TORRENTS !in hidden)
                        browserState.SaveableStateProvider("torrent-browser") {
                            TorrentPortalScreen(model, viewer?.name ?: "Profile", { openMain(PortalNavigationRequests.PROFILE_CHOOSER) }, ::finish, entryFocus,
                                onSettings = { openMain(PortalNavigationRequests.SETTINGS) },
                                offlineDownloads = { close ->
                                    OfflineDownloadsScreen(alternateState, play = { entry ->
                                        if (entry.profileKey == TORRENT_OFFLINE_PROFILE) model.playDownload(entry)
                                        else alternateModel.playOfflineDownload(entry)
                                    }, playRecording = alternateModel::playRecording, remove = alternateModel::removeOfflineEntry, close = close)
                                })
                        }
                    alternateState.nowPlaying?.let { playback ->
                        val offlineEntry = alternateState.offlineDownloads.firstOrNull { playerOfflineEntryMatches(it, playback) }
                        val offlineInfo = offlineEntry?.let { observedOfflineDownloadInfo(it) }
                        Surface(Modifier.fillMaxSize(), color = NikColors.background) {
                            PlayerScreen(media = playback, onBack = { model.alternateClosed(playback); alternateModel.closePlayer() },
                                onRetry = { alternateModel.retryPlayback(it, playback) },
                                onRetryAlternateDecoder = { alternateModel.retryPlaybackWithAlternateDecoder(it, playback) },
                                onPlaybackAuthorizationFailure = { alternateModel.retryPlaybackAfterAuthorizationFailure(it, playback) },
                                onPlayPrevious = alternateModel::playPreviousEpisode, onPlayNext = alternateModel::playNextEpisode,
                                onProgress = { key, position, duration ->
                                    alternateModel.savePlaybackProgress(playback, key, position, duration)
                                    model.alternateProgress(playback, position, duration)
                                },
                                onChooseAlternateSource = { position, reader -> alternateModel.openPlayingAlternateSources(position, playback, reader) },
                                alternateSourceChooserOpen = alternateState.alternateSources?.minimized == false,
                                onDownload = alternateModel::downloadNowPlaying,
                                offlineDownloadPresent = offlineInfo?.status == OfflineDownloadStatus.COMPLETE,
                                offlineDownloadInProgress = offlineInfo?.status in setOf(OfflineDownloadStatus.QUEUED, OfflineDownloadStatus.DOWNLOADING),
                                offlineDownloadProgress = offlineInfo?.percent?.div(100f),
                                offlineDownloadProgressText = offlineInfo?.progressLabel(),
                                downloadRemovable = false,
                                onPlaybackIntentChanged = { alternateModel.setPlaybackIntent(playback.playbackAttemptId, it) },
                                playbackEngine = alternateState.playbackEngine,
                                onPlaybackEngineChanged = alternateModel::setPlaybackEngine,
                                controlsTimeoutSeconds = controlsTimeout.seconds,
                                onControlsTimeoutChanged = controlsTimeout::change, startFullscreen = true)
                        }
                    }
                    }
                }
                alternateState.alternateSources?.let { sources ->
                    AlternateSourceDialog(sources, alternateModel::minimizeAlternateSources,
                        alternateModel::findAlternateSources, alternateModel::chooseAlternateStream, alternateModel::preferAlternateSeriesServer, alternateModel::chooseAlternateSourcesManually,
                        downloadTorrents = if (sources.downloadMode) ({ alternateModel.closeAlternateSources(); model.downloadTorrentInstead() }) else null,
                        select = alternateModel::selectAlternateSource, reopen = alternateModel::reopenAlternateSources, pauseSearch = alternateModel::toggleAlternateSearchPause, cancelSearch = alternateModel::cancelAlternateSearch,
                searchMovieBox = alternateModel::searchMovieBox, chooseMovieBox = alternateModel::chooseMovieBoxTitle,
                closeMovieBox = alternateModel::closeMovieBoxSearch, reset = { alternateModel.resetTileSources(sources.request) })
                }
                alternateState.alternateEpisodeTransition?.let { AlternateEpisodeProgress(alternateModel, it) }
                ParentalPinPrompt(alternateModel)
            }
        } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveTorrentFile(intent)
    }

    private fun receiveTorrentFile(incoming: Intent) {
        val uri = TorrentDescriptorStore.incoming(incoming) ?: return
        incomingTorrentJob?.cancel()
        incomingTorrentJob = lifecycleScope.launch {
            val owner = UserSyncStore.get(applicationContext).selectedScope.value
            if (owner == null || ProfilePortalAccess.TORRENTS in ProfilePortalAccess.observe(applicationContext, owner).first()) {
                openMain(PortalNavigationRequests.PROFILE_CHOOSER)
                return@launch
            }
            alternateModel.closePlayer()
            offlineDownloadKey = null
            model.openTorrentFile(uri)
        }
    }

    private fun openMain(portal: String, focus: Boolean = false) {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(PortalNavigationRequests.EXTRA_PORTAL, portal)
            .putExtra(PortalNavigationRequests.EXTRA_RESTORE_FOCUS, focus), ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
        finish()
    }
    override fun onStart() { super.onStart(); window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    override fun onStop() { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); super.onStop() }
    override fun finish() { super.finish(); if (Build.VERSION.SDK_INT < 34) @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
}

internal fun Context.openTorrents(focusPortal: Boolean = false, shortcut: com.nikhil.niktv.discovery.MediaShortcut? = null) {
    val intent = Intent(this, TorrentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra(EXTRA_PORTAL_FOCUS, focusPortal)
    if (shortcut != null) {
        val nonce = java.util.UUID.randomUUID().toString()
        shortcutHandoff.set(nonce to shortcut)
        intent.putExtra(EXTRA_HANDOFF, nonce)
    }
    if (findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent, ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
}

internal fun Context.openTorrentDownload(key: String) {
    val intent = Intent(this, TorrentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra(EXTRA_TORRENT_DOWNLOAD, key)
    if (findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent, ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
}
