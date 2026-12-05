package com.nikhil.niktv.discovery

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.NikTvState
import com.nikhil.niktv.ui.isTvLikeDevice
import kotlinx.coroutines.delay
import java.io.File

/** Reuse Home's artwork/gesture presentation without resolving provider availability. */
@Composable
internal fun DiscoveryFavoritesHero(state: NikTvState, scrolling: Boolean,
    open: (FavoriteItem) -> Unit, toggleFavorite: (FavoriteItem) -> Unit, presentation: (DiscoveryCard?) -> Unit,
    playRequester: FocusRequester? = null, infoRequester: FocusRequester? = null,
    showInfo: ((FavoriteItem) -> Unit)? = null, onDown: () -> Unit = {}, onUp: () -> Boolean = { false }) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val phone = usesDiscoveryPhoneLayout(configuration, context.isTvLikeDevice(configuration))
    val profile = state.session?.profile?.cacheKey() ?: state.savedProfile?.cacheKey().orEmpty()
    val favorites = remember(state.favorites, profile) { libraryFavoriteHeroes(state.favorites, profile) }
    var removal by remember(profile) { mutableStateOf<FavoriteItem?>(null) }
    var selectedKey by rememberSaveable(profile) { mutableStateOf<String?>(null) }
    val index = favorites.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    val favorite = favorites.getOrNull(index)
    val cache = remember(context) { DiscoveryCache(File(context.cacheDir, "discovery_preview")) }
    val entry = favorite?.let { LibraryEntry(it.media, it.kind, favorite = it) }
    val identity = "$profile:${favorite?.key}"
    val cached by produceState<Pair<String, DiscoveryCard?>?>(null, identity, entry?.media) {
        value = null
        if (entry != null) value = identity to libraryCachedPresentation(cache, entry)
    }
    val card = cached?.takeIf { it.first == identity }?.second ?: entry?.let { providerDetailFallback(it.media, it.type) }
    val publish by rememberUpdatedState(presentation)
    LaunchedEffect(identity, card, phone) {
        // Prefer cached landscape artwork; retain a provider poster fallback when no
        // backdrop is available, rather than leaving the wide hero empty.
        publish(if (phone) card else card?.let { it.copy(backdrop = it.backdrop?.takeIf(String::isNotBlank) ?: it.poster) })
    }
    DisposableEffect(Unit) { onDispose { publish(null) } }
    if (favorite == null) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var focused by remember { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    val view = LocalView.current
    val details = LocalOpenProviderDiscovery.current
    val reduced = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    fun move(direction: Int) { selectedKey = favorites[Math.floorMod(index + direction, favorites.size)].key }
    LaunchedEffect(identity, favorites, scrolling, foreground, focused, touching, reduced, removal) {
        if (favorites.size > 1 && !scrolling && foreground && !focused && !touching && !reduced && removal == null) {
            while (true) {
                delay(8_000)
                if (view.hasWindowFocus()) { move(1); break }
            }
        }
    }
    val navigationInset = LocalHeroNavigationInset.current
    val wideHeroHeight = trialHeroFrameHeight(trialHeroBaseHeight(configuration.screenHeightDp.toFloat(), true,
        context.isTvLikeDevice(configuration)), LocalDensity.current.fontScale).dp + navigationInset
    val publishGlass = LocalPublishMobileGlassSource.current
    // Resolve cached presentation before painting a temporary provider crop.
    // The backdrop retains its prepared image while the next selection loads.
    val headerArtwork = thumbnailArtworkUrl((card?.backdrop ?: card?.poster)
        .takeIf { cached?.first == identity }, 1280)
    var preparedArtwork by remember(identity) { mutableStateOf<String?>(null) }
    var failedArtwork by remember(identity) { mutableStateOf<String?>(null) }
    SideEffect { if (headerArtwork != null) preparedArtwork = headerArtwork }
    val displayedArtwork = (headerArtwork ?: preparedArtwork).takeUnless { it == failedArtwork }
    val sceneArtwork = LocalDiscoverySceneArtwork.current
    val sceneBounds = LocalDiscoverySceneBounds.current
    var heroBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    LaunchedEffect(displayedArtwork, heroBounds, sceneArtwork, sceneBounds, phone) {
        if (!phone) publishGlass(MobileGlassSource(displayedArtwork,
            if (sceneArtwork) sceneBounds else heroBounds, topAligned = !sceneArtwork, fillWidth = !sceneArtwork))
    }
    val localPlay = remember { FocusRequester() }
    val localInfo = remember { FocusRequester() }
    val play = playRequester ?: localPlay
    val info = infoRequester ?: localInfo
    val openInfo: () -> Unit = {
        if (showInfo != null) showInfo(favorite)
        else if (favorite.source == FavoriteSource.TMDB) open(favorite)
        else details(requireNotNull(entry).type, favorite.media, listOf(favorite.media))
    }
    // Home's recycled feed reserves a 10dp top gutter before this same hero.
    Box(Modifier.padding(top = if (phone) 10.dp else 0.dp).then(if (phone) Modifier.wrapContentWidth(unbounded = true).requiredWidth(configuration.screenWidthDp.dp) else Modifier.fillMaxWidth().height(wideHeroHeight)).onGloballyPositioned { heroBounds = it.boundsInWindow() }.onFocusChanged { focused = it.hasFocus }.focusGroup().pointerInput(identity) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touching = true
            try { waitForUpOrCancellation(pass = PointerEventPass.Initial) } finally { touching = false }
        }
    }) {
        if (!phone) {
            // Wide My List shares Home's full-viewport backdrop behind its tiles.
            if (!sceneArtwork) Box(Modifier.matchParentSize().clipToBounds()) {
                DiscoveryBackdropArtwork(displayedArtwork, reduced, Alignment.TopCenter, viewportShade = true, fillWidth = true,
                    onFailure = { failedArtwork = it })
                DiscoveryHeroShade(Modifier.fillMaxSize())
            }
            DiscoveryHero(card, null, wideHeroHeight,
                landscape = true, compact = true, detail = false, loading = cached == null,
                inList = true, playRequester = play, infoRequester = info,
                play = { open(favorite) }, add = { removal = favorite }, info = openInfo,
                onFocus = {}, onDown = onDown, onUp = onUp,
                previous = { move(-1) }, next = { move(1) }, carousel = favorites.size > 1,
                index = index, count = favorites.size, playLabel = "Open", openDetails = true)
        } else DiscoveryPhoneHero(card?.copy(backdrop = displayedArtwork, poster = null), null, phoneDiscoveryHeroHeight(), false, false, true, play, info,
            play = { open(favorite) }, add = { removal = favorite }, info = openInfo,
            previous = { move(-1) }, next = { move(1) }, carousel = favorites.size > 1,
            index = index, count = favorites.size, playLabel = "Open", playEnabled = true,
            reduceMotion = reduced, onFocus = {}, onDown = onDown,
            header = null, openDetails = true)
    }
    removal?.let { pending -> LibraryRemoveDialog(pending, { removal = null }, {
        removal = null
        toggleFavorite(pending)
    }) }
}
