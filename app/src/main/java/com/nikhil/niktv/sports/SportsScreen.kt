package com.nikhil.niktv.sports

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.time.Instant
import kotlinx.coroutines.delay

@Composable
internal fun rememberSportsStreamScroll(channelKey: String?): LazyGridState =
    rememberSaveable(channelKey, saver = LazyGridState.Saver) { LazyGridState() }

@Composable
internal fun SportsScreen(onClose: () -> Unit, vm: SportsViewModel? = null, source: SportsCatalogueSource = SportsCatalogueSource.CRICFY,
    portalEntryFocus: androidx.compose.ui.focus.FocusRequester? = null, unified: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val application = context.applicationContext as android.app.Application
    val factory = remember(application, source, unified) { viewModelFactory { initializer { SportsViewModel(application, source, unified) } } }
    val model = vm ?: viewModel<SportsViewModel>(key = "catalogue-${source.name}-$unified", factory = factory)
    val state by key(model) { model.state.collectAsStateWithLifecycle() }
    val back = { if (!model.back()) onClose() }
    BackHandler(onBack = back)
    val browsePreferences = remember(context, source) { SportsBrowsePreferences(context, source.storagePrefix) }
    var defaults by remember(source) { mutableStateOf(browsePreferences.read()) }
    var sport by rememberSaveable(source) { mutableStateOf(defaults.sport) }
    var status by rememberSaveable(source) { mutableStateOf(defaults.status) }
    var lastSource by rememberSaveable(source, state.selected?.key) { mutableStateOf<Int?>(null) }
    // Keep the viewport through playback, but reset it when a tile is opened
    // again. The browse state holder retains a separate viewport for each route.
    val streamsScroll = rememberSportsStreamScroll("${source.name}:${state.selected?.key}")
    val pages = rememberSaveableStateHolder()
    var enteredFromPortal by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableStateOf(Instant.now()) }
    DisposableEffect(lifecycle, model) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) model.cancelPendingFallback()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); model.suspendBrowse() }
    }
    LaunchedEffect(lifecycle, model, source, state.selected?.key, state.playing != null, state.tab) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (state.tab == SportsTab.HIGHLIGHTS && source == SportsCatalogueSource.CRICFY) return@repeatOnLifecycle
            model.resumeBrowse()
            var lastCheck = System.currentTimeMillis()
            while (true) {
                now = Instant.now()
                if (now.toEpochMilli() - lastCheck >= 30_000) { model.refreshIfStale(); lastCheck = now.toEpochMilli() }
                delay(if (state.selected == null && state.tab == SportsTab.EVENTS) 1_000 else 30_000)
            }
        }
    }
    if (state.tab == SportsTab.HIGHLIGHTS && source == SportsCatalogueSource.CRICFY) {
        CricketHighlightsScreen(onClose = onClose, selectTab = model::selectTab)
        return
    }
    val playing = state.playing
    if (playing != null) {
        val committedAttemptId = state.playback.attemptId
        SportsPlayer(playing, state.selected?.title.orEmpty(), onBack = { model.back() },
            onVideoFrameRendered = { model.playbackRendered(committedAttemptId) },
            streams = state.streams, selectedIndex = state.playingIndex ?: -1,
            navigationIndex = state.resolving ?: state.playingIndex ?: -1,
            onSelectStream = { lastSource = it; model.play(it) },
            sourceAttemptId = committedAttemptId, onRetryFresh = model::retryPlayback,
            onAuthorizationFailure = { model.playbackAuthorizationFailed(committedAttemptId) },
            onTerminalFailure = { model.playbackFailed(committedAttemptId) },
            onCancelPendingFallback = model::cancelPendingFallback, source = source)
        if (state.resolving != null) androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.TopCenter
        ) { androidx.compose.material3.LinearProgressIndicator(androidx.compose.ui.Modifier.fillMaxWidth()) }
        state.streamError?.let { error -> SportsPlaybackErrorDialog(error,
            exhausted = error.startsWith("The available sources could not play.") ||
                error == SPORTS_EXPIRED_LINK_MESSAGE || error == SPORTS_AUTHORIZATION_MESSAGE,
            retry = model::retryPlayback, choose = model::showStreamChoices, close = model::dismissStreamError) }
        return
    }
    val hub = LocalSportsHub.current
    val provider = state.selectedSources.singleOrNull()
    var switching by remember { mutableStateOf(false) }
    val selector = if (!unified) hub else if (provider == null) null else hub?.copy(
        selected = provider, available = hub.available.filter { it in state.allowedSources },
        select = { switching = true; model.selectSources(setOf(it)) },
        pendingFocus = switching, focused = { switching = false }, showTabs = true)
    CompositionLocalProvider(LocalSportsHub provides selector) {
    pages.SaveableStateProvider("${provider ?: source}:${state.browseRoute}") {
        val entryFocus = remember { portalEntryFocus.takeUnless { enteredFromPortal } }
        SideEffect { enteredFromPortal = true }
        var search by rememberSaveable { mutableStateOf("") }
        val servers by model.servers.collectAsState()
        SportsBrowseContent(state, now, sport, { sport = it }, status, { status = it }, search, { search = it },
        back, { model.refresh() }, model::open,
        { lastSource = it; model.play(it) }, streamsScroll = streamsScroll, lastSource = lastSource,
        defaults = defaults,
        saveDefaultSport = { browsePreferences.setSport(it); defaults = browsePreferences.read(); sport = it },
        saveDefaultStatus = { browsePreferences.setStatus(it); defaults = browsePreferences.read(); status = it },
        selectTab = model::selectTab, openCategory = model::openCategory, openChannel = model::openChannel, chooseStreams = model::chooseStreams,
        toggleFavourite = model::toggleFavourite, toggleFavourites = model::toggleFavourites,
        addPlaylist = model::addPlaylist, importPlaylist = model::importPlaylist, removePlaylist = model::removePlaylist,
        dismissLibraryError = model::dismissLibraryError,
        toggleChannelFlag = model::toggleChannelFlag, setAvailabilityFilter = model::setAvailabilityFilter,
        servers = servers, checkServers = model::checkServers, selectServer = model::selectServer,
        closeServerChecks = model::closeServerChecks, portalEntryFocus = entryFocus) }
    }
}
