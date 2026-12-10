package com.nikhil.niktv.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.model.DashboardSurface
import com.nikhil.niktv.ui.LocalViewingOwner
import com.nikhil.niktv.ui.isTvLikeDevice
import com.nikhil.niktv.ui.usesShortWideLayout

/** Reserve control space without moving the artwork below the glass navigation. */
internal val LocalHeroNavigationInset = staticCompositionLocalOf { 0.dp }
internal val LocalDiscoverySceneArtwork = staticCompositionLocalOf { false }
internal val LocalDiscoverySceneBounds = staticCompositionLocalOf { Rect.Zero }
/** The header remains mounted for focus ownership, but scrolls away with the feed. */
internal val LocalDiscoveryHeaderScroll = staticCompositionLocalOf<((Float) -> Unit)?> { null }

@Composable
internal fun DiscoveryArtworkShell(overlay: Boolean, phone: Boolean,
    backdropBehindRows: Boolean = false, reduceMotion: Boolean = false, initialSceneArtwork: String? = null,
    artworkIdentity: Pair<String, DashboardSurface>? = null,
    clearFailedArtwork: Boolean = false,
    publishToParent: Boolean = false,
    header: @Composable () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val short = configuration.usesShortWideLayout(
        androidx.compose.ui.platform.LocalContext.current.isTvLikeDevice(configuration))
    val initialInset = if (phone) 64.dp else if (short)
        maxOf(46.dp, (20f * density.fontScale + 22f).dp) + 12.dp
        else maxOf(56.dp, (24f * density.fontScale + 24f).dp) + 24.dp
    var inset by remember(phone, short, density.fontScale) { mutableStateOf(initialInset) }
    var viewportTop by remember { mutableFloatStateOf(0f) }
    var viewportBounds by remember { mutableStateOf(Rect.Zero) }
    val owner = LocalViewingOwner.current
    val sceneIdentity = artworkIdentity?.let { owner to it }
    var headerScroll by remember(owner, sceneIdentity, overlay, phone) { mutableFloatStateOf(0f) }
    val publishHeaderScroll = remember(owner, sceneIdentity, overlay, phone) {
        { offset: Float -> headerScroll = offset.coerceAtLeast(0f) }
    }
    var failedArtwork by remember(sceneIdentity) { mutableStateOf<String?>(null) }
    // A prior visit may have ended on a different hero. Seed only from this route's current selection.
    var artwork by remember(sceneIdentity) { mutableStateOf(initialSceneArtwork?.let { MobileGlassSource(it, Rect.Zero) }) }
    val artworkBounds = remember(sceneIdentity) { mutableStateOf(Rect.Zero) }
    val parentPublisher = LocalPublishMobileGlassSource.current
    val movingBounds = remember(artworkBounds) { { artwork?.movingBounds?.invoke() ?: artworkBounds.value } }
    val publish = remember(sceneIdentity, backdropBehindRows, publishToParent, parentPublisher) { { value: MobileGlassSource? ->
        artworkBounds.value = value?.bounds ?: Rect.Zero
        if (clearFailedArtwork && value?.artwork == failedArtwork && failedArtwork != null) artwork = null
        else if (!backdropBehindRows || !value?.artwork.isNullOrBlank()) artwork = value?.copy(bounds = Rect.Zero)
        if (publishToParent) parentPublisher(value)
    } }
    // A translated header can draw outside its layout even after it has scrolled
    // away. Clip inside the system insets so no menu/focus chrome remains in the status bar.
    Box(Modifier.fillMaxSize().background(if (overlay) Color(0xFF090B10) else Color.Transparent).safeDrawingPadding().clipToBounds().onGloballyPositioned {
        viewportTop = it.positionInWindow().y
        viewportBounds = it.boundsInWindow()
    }) {
        if (overlay) {
            // Match Previous Home: one prepared backdrop behind the hero and
            // activity rows, independent of the recycled feed's composition.
            if (backdropBehindRows) key(sceneIdentity) {
                DiscoveryBackdropArtwork(artwork?.artwork, reduceMotion, firstRevealMillis = 140, onFailure = { url ->
                    if (clearFailedArtwork) { failedArtwork = url; artwork = null }
                })
            }
            CompositionLocalProvider(LocalHeroNavigationInset provides inset,
                LocalDiscoveryHeaderScroll provides if (!phone) publishHeaderScroll else null,
                LocalDiscoverySceneArtwork provides backdropBehindRows,
                LocalDiscoverySceneBounds provides viewportBounds,
                LocalPublishMobileGlassSource provides publish) { content() }
            if (!phone) {
                Box(Modifier.fillMaxWidth().graphicsLayer {
                    translationY = -headerScroll.coerceAtMost(with(density) { inset.toPx() })
                }.onSizeChanged { inset = with(density) { it.height.toDp() } }) { header() }
            } else CompositionLocalProvider(LocalMobileGlassArtwork provides artwork?.artwork,
                LocalMobileGlassBounds provides (if (backdropBehindRows) viewportBounds else Rect.Zero),
                LocalMobileGlassMovingBounds provides if (backdropBehindRows) null else movingBounds,
                LocalMobileGlassFit provides (!backdropBehindRows && artwork?.fit == true),
                LocalMobileGlassTopAligned provides (!backdropBehindRows && artwork?.topAligned == true),
                LocalMobileGlassFillWidth provides (!backdropBehindRows && artwork?.fillWidth == true)) {
                Box(Modifier.fillMaxWidth().drawBehind {
                    val bounds = movingBounds()
                    if (!backdropBehindRows && !bounds.isEmpty && bounds.bottom <= viewportTop + inset.toPx()) {
                        drawRect(Color(0xFF090B10))
                    }
                }.onSizeChanged { inset = with(density) { it.height.toDp() } }) { header() }
            }
        } else Column(Modifier.fillMaxSize()) {
            header()
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}
