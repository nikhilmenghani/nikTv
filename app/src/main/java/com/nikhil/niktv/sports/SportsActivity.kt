package com.nikhil.niktv.sports

import com.nikhil.niktv.ui.findActivity
import com.nikhil.niktv.torrent.openTorrents
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.nikhil.niktv.data.UserSyncStore
import androidx.compose.material3.MaterialTheme
import com.nikhil.niktv.ui.NikColors
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalView
import com.nikhil.niktv.discovery.LocalPortalFocusReturn
import com.nikhil.niktv.discovery.PortalFocusReturn

private const val EXTRA_FOCUS_PORTAL = "niktv.focus_opened_portal"

open class SportsActivity : ComponentActivity(), com.nikhil.niktv.ui.PlayerPictureInPictureHost {
    protected open val isPlayfyPortal: Boolean = false
    protected open val isFlixQuestLivePortal: Boolean = false
    private var playerActive = false
    override var pipModeListener: ((Boolean) -> Unit)? = null
    private val pipSupported: Boolean get() = android.os.Build.VERSION.SDK_INT >= 26 &&
        packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
        !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    private fun pipParams() = if (android.os.Build.VERSION.SDK_INT >= 26) android.app.PictureInPictureParams.Builder()
        .setAspectRatio(android.util.Rational(16, 9)).apply {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                setAutoEnterEnabled(playerActive)
                setSeamlessResizeEnabled(true)
            }
        }.build() else null

    override fun setPlayerActiveForPip(active: Boolean) {
        playerActive = active
        if (pipSupported) pipParams()?.let(::setPictureInPictureParams)
    }

    override fun enterPlayerPictureInPicture(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 26 || !pipSupported || !playerActive) return false
        return pipParams()?.let { runCatching { enterPictureInPictureMode(it) }.getOrDefault(false) } ?: false
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (android.os.Build.VERSION.SDK_INT in 26 until 31 && playerActive) enterPlayerPictureInPicture()
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, config: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(inPip, config)
        pipModeListener?.invoke(inPip)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // IPTV portals replace content in place; Sports must use the same direct handoff.
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        enableEdgeToEdge()
        val users = UserSyncStore.get(applicationContext)
        val owner = users.selectedScope.value
        if (owner != null) lifecycleScope.launch {
            users.selectedScope.collect { if (it != owner) finish() }
        }
        showSportsContent()
    }

    override fun finish() {
        super.finish()
        if (android.os.Build.VERSION.SDK_INT < 34) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun openMainPortal(key: String, restoreFocus: Boolean = false) {
        startActivity(Intent(this, com.nikhil.niktv.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(com.nikhil.niktv.discovery.PortalNavigationRequests.EXTRA_PORTAL, key)
            .putExtra(com.nikhil.niktv.discovery.PortalNavigationRequests.EXTRA_RESTORE_FOCUS, restoreFocus),
            android.app.ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
        finish()
    }

    override fun onStart() {
        super.onStart()
        if (isFlixQuestLivePortal) FlixQuestLiveBrowserHost.activity = java.lang.ref.WeakReference(this)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStop() {
        if (FlixQuestLiveBrowserHost.activity.get() === this) FlixQuestLiveBrowserHost.activity.clear()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }

    protected open fun showSportsContent() {
        val focusOpenedPortal = intent.getBooleanExtra(EXTRA_FOCUS_PORTAL, false)
        intent.removeExtra(EXTRA_FOCUS_PORTAL)
        setContent { MaterialTheme(colorScheme = NikColors) {
            val portalFocus = remember { PortalFocusReturn() }
            val portalId = if (isFlixQuestLivePortal) "flixquest_live" else "sports"
            var selectedSourceName by rememberSaveable { mutableStateOf(if (isFlixQuestLivePortal) SportsCatalogueSource.FLIXQUEST_LIVE.name else if (isPlayfyPortal) SportsCatalogueSource.PLAYFY.name else SportsCatalogueSource.CRICFY.name) }
            var pendingSourceFocus by remember { mutableStateOf(false) }
            val sourceFocus = remember { SportsCatalogueSource.entries.associateWith { androidx.compose.ui.focus.FocusRequester() } }
            val view = LocalView.current
            val store = androidx.compose.runtime.remember { com.nikhil.niktv.data.ProfileStore(applicationContext) }
            val loadedPortals: List<com.nikhil.niktv.model.PortalProfile>? = store.profiles.collectAsStateWithLifecycle(initialValue = null).value
            val users = androidx.compose.runtime.remember { UserSyncStore.get(applicationContext) }
            val viewerScope = users.selectedScope.collectAsStateWithLifecycle().value
            val loadedHiddenPortals: Set<String>? = androidx.compose.runtime.remember(viewerScope) {
                com.nikhil.niktv.data.ProfilePortalAccess.observe(applicationContext, viewerScope)
            }.collectAsStateWithLifecycle(initialValue = null).value
            val hiddenPortals = loadedHiddenPortals ?: setOf(com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS, com.nikhil.niktv.data.ProfilePortalAccess.FLIXQUEST_LIVE)
            val viewers = users.profiles.collectAsStateWithLifecycle(initialValue = emptyList()).value
            val viewer = viewers.firstOrNull { it.id == viewerScope?.profileId }
            val actions = loadedPortals.orEmpty().filter { com.nikhil.niktv.data.ProfilePortalAccess.key(it) !in hiddenPortals }.map { portal -> com.nikhil.niktv.discovery.DirectPortalAction(portal.displayName,
                if (portal.portalType == com.nikhil.niktv.model.PortalType.STALKER) androidx.compose.material.icons.Icons.Default.Tv else androidx.compose.material.icons.Icons.Default.Key,
                id = portal.cacheKey(), open = {
                    openMainPortal(portal.cacheKey(), restoreFocus = !view.isInTouchMode)
                }) } + listOfNotNull(
                flixQuestLivePortalAction(this, hiddenPortals, lifecycleScope, selected = isFlixQuestLivePortal),
                com.nikhil.niktv.discovery.DirectPortalAction("Sports", androidx.compose.material.icons.Icons.Default.SportsCricket,
                    selected = !isFlixQuestLivePortal, id = "sports", opensNewWindow = true, open = { if (isFlixQuestLivePortal) lifecycleScope.launch { viewerScope?.let { users.rememberDestination(it, com.nikhil.niktv.data.ViewerDestination(com.nikhil.niktv.data.ViewerDestinationKind.SPORTS)) }; openSports(); finish() } })
                    .takeIf { com.nikhil.niktv.data.ProfilePortalAccess.sportsAllowed(hiddenPortals) },
                com.nikhil.niktv.discovery.DirectPortalAction("Torrents", androidx.compose.material.icons.Icons.Default.Download,
                    id = "torrents", opensNewWindow = true, open = {
                        val restoreFocus = !view.isInTouchMode
                        lifecycleScope.launch {
                            viewerScope?.let { users.rememberDestination(it, com.nikhil.niktv.data.ViewerDestination(com.nikhil.niktv.data.ViewerDestinationKind.TORRENTS)) }
                            openTorrents(focusPortal = restoreFocus); finish()
                        }
                    }).takeIf { com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS !in hiddenPortals })
            val portalAccess = "sports"
            val availableSources = if (isFlixQuestLivePortal) listOf(SportsCatalogueSource.FLIXQUEST_LIVE).filter { com.nikhil.niktv.data.ProfilePortalAccess.FLIXQUEST_LIVE !in hiddenPortals } else availableSportsSources(hiddenPortals)
            val selectedSource = availableSources.firstOrNull { it.name == selectedSourceName } ?: availableSources.firstOrNull()
            if (loadedHiddenPortals != null && selectedSource == null) {
                androidx.compose.runtime.LaunchedEffect(viewerScope) {
                    openMainPortal(com.nikhil.niktv.discovery.PortalNavigationRequests.PROFILE_CHOOSER)
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(com.nikhil.niktv.discovery.LocalDirectPortalActions provides actions,
                LocalPortalFocusReturn provides portalFocus,
                LocalSportsHub provides selectedSource?.let { selected -> SportsHubSelection(availableSources, selected, select = {
                    pendingSourceFocus = !view.isInTouchMode; selectedSourceName = it.name
                    val chosen = it
                    lifecycleScope.launch { viewerScope?.let { owner -> users.rememberDestination(owner,
                        com.nikhil.niktv.data.ViewerDestination(if (chosen == SportsCatalogueSource.PLAYFY)
                            com.nikhil.niktv.data.ViewerDestinationKind.PLAYFY else com.nikhil.niktv.data.ViewerDestinationKind.SPORTS)) } }
                }, focus = sourceFocus, pendingFocus = pendingSourceFocus, focused = { pendingSourceFocus = false }) },
                com.nikhil.niktv.ui.LocalSelectedUserProfile provides viewer,
                com.nikhil.niktv.ui.LocalOpenUserProfiles provides {
                    openMainPortal(com.nikhil.niktv.discovery.PortalNavigationRequests.PROFILE_CHOOSER)
                }) {
            androidx.compose.material3.Surface(color = NikColors.background, contentColor = NikColors.onBackground) {
                com.nikhil.niktv.ui.LanPlaybackHost(com.nikhil.niktv.data.LanPlaybackSessions.get(applicationContext)) {
                    if (selectedSource != null && loadedHiddenPortals != null && (!focusOpenedPortal || loadedPortals != null)) {
                        val portalEntry = if (focusOpenedPortal && actions.size > 1 && com.nikhil.niktv.data.ProfilePortalAccess.sportsAllowed(hiddenPortals))
                            portalFocus.requester(portalId) else null
                        SportsScreen(onClose = ::finish, source = selectedSource,
                            portalEntryFocus = portalEntry)
                    }
                }
            }
            }
        } }
    }
}

internal fun Context.openSports(focusPortal: Boolean = false) {
    val intent = Intent(this, SportsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra(EXTRA_FOCUS_PORTAL, focusPortal)
    if (findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent, android.app.ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
}

internal fun Context.openPlayfy(focusPortal: Boolean = false) {
    val intent = Intent(this, PlayfyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra(EXTRA_FOCUS_PORTAL, focusPortal)
    if (findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent, android.app.ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle())
}
