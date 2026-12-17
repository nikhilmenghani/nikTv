package com.nikhil.niktv.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.*

internal enum class DiscoveryLibraryDestination { LIVE_TV, MY_LIST, PROVIDERS }

internal class LibraryBodyEntry {
    var requester: FocusRequester? = null
    var navigationSequence = 0
}
internal val LocalLibraryBodyEntry = staticCompositionLocalOf<LibraryBodyEntry?> { null }

/** Register an explicit content entry instead of relying on geometric focus search under the header. */
@Composable
internal fun RegisterLibraryBodyEntry(requester: FocusRequester) {
    val owner = LocalLibraryBodyEntry.current
    DisposableEffect(owner, requester) {
        owner?.requester = requester
        onDispose { if (owner?.requester === requester) owner?.requester = null }
    }
}

internal class DiscoveryLibraryOptions(val live: Boolean)
internal val LocalDiscoveryLibraryOptions = staticCompositionLocalOf<DiscoveryLibraryOptions?> { null }
internal val LocalLibraryArtworkCache = staticCompositionLocalOf<DiscoveryCache?> { null }

/** Reuse the catalogue/queue owners; only navigation chrome belongs to discovery. */
@Composable
internal fun DiscoveryLibraryScreen(state: NikTvState, destination: DiscoveryLibraryDestination,
    back: () -> Unit, select: (DashboardSurface) -> Unit, navigate: (String) -> Unit,
    presentation: DiscoveryCard? = null, focusNavigationOnEntry: Boolean = true,
    atTabRoot: Boolean = true, content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val artworkCache = remember(context) { DiscoveryCache(java.io.File(context.cacheDir, "discovery_preview")) }
    val tv = context.isTvLikeDevice(configuration)
    val phone = usesDiscoveryPhoneLayout(configuration, tv)
    val trialCollection = state.discoveryExperiment && state.discoverySurface != null && state.modernTmdbSection != null
    // Providers and genres are children of a browse tab, never tabs of their own.
    val collection = destination == DiscoveryLibraryDestination.PROVIDERS || trialCollection
    val navigationSurface = if (collection) state.discoverySurface ?: DashboardSurface.HOME else DashboardSurface.HOME
    val navigationLibrary = destination.takeUnless { collection }
    var glassSource by remember(destination, state.savedProfile?.cacheKey()) { mutableStateOf<MobileGlassSource?>(null) }
    val publishGlass: (MobileGlassSource?) -> Unit = remember(destination, state.savedProfile?.cacheKey()) { { glassSource = it } }
    val tab = remember(destination) { FocusRequester() }
    val body = remember(destination) { FocusRequester() }
    val bodyEntry = remember(destination) { LibraryBodyEntry() }
    val phoneTab = LocalDiscoveryPhoneTabFocus.current[when (destination) {
        DiscoveryLibraryDestination.LIVE_TV -> DiscoveryPhoneDestination.LIVE
        DiscoveryLibraryDestination.MY_LIST -> DiscoveryPhoneDestination.LIBRARY
        DiscoveryLibraryDestination.PROVIDERS -> DiscoveryPhoneDestination.HOME
    }]
    val libraryLabel = when (destination) {
        DiscoveryLibraryDestination.LIVE_TV -> "Live TV"
        DiscoveryLibraryDestination.MY_LIST -> "My List"
        DiscoveryLibraryDestination.PROVIDERS -> null
    }
    val navigateFromLibrary: (String) -> Unit = { label ->
        if (!atTabRoot || trialCollection || state.modernIptvCategory != null || label != libraryLabel) navigate(label)
    }
    val options = remember(destination) { DiscoveryLibraryOptions(destination == DiscoveryLibraryDestination.LIVE_TV) }
    var menu by remember(destination) { mutableStateOf(false) }
    val remote = tv || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val sharedHeader = LocalSharedDiscoveryHeader.current.takeUnless { collection }
    // Closing Search explicitly marks its surviving icon as the return origin.
    // Preserve that intent when the library reattaches; historical tab names
    // must still never stand in for actual focus ownership on normal entry.
    val entryTarget = if (!phone && sharedHeader?.focusedTab == "Search") sharedHeader.searchRequester else phoneTab ?: tab
    var entryObservedFocus by remember(destination) { mutableStateOf(false) }
    // The shared menu can already own focus when it moves from Live TV to My List.
    // Observe the attached group before an entry effect can reclaim the selected tab.
    Box(Modifier.fillMaxSize().background(Color(0xFF090B10))
        .onFocusEvent { if (it.hasFocus) entryObservedFocus = true }
        .onPreviewKeyEvent {
            // Automatic focus on window attach is not a deliberate move during loading.
            if (collection && it.type == KeyEventType.KeyDown) bodyEntry.navigationSequence++
            false
        }
        .initialFocusEntry(entryTarget,
            enabled = atTabRoot && focusNavigationOnEntry && remote && !trialCollection && !state.searchOpen &&
                state.modernIptvCategory == null,
            entryHandled = entryObservedFocus, alreadyEntered = { entryObservedFocus })) {
    if (destination == DiscoveryLibraryDestination.LIVE_TV) DiscoveryBackdrop(presentation, android.provider.Settings.Global.getFloat(LocalContext.current.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f)
    CompositionLocalProvider(LocalDiscoveryExperiment provides (LocalDiscoveryExperiment.current || trialCollection),
        LocalLibraryArtworkCache provides artworkCache, LocalLibraryBodyEntry provides bodyEntry,
        LocalLibraryTab provides tab, LocalDiscoveryLibraryOptions provides options, LocalMobileGlassArtwork provides glassSource?.artwork,
        LocalMobileGlassBounds provides (glassSource?.bounds ?: androidx.compose.ui.geometry.Rect.Zero),
        LocalMobileGlassFit provides (glassSource?.fit ?: false), LocalMobileGlassTopAligned provides (glassSource?.topAligned ?: false),
        LocalMobileGlassFillWidth provides (glassSource?.fillWidth ?: false), LocalPublishMobileGlassSource provides publishGlass) {
    val artworkHero = !state.offlineDownloadsOpen && !state.settingsOpen && !trialCollection && destination == DiscoveryLibraryDestination.MY_LIST &&
        hasLibraryFavoriteHero(state.favorites, state.session?.profile?.cacheKey() ?: state.savedProfile?.cacheKey().orEmpty())
    DiscoveryArtworkShell(artworkHero, phone, backdropBehindRows = artworkHero && !phone,
        clearFailedArtwork = true, header = {
        if (phone) DiscoveryPhoneNavigation(navigationSurface, tab, body, back, select, navigateFromLibrary,
            menu, { menu = it }, library = navigationLibrary, profile = state.savedProfile?.displayName.orEmpty())
        else DiscoveryTopNavigation(navigationSurface, state.savedProfile?.displayName.orEmpty(), tab, body,
            back, select, navigateFromLibrary, {}, menu, { menu = it }, null,
            library = navigationLibrary, shareAcrossTabs = !collection)
    }, content = {
        Box(Modifier.fillMaxSize().focusRequester(body).focusProperties {
            onEnter = {
                // Arrow entry from the menu uses the registered media cursor.
                // An explicit request (popup opener, search or a remembered tile)
                // already names its destination and must never be redirected.
                if (requestedFocusDirection != FocusDirection.Enter) bodyEntry.requester?.requestFocus()
            }
        }.focusGroup()) { content() }
    })
    }
    }
}

/** Keep secondary overlays and detail routes out of the library navigation shell. */
internal fun discoveryLibraryDestination(home: Boolean, type: CatalogType,
    favorites: Boolean, overlay: Boolean, detail: Boolean,
    discoveryPageVisible: Boolean = false): DiscoveryLibraryDestination? = when {
    overlay || detail || discoveryPageVisible -> null
    favorites -> DiscoveryLibraryDestination.MY_LIST
    !home && type == CatalogType.LIVE_TV -> DiscoveryLibraryDestination.LIVE_TV
    else -> null
}

/** Live TV keeps its category browser; My List shares Home's hero and media rails. */
internal fun useEstablishedLibraryBrowser(destination: DiscoveryLibraryDestination?, phone: Boolean): Boolean =
    destination == DiscoveryLibraryDestination.LIVE_TV
