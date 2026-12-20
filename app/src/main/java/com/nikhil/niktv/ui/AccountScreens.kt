package com.nikhil.niktv.ui

import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.sports.openSports
import com.nikhil.niktv.sports.openPlayfy
import com.nikhil.niktv.torrent.openTorrents
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nikhil.niktv.update.AppUpdates
import com.nikhil.niktv.data.managedUpdateEnforcement
import com.nikhil.niktv.update.isIsolatedUpdateRegression
import com.nikhil.niktv.update.automaticUpdateChecks
import com.nikhil.niktv.data.AccountSyncManager
import com.nikhil.niktv.data.AccountSyncState
import com.nikhil.niktv.data.UserProfile
import com.nikhil.niktv.data.UserProfileType
import com.nikhil.niktv.data.UserSyncStore
import com.nikhil.niktv.data.ProfileStore
import com.nikhil.niktv.data.ProfilePin
import com.nikhil.niktv.data.ProfilePortalAccess
import com.nikhil.niktv.data.ProfilePortalChoice
import com.nikhil.niktv.data.ProfileBrowsePreferences
import com.nikhil.niktv.data.ViewerLayout
import com.nikhil.niktv.data.ProfileSetupStore
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.PortalProfile
import com.nikhil.niktv.R
import com.nikhil.niktv.discovery.PortalNavigationRequests
import com.nikhil.niktv.discovery.MediaShortcutPrompt
import com.nikhil.niktv.discovery.ShortcutAction
import com.nikhil.niktv.discovery.LocalPortalFocusReturn
import com.nikhil.niktv.discovery.PortalFocusReturn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import com.nikhil.niktv.data.ViewerDestinationKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONObject

internal val LocalOpenAccountScreen = staticCompositionLocalOf<() -> Unit> { {}
 }
internal val LocalOpenUserProfiles = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalCloseAccountSettings = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalSelectedUserProfile = staticCompositionLocalOf<UserProfile?> { null }
internal val LocalCloseProfileDownloads = staticCompositionLocalOf<(() -> Unit)?> { null }
internal val LocalOpenConfiguredViewer = staticCompositionLocalOf<((UserProfile) -> Unit)?> { null }

/** Account authentication precedes both the people chooser and every content destination. */
@Composable
internal fun AccountProfileGate(vm: NikTvViewModel, content: @Composable (Boolean) -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { AccountSyncManager.get(context) }
    val store = remember(context) { UserSyncStore.get(context) }
    val account by manager.state.collectAsStateWithLifecycle()
    val profiles by store.profiles.collectAsStateWithLifecycle(emptyList())
    val configuredEnabledIds by store.enabledProfiles.collectAsStateWithLifecycle(emptySet())
    val enabledIds = profileChooserIds(profiles, configuredEnabledIds)
    val enabledProfiles = profiles.filter { it.id in enabledIds }
    // Startup restoration can finish before STARTED. Keep this lightweight gate
    // observable whenever composed, so a validated viewer never falls back to the chooser.
    val selectedScope by store.selectedScope.collectAsState()
    val pendingCount by store.pendingChanges.collectAsStateWithLifecycle(0)
    val appState by vm.state.collectAsStateWithLifecycle()
    val pendingUpdate by AppUpdates.pendingUpdate.collectAsStateWithLifecycle()
    val updateDownload by AppUpdates.downloadState.collectAsStateWithLifecycle()
    val deviceEnforcement by AppUpdates.updateEnforcementEnabled.collectAsStateWithLifecycle()
    val deviceAutoCheck by AppUpdates.startupUpdateCheckEnabled.collectAsStateWithLifecycle()
    val managedEnforcement = if (isIsolatedUpdateRegression(BuildConfig.APPLICATION_ID)) null
        else managedUpdateEnforcement(enabledProfiles, deviceEnforcement)
    val enforceUpdates = managedEnforcement ?: deviceEnforcement
    val autoCheckEnabled = deviceAutoCheck || managedEnforcement == true
    val availableUpdate = pendingUpdate ?: updateDownload.updateInfoOrNull()
    val updateKnown = availableUpdate != null
    val playing = appState.nowPlaying != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Profiles may finish loading after startup. Keep track of the check
    // independently so a newly resolved policy can gate an in-flight check.
    var checkingUpdate by remember(autoCheckEnabled) { mutableStateOf(autoCheckEnabled && !updateKnown && !playing) }
    LaunchedEffect(lifecycle, autoCheckEnabled, playing, updateKnown) {
        if (!autoCheckEnabled || playing || updateKnown) {
            checkingUpdate = false
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            automaticUpdateChecks(
                check = { AppUpdates.check() },
                available = { AppUpdates.notifyAvailable(context, it) },
                attemptFinished = { checkingUpdate = false },
                failed = { android.util.Log.w("AppUpdates", "Foreground update check failed; retrying in one minute", it) },
            )
        }
    }
    val requestedPortal by PortalNavigationRequests.pending.collectAsStateWithLifecycle()
    var portalEntryFocus by remember { mutableStateOf<Pair<UserScope, PortalFocusReturn>?>(null) }
    fun preparePortalFocus(owner: UserScope, request: PortalNavigationRequests.Request) {
        portalEntryFocus = if (request.restoreFocus) owner to PortalFocusReturn().apply { clicked(request.key) } else null
    }
    val scope = rememberCoroutineScope()
    val launchBranding = LocalLaunchBrandingProgress.current
    val legacyStore = remember(context) { ProfileStore(context) }
    var hasLegacy by remember { mutableStateOf(false) }
    var launchComplete by remember { mutableStateOf(false) }
    var showAccount by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var settingsEntered by remember { mutableStateOf(false) }
    var selectedUser by remember { mutableStateOf<String?>(null) }
    var choosingProfile by remember { mutableStateOf(false) }
    var restoredAccount by remember { mutableStateOf<String?>(null) }
    var restoringViewer by remember { mutableStateOf(true) }
    var useCachedProfiles by remember { mutableStateOf(false) }
    var profileDownloads by remember { mutableStateOf(false) }
    var profileError by remember { mutableStateOf<String?>(null) }
    var mappingProfile by remember { mutableStateOf<UserProfile?>(null) }
    var pendingProfilePin by remember { mutableStateOf<ProfilePinRequest?>(null) }
    var shortcutChoice by remember { mutableStateOf<MediaShortcutPrompt?>(null) }
    LaunchedEffect(requestedPortal, account.accountId, shortcutChoice) {
        // A new launcher intent supersedes an unanswered menu.
        shortcutChoice?.let {
            if (it.target !== requestedPortal?.shortcut || it.target.owner.accountId != account.accountId)
                it.result.complete(null)
        }
    }
    var settingProfilePin by remember { mutableStateOf<UserProfile?>(null) }
    var viewerSetup by remember { mutableStateOf<UserProfile?>(null) }
    var openingConfiguredViewer by remember { mutableStateOf<UserProfile?>(null) }
    var configuredViewerError by remember { mutableStateOf(false) }
    var configuredViewerJob by remember { mutableStateOf<Job?>(null) }
    suspend fun authorizeProfile(profile: UserProfile, deleting: Boolean = false, changingPin: Boolean = false): Boolean {
        val accountId = store.selectedAccount.value ?: return false
        if (!deleting && !changingPin && profile.pinVerifier != null && com.nikhil.niktv.data.ProfilePin.remembered(context, accountId, profile)) return true
        val request = ProfilePinRequest(profile, deleting, allowOffline = !deleting && !changingPin) {
            manager.profileForPasswordCheck(accountId, profile.id)
        }
        pendingProfilePin?.result?.complete(false)
        pendingProfilePin = request
        return try {
            val accepted = request.result.await()
            val current = store.profiles.first().firstOrNull { it.id == profile.id }
            val valid = accepted && store.selectedAccount.value == accountId && current?.pinVerifier == request.authorizedVerifier && current != null
            if (valid && !deleting) {
                val authorized = request.newPinVerifier?.let { store.setProfilePin(profile.id, it, onlyIfUnset = true, adminPinValue = request.newPinValue) } ?: requireNotNull(current)
                if (authorized.pinVerifier != null) com.nikhil.niktv.data.ProfilePin.remember(context, accountId, authorized)
                if (request.newPinVerifier != null) manager.requestProfileSync(accountId)
                if (changingPin && request.newPinVerifier == null) settingProfilePin = authorized
            }
            valid
        } finally { if (pendingProfilePin === request) pendingProfilePin = null }
    }
    LaunchedEffect(pendingProfilePin, profiles) {
        pendingProfilePin?.let { request ->
            profiles.firstOrNull { it.id == request.profile.id }?.let(request::refresh)
                ?: request.result.complete(false)
        }
    }
    suspend fun profileAction(message: String, action: suspend () -> Unit) {
        profileError = null
        try { action() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { profileError = message }
    }
    fun openAccount() { profileDownloads = false; showAccount = true; showSettings = false }
    fun openProfiles() {
        profileDownloads = false
        useCachedProfiles = account.initialized
        choosingProfile = true
        profileError = null
        showAccount = false
        showSettings = false
    }
    suspend fun activateViewerPortal(owner: UserScope, portal: PortalProfile, waitForHome: Boolean = false) {
        if (store.selectedScope.value != owner) throw CancellationException("Viewer changed")
        val current = vm.state.value
        val portalKey = portal.cacheKey()
        if (!current.loading && current.session?.profile?.cacheKey() == portalKey &&
            current.savedProfile?.cacheKey() == portalKey) {
            store.rememberDestination(owner, com.nikhil.niktv.data.ViewerDestination(ViewerDestinationKind.PORTAL, portal.cacheKey()))
            return
        }
        vm.switchProfile(portal)
        // Let the activation clear a previous error before observing its result.
        yield()
        kotlinx.coroutines.withTimeout(95_000L) {
            vm.state.first { store.selectedScope.value != owner ||
                it.isViewerPortalReady(portalKey, waitForHome) || (!it.loading && it.error != null) }
        }
        if (store.selectedScope.value != owner) throw CancellationException("Viewer changed")
        if (!vm.state.value.isViewerPortalReady(portalKey, waitForHome))
            throw IllegalStateException(vm.state.value.error ?: "Could not open ${portal.displayName}.")
    }
    suspend fun openViewer(profileId: String, offlineOnly: Boolean = false, atLaunch: Boolean = false,
        afterSetup: Boolean = false, shortcutRequest: PortalNavigationRequests.Request? = null) {
        require(profileId in store.enabledProfileIds(requireNotNull(store.selectedAccount.value))) { "Ask the administrator to enable this profile on this device." }
        val targetProfile = store.profiles.first().first { it.id == profileId }
        if (!afterSetup && !authorizeProfile(targetProfile)) { choosingProfile = true; return }
        val owner = UserScope(requireNotNull(store.selectedAccount.value), profileId)
        val shortcut = shortcutRequest?.shortcut?.let { target ->
            require(target.owner == owner)
            if (PortalNavigationRequests.pending.value !== shortcutRequest) return
            if (target.action != ShortcutAction.ASK && target.action in target.options(
                    adding = false, movieBox = com.nikhil.niktv.data.movieBoxSigningKey().isNotBlank())) return@let target
            // Ask before switching profiles or starting any portal requests.
            val prompt = MediaShortcutPrompt(target)
            shortcutChoice = prompt
            val choice = try { prompt.result.await() } finally { shortcutChoice = null }
            if (choice == null || PortalNavigationRequests.pending.value !== shortcutRequest ||
                store.selectedAccount.value != owner.accountId) return
            choice
        }
        com.nikhil.niktv.data.UserProfilePreferences.warm(context, owner)
        val current = vm.state.value
        val previousOwner = store.selectedScope.value
        store.selectProfile(profileId)
        // Let the ViewModel dispose the previous viewer before starting portal work.
        yield()
        profileDownloads = offlineOnly
        if (offlineOnly) {
            vm.openProfileDownloads()
            selectedUser = profileId
            choosingProfile = false
            return
        }
        val destination = store.rememberedDestination(owner)
        val portals = legacyStore.scoped(owner).profiles.first().filter {
            ProfilePortalChoice(it, saved = true).ready && ProfilePortalAccess.allowed(context, it, owner)
        }
        if (store.selectedScope.value != owner) return
        suspend fun openPortal(portal: PortalProfile) {
            activateViewerPortal(owner, portal, waitForHome = atLaunch)
            if (atLaunch && launchBranding != null) snapshotFlow { launchBranding.value }.first { it >= 1f }
        }
        val portalHidden = ProfilePortalAccess.hidden(context, owner)
        if (shortcut != null) {
            if (PortalNavigationRequests.pending.value !== shortcutRequest) return
            val torrents = shortcut.portal == ProfilePortalAccess.TORRENTS
            val portal = portals.firstOrNull { ProfilePortalAccess.key(it) == shortcut.portal }
            val key = if (torrents) ProfilePortalAccess.TORRENTS else ProfilePortalAccess.key(requireNotNull(portal))
            require(key !in portalHidden && shortcut.type.title !in ProfilePortalAccess.blocked(portalHidden, key))
            if (previousOwner != owner || torrents) vm.resetPortalSession()
            else {
                if (current.nowPlaying != null) vm.closePlayer()
                vm.closeSettings()
            }
            // Wait for this viewer’s local history before choosing the episode.
            if (!torrents) activateViewerPortal(owner, requireNotNull(portal), waitForHome = true)
            if (PortalNavigationRequests.pending.value !== shortcutRequest || store.selectedScope.value != owner) return
            selectedUser = profileId
            choosingProfile = false
            showSettings = false
            if (torrents) context.openTorrents(shortcut = shortcut) else vm.openMediaShortcut(shortcut)
            return
        }
        val sportsDestination = when (destination?.kind) {
            ViewerDestinationKind.SPORTS -> ProfilePortalAccess.sportsAllowed(portalHidden)
            ViewerDestinationKind.PLAYFY -> ProfilePortalAccess.PLAYFY !in portalHidden
            ViewerDestinationKind.TORRENTS -> ProfilePortalAccess.TORRENTS !in portalHidden
            ViewerDestinationKind.FLIXQUEST_LIVE -> ProfilePortalAccess.FLIXQUEST_LIVE !in portalHidden
            else -> false
        }
        if (portals.isEmpty() && !sportsDestination) {
            check(!afterSetup) { "This profile has no available starting portal." }
            vm.resetPortalSession()
            viewerSetup = store.profiles.first().first { it.id == profileId }
            return
        }
        val staysOnPortal = afterSetup && previousOwner == owner && !current.loading && destination?.kind == ViewerDestinationKind.PORTAL &&
            destination.portalKey == current.session?.profile?.cacheKey() && portals.any { it.cacheKey() == destination.portalKey }
        if (staysOnPortal) {
            vm.closeSettings()
            vm.openHome()
        } else {
            vm.resetPortalSession()
        }
        // An explicit Sports -> IPTV handoff takes priority over the saved Sports destination.
        val requested = PortalNavigationRequests.pending.value?.takeUnless { afterSetup || it.shortcut != null || it.key == PortalNavigationRequests.PROFILE_CHOOSER }
        if (requested != null) {
            try {
                val portal = portals.firstOrNull { it.cacheKey() == requested.key }
                    ?: throw IllegalStateException("This portal is unavailable for this profile.")
                openPortal(portal)
                if (PortalNavigationRequests.pending.value === requested && store.selectedScope.value == owner) {
                    preparePortalFocus(owner, requested)
                }
            } finally { PortalNavigationRequests.pending.compareAndSet(requested, null) }
        } else when (destination?.kind) {
            ViewerDestinationKind.OFFLINE -> {
                // Older versions remembered Downloads as a portal destination. Resume
                // the retained content portal now that Downloads lives on the people screen.
                val previous = store.rememberedPortalKey(owner)
                    ?: legacyStore.scoped(owner).activeProfile.first()?.cacheKey()
                preferredViewerPortal(portals, previous)?.let { openPortal(it) }
            }
            ViewerDestinationKind.SPORTS -> if (sportsDestination)
                context.openSports()
                else portals.firstOrNull()?.let { openPortal(it) }
            ViewerDestinationKind.PLAYFY -> if (sportsDestination)
                context.openPlayfy()
                else portals.firstOrNull()?.let { openPortal(it) }
            ViewerDestinationKind.FLIXQUEST_LIVE -> if (sportsDestination)
                com.nikhil.niktv.sports.openFlixQuestLive(context)
                else portals.firstOrNull()?.let { openPortal(it) }
            ViewerDestinationKind.TORRENTS -> if (sportsDestination)
                context.openTorrents()
                else portals.firstOrNull()?.let { openPortal(it) }
            ViewerDestinationKind.PORTAL -> preferredViewerPortal(portals, destination.portalKey)?.let { openPortal(it) }
            null -> {
                // Upgrade an existing device's last portal only when it belongs to this viewer.
                val active = legacyStore.scoped(owner).activeProfile.first()
                preferredViewerPortal(portals, active?.cacheKey())?.let { openPortal(it) }
            }
        }
        if (store.selectedScope.value != owner) return
        selectedUser = profileId
        choosingProfile = false
    }
    fun openConfiguredViewer(profile: UserProfile) {
        if (configuredViewerJob?.isActive == true) return
        openingConfiguredViewer = profile
        configuredViewerError = false
        viewerSetup = null
        // This job belongs to the gate, so removing the editor or Settings leaves
        // a single visible route until the dashboard or retry screen is ready.
        configuredViewerJob = scope.launch {
            try {
                openViewer(profile.id, afterSetup = true)
                showSettings = false
                openingConfiguredViewer = null
            } catch (_: TimeoutCancellationException) {
                configuredViewerError = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                configuredViewerError = true
            }
        }
    }
    fun leaveConfiguredViewer(edit: Boolean) {
        val profile = openingConfiguredViewer
        configuredViewerJob?.cancel()
        vm.cancelPortalSwitch()
        openingConfiguredViewer = null
        openProfiles()
        viewerSetup = profile.takeIf { edit }
    }
    fun openRequestedSettings() {
        openProfiles()
        settingsEntered = false
        vm.openAccountSettings()
        showSettings = true
    }
    suspend fun restoreViewer(cached: AccountSyncState, atLaunch: Boolean) {
        val id = cached.accountId ?: return
        if (!cached.initialized || cached.reconnectRequired || restoredAccount == id) return
        restoringViewer = true
        try {
            val request = PortalNavigationRequests.pending.value
            if (request?.key == PortalNavigationRequests.SETTINGS && PortalNavigationRequests.pending.compareAndSet(request, null)) {
                openRequestedSettings()
            } else if (request?.key == PortalNavigationRequests.PROFILE_CHOOSER && PortalNavigationRequests.pending.compareAndSet(request, null)) {
                openProfiles()
            } else {
                if (request?.shortcut == null) store.rememberedProfileId(id)?.let { profileId ->
                    if (store.selectedAccount.value == id && profileId in store.enabledProfileIds(id)) {
                        profileAction("Could not restore this profile. Select a profile to continue.") {
                            openViewer(profileId, atLaunch = atLaunch)
                        }
                    }
                }
            }
            restoredAccount = id
        } finally { restoringViewer = false }
    }
    LaunchedEffect(manager) {
        val cached = manager.restoreCachedAccount()
        manager.requestLaunchSync()
        try { restoreViewer(cached, atLaunch = true) }
        finally {
            launchComplete = true
            restoringViewer = false
        }
        hasLegacy = legacyStore.hasLegacyViewingData()
    }
    LaunchedEffect(account.accountId) {
        if (launchComplete && restoredAccount != account.accountId) {
            selectedUser = null
            choosingProfile = false
            profileDownloads = false
            useCachedProfiles = false
            profileError = null
            mappingProfile = null
            pendingProfilePin?.result?.complete(false)
            settingProfilePin = null
            viewerSetup = null
            configuredViewerJob?.cancel()
            openingConfiguredViewer = null
        }
    }
    LaunchedEffect(launchComplete, account.accountId, account.initialized, account.reconnectRequired) {
        if (launchComplete) restoreViewer(account, atLaunch = false)
    }
    // MainActivity can resume behind Who's watching after Sports, so the gate
    // owns external navigation rather than waiting for its hidden content to run.
    LaunchedEffect(requestedPortal, launchComplete, restoringViewer, account.accountId, account.initialized,
        selectedUser, selectedScope, enabledIds, showAccount, account.reconnectRequired, useCachedProfiles,
        openingConfiguredViewer, viewerSetup) {
        val requested = requestedPortal ?: return@LaunchedEffect
        if (!launchComplete || restoringViewer || !account.initialized || openingConfiguredViewer != null || viewerSetup != null) return@LaunchedEffect
        if (requested.key == PortalNavigationRequests.SETTINGS) {
            if (PortalNavigationRequests.pending.compareAndSet(requested, null)) openRequestedSettings()
            return@LaunchedEffect
        }
        if (requested.key == PortalNavigationRequests.PROFILE_CHOOSER) {
            PortalNavigationRequests.pending.compareAndSet(requested, null)
            openProfiles()
            return@LaunchedEffect
        }
        if (showAccount || account.reconnectRequired && !useCachedProfiles) return@LaunchedEffect
        val shortcut = requested.shortcut
        if (shortcut != null) {
            restoringViewer = true
            scope.launch {
                try {
                    profileAction("Shortcut unavailable. Check the profile and portal access or add the shortcut again.") {
                        require(shortcut.owner.accountId == store.selectedAccount.value)
                        openViewer(shortcut.owner.profileId, shortcutRequest = requested)
                    }
                    if (profileError != null) choosingProfile = true
                } finally {
                    PortalNavigationRequests.pending.compareAndSet(requested, null)
                    restoringViewer = false
                }
            }
            return@LaunchedEffect
        }
        val viewer = selectedUser ?: return@LaunchedEffect
        val owner = selectedScope ?: return@LaunchedEffect
        if (owner.accountId != account.accountId || owner.profileId != viewer || viewer !in enabledIds) return@LaunchedEffect
        restoringViewer = true
        // Clearing a consumed request must not cancel the portal activation itself.
        scope.launch {
            try {
                profileAction("Could not open this portal. Select your profile to retry.") {
                    val portal = legacyStore.scoped(owner).profiles.first().firstOrNull {
                        it.cacheKey() == requested.key && com.nikhil.niktv.data.ProfilePortalAccess.allowed(context, it, owner)
                    } ?: throw IllegalStateException("This portal is unavailable for this profile.")
                    // A loaded viewer keeps their context; switching a portal does not select the person again.
                    activateViewerPortal(owner, portal)
                    if (store.selectedScope.value == owner) {
                        if (PortalNavigationRequests.pending.value === requested) preparePortalFocus(owner, requested)
                        choosingProfile = false
                        showAccount = false
                        showSettings = false
                        profileDownloads = false
                    }
                }
            } finally {
                PortalNavigationRequests.pending.compareAndSet(requested, null)
                restoringViewer = false
            }
        }
    }
    LaunchedEffect(selectedScope) {
        if (selectedUser != null && store.selectedScope.value?.profileId != selectedUser) selectedUser = null
        if (portalEntryFocus?.first != store.selectedScope.value) portalEntryFocus = null
    }
    LaunchedEffect(appState.settingsOpen, appState.profileEditorOpen) {
        if (showSettings && appState.settingsOpen) settingsEntered = true
        if (showSettings && settingsEntered && !appState.settingsOpen && !appState.profileEditorOpen && openingConfiguredViewer == null) {
            showSettings = false
            vm.resetPortalSession()
        }
    }
    // Profile names and enabled tiles load independently from selection. The live
    // selection has already been validated and is cleared when disabled/deleted.
    val activeOwner = selectedScope
    val defaultPortalFocus = remember(activeOwner) { PortalFocusReturn() }
    val portalFocus = portalEntryFocus?.takeIf { it.first == activeOwner }?.second ?: defaultPortalFocus
    val selectedViewerAvailable = activeOwner != null && activeOwner.profileId == selectedUser &&
        activeOwner.accountId == account.accountId && activeOwner.profileId in enabledIds
    CompositionLocalProvider(LocalOpenAccountScreen provides ::openAccount, LocalOpenUserProfiles provides ::openProfiles,
        LocalCloseProfileDownloads provides if (profileDownloads) ({ vm.closeOfflineDownloads(); openProfiles() }) else null,
        LocalCloseAccountSettings provides { showSettings = false },
        LocalOpenConfiguredViewer provides ::openConfiguredViewer, LocalPortalFocusReturn provides portalFocus,
        LocalViewingOwner provides activeOwner,
        LocalManagedUpdateEnforcement provides managedEnforcement,
        LocalSelectedUserProfile provides profiles.firstOrNull { it.id == selectedUser }) {
        MaterialTheme(colorScheme = NikColors) {
            Surface(Modifier.fillMaxSize()) {
                when {
                    !launchComplete -> NikTvLaunchBranding()
                    restoringViewer -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (shortcutChoice == null) CircularProgressIndicator()
                    }
                    openingConfiguredViewer != null -> {
                        val profile = requireNotNull(openingConfiguredViewer)
                        BackHandler { leaveConfiguredViewer(edit = false) }
                        if (configuredViewerError) ProfileOpenRecovery(profile.name,
                            retry = { openConfiguredViewer(profile) },
                            edit = { leaveConfiguredViewer(edit = true) },
                            back = { leaveConfiguredViewer(edit = false) })
                        else ProfileLoadingScreen(profile.name, if (appState.profileLoadProgress != null) appState.profileLoadMessage else "Opening dashboard…",
                            appState.profileLoadProgress ?: 0f)
                    }
                    viewerSetup != null -> {
                        val profile = requireNotNull(viewerSetup)
                        ProfileSetupEditor(profile, onDismiss = { viewerSetup = null; openProfiles() }, onSave = { draft ->
                            val saved = ProfileSetupStore.save(context, draft)
                            if (draft.canOpen) openConfiguredViewer(saved)
                            else { viewerSetup = null; openProfiles() }
                        }, onDelete = null, requirePortal = true, openAfterSave = true,
                            load = { ProfileSetupStore.load(context, profile) })
                    }
                    showSettings -> content(checkingUpdate)
                    showAccount || !account.initialized || (account.reconnectRequired && !useCachedProfiles) -> GitHubAccountScreen(
                        state = account,
                        onConnect = { token -> scope.launch {
                            manager.connect(token)
                            launchComplete = true
                            if (manager.state.value.initialized && !manager.state.value.reconnectRequired) openProfiles()
                        } },
                        onRetry = { manager.requestManualSync(); launchComplete = true },
                        onProfiles = ::openProfiles,
                        onSettings = {
                            settingsEntered = false
                            vm.resetPortalSession()
                            vm.openAccountSettings()
                            showSettings = true
                        },
                        onDisconnect = { scope.launch { vm.resetPortalSession(); manager.disconnect(); selectedUser = null } }
                    )
                    choosingProfile || !selectedViewerAvailable -> {
                        var showUpdate by remember { mutableStateOf(false) }
                        val chooserScope = rememberCoroutineScope()
                        var layoutOwner by remember(account.accountId) { mutableStateOf<UserScope?>(null) }
                        var openingLayout by remember { mutableStateOf(false) }
                        var openingKeyTime by remember { mutableStateOf<Long?>(null) }
                        AccountGateBackHandler(peopleVisible = true, choosingProfile = choosingProfile,
                            selectedViewerAvailable = selectedViewerAvailable, state = appState,
                            openPeople = ::openProfiles, resumeContent = { choosingProfile = false })
                        UserProfilesScreen(
                        profiles = enabledProfiles,
                        allProfiles = profiles,
                        state = if (!account.syncing && pendingCount > 0 && account.error == null)
                            account.copy(message = "Changes saved on this device") else account,
                        error = profileError,
                        onSelect = { profile -> scope.launch {
                            profileAction("Could not select this profile. Retry after reconnecting.") {
                                openViewer(profile.id)
                            }
                        } },
                        onQuickLayout = { profile, downTime ->
                            val accountId = store.selectedAccount.value
                            if (!openingLayout && accountId != null) {
                                openingLayout = true
                                openingKeyTime = downTime
                                chooserScope.launch {
                                    try {
                                        profileAction("Could not open layout options. Try again.") {
                                            if (authorizeProfile(profile) && accountId == store.selectedAccount.value &&
                                                profile.id in store.enabledProfileIds(accountId)) {
                                                layoutOwner = UserScope(accountId, profile.id)
                                            }
                                        }
                                    } finally { openingLayout = false }
                                }
                            }
                        },
                        onSaveSetup = { draft ->
                            check(profileConfigurationSaveAllowed(ProfileAdministration.allowed(account.accountId),
                                draft.profile.id.takeIf { draft.existing }, draft, store.profiles.first().mapTo(mutableSetOf()) { it.id })) {
                                "Admin access is required to create a profile."
                            }
                            val saved = ProfileSetupStore.save(context, draft)
                            if (!draft.existing) {
                                if (saved.pinVerifier != null) ProfilePin.remember(context, requireNotNull(draft.accountId), saved)
                                if (draft.canOpen) openConfiguredViewer(saved)
                            }
                        },
                        onDelete = { profile -> scope.launch { profileAction("Could not delete this profile. Retry from this screen.") {
                            check(ProfileAdministration.allowed(account.accountId)) { "Admin access is required to delete profiles." }
                            if (authorizeProfile(profile, deleting = true)) {
                                check(ProfileAdministration.allowed(account.accountId))
                                store.deleteProfile(profile.id)
                            }
                        } } },
                        onChangePin = { profile -> scope.launch {
                            profileAction("Could not change this profile's password. Retry from this screen.") {
                                authorizeProfile(profile, changingPin = true)
                            }
                        } },
                        onManagePortals = { mappingProfile = it },
                        onImportLegacy = if (hasLegacy) { profile -> scope.launch {
                            profileAction("Could not import device viewing data. Your existing data is preserved; retry from this screen.") {
                                val accountId = requireNotNull(account.accountId)
                                legacyStore.importLegacyToProfile(UserScope(accountId, profile.id))
                                hasLegacy = legacyStore.hasLegacyViewingData()
                            }
                        } } else null,
                        onAccount = ::openAccount,
                        onSettings = {
                            settingsEntered = false
                            vm.resetPortalSession()
                            vm.openAccountSettings()
                            showSettings = true
                        },
                        onSync = manager::requestManualSync,
                        selectedProfileId = selectedUser,
                        updateVersion = availableUpdate?.version,
                        onUpdate = { showUpdate = true },
                        onOfflineDownloads = { profile -> scope.launch {
                            profileAction("Could not open local downloads. Your files are preserved.") {
                                openViewer(profile.id, offlineOnly = true)
                            }
                        } }
                    )
                        layoutOwner?.let { owner ->
                            val profile = enabledProfiles.firstOrNull { it.id == owner.profileId }
                            if (profile == null) LaunchedEffect(owner) { layoutOwner = null }
                            else ProfileLayoutSheet(profile.name, owner, openingKeyTime, close = { layoutOwner = null }) { layout ->
                                layoutOwner = null
                                scope.launch {
                                    profileAction("Could not save the app layout. Try again.") {
                                        check(store.selectedAccount.value == owner.accountId &&
                                            owner.profileId in store.enabledProfileIds(owner.accountId))
                                        ProfileBrowsePreferences.setLayout(context, owner, layout)
                                    }
                                }
                            }
                        }
                        if (showUpdate && availableUpdate != null) {
                            Dialog(onDismissRequest = { showUpdate = false },
                                properties = DialogProperties(usePlatformDefaultWidth = false)) {
                                MandatoryNikTvUpdateScreen(false, availableUpdate, updateDownload, enforceUpdates,
                                    AppUpdates::setUpdateEnforcementEnabled, onLater = { showUpdate = false })
                            }
                        }
                    }
                    else -> {
                        AccountGateBackHandler(peopleVisible = false, choosingProfile = choosingProfile,
                            selectedViewerAvailable = true, state = appState,
                            openPeople = ::openProfiles, resumeContent = { choosingProfile = false })
                        content(checkingUpdate)
                    }
                }
            }
            mappingProfile?.let { profile ->
                account.accountId?.let { accountId -> PortalMappingsDialog(UserScope(accountId, profile.id), profile.name, store, legacyStore) { mappingProfile = null } }
            }
            pendingProfilePin?.let { ProfilePinPrompt(it) }
            shortcutChoice?.let { prompt ->
                prompt.Show {
                    // Only a user dismissal of the current launcher request should leave NikTV.
                    val request = PortalNavigationRequests.pending.value
                    if (request?.shortcut === prompt.target &&
                        PortalNavigationRequests.pending.compareAndSet(request, null)) {
                        context.findActivity()?.moveTaskToBack(true)
                    }
                }
            }
            settingProfilePin?.let { profile -> SetProfilePinPrompt(profile, { settingProfilePin = null }) { verifier, pinValue ->
                val updated = store.setProfilePin(profile.id, verifier, onlyIfUnset = profile.pinVerifier == null, adminPinValue = pinValue)
                store.selectedAccount.value?.let {
                    com.nikhil.niktv.data.ProfilePin.remember(context, it, updated)
                    manager.requestProfileSync(it)
                }
            } }
        }
    }
}

@Composable
private fun ProfileLayoutSheet(name: String, owner: UserScope, openingKeyTime: Long?, close: () -> Unit,
    choose: (ViewerLayout) -> Unit) {
    val context = LocalContext.current
    // Wait for the profile store to warm before attaching the selected focus target.
    val layout by remember(owner) { ProfileBrowsePreferences.observeLayout(context, owner) }
        .collectAsStateWithLifecycle(initialValue = null)
    val selected = layout ?: return
    val entry = remember { FocusRequester() }
    NikMenuSheet(true, close, title = "App layout · $name", initialFocus = entry,
        modifier = Modifier.onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            key.downTime == openingKeyTime && key.keyCode in setOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, android.view.KeyEvent.KEYCODE_MENU)
        }) {
        ViewerLayout.entries.forEach { option ->
            val current = option == selected
            NikDropdownMenuItem(text = { Text(option.label) }, selected = current,
                modifier = if (current) Modifier.focusRequester(entry) else Modifier,
                leadingIcon = { Icon(if (option == ViewerLayout.EASY) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList, null) },
                trailingIcon = { if (current) Icon(Icons.Default.Check, "Current layout") },
                onClick = { if (current) close() else choose(option) })
        }
    }
}

@Composable
private fun ProfileOpenRecovery(name: String, retry: () -> Unit, edit: () -> Unit, back: () -> Unit) {
    val retryFocus = remember { FocusRequester() }
    val remote = LocalContext.current.usesRemoteNavigation(LocalConfiguration.current) ||
        androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().initialFocusEntry(retryFocus, remote),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Could not open $name", style = MaterialTheme.typography.titleLarge)
            Text("Check the portal connection or choose another starting portal.", textAlign = TextAlign.Center)
            NikTvPrimaryActionButton(retry, Modifier.focusRequester(retryFocus)) { Text("Retry") }
            NikTvSecondaryActionButton(edit) { Text("Edit profile setup") }
            CopyErrorDiagnostics("Could not open the starting portal", "Profile setup")
            NikTvTextActionButton(back) { Text("Back to profiles") }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun GitHubAccountScreen(
    state: AccountSyncState,
    onConnect: (String) -> Unit,
    onRetry: () -> Unit,
    onProfiles: () -> Unit,
    onSettings: () -> Unit,
    onDisconnect: () -> Unit
) {
    // Deliberately blank: credentials are never prefilled or kept in saved UI state.
    var token by remember { mutableStateOf("") }
    var tokenEditKeyDown by remember { mutableStateOf(false) }
    var tokenEditing by remember { mutableStateOf(false) }
    var tokenSessionActive by remember { mutableStateOf(false) }
    var tokenWindowLost by remember { mutableStateOf(false) }
    LaunchedEffect(state.initialized, state.syncing, state.error) {
        if (state.initialized && !state.syncing && state.error == null) token = ""
    }
    val first = remember { FocusRequester() }
    val remote = LocalContext.current.usesRemoteNavigation(LocalConfiguration.current)
    val keyboard = LocalSoftwareKeyboardController.current
    val editScope = rememberCoroutineScope()
    fun activateTokenEditing() {
        tokenEditing = true
        tokenSessionActive = true
        editScope.launch { withFrameNanos { }; first.requestFocus(); keyboard?.show() }
    }
    var tokenImeSeen by remember { mutableStateOf(false) }
    val tokenImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun finishTokenEditing() {
        tokenSessionActive = false
        tokenWindowLost = false
        tokenEditing = false
        tokenEditKeyDown = false
        keyboard?.hide()
        editScope.launch { withFrameNanos { }; runCatching { first.requestFocus() } }
    }
    val tokenWindowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(tokenWindowFocused, tokenSessionActive) {
        if (tokenSessionActive && !tokenWindowFocused) tokenWindowLost = true
        else if (tokenSessionActive && tokenWindowLost) finishTokenEditing()
    }
    LaunchedEffect(tokenImeVisible, tokenEditing) {
        if (tokenImeVisible && tokenEditing) tokenImeSeen = true
        else if (!tokenImeVisible && tokenImeSeen) {
            tokenImeSeen = false
            finishTokenEditing()
        }
    }
    if (state.initialized && !state.reconnectRequired) BackHandler(onBack = onProfiles)
    Column(
        Modifier.fillMaxSize().initialFocusEntry(first, remote).background(Color(0xFF090909)).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("NikTV", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("GitHub account", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileChooserAction("Remote control", Icons.Default.SettingsRemote, LocalOpenLanPlayback.current, Modifier.weight(1f))
                ProfileChooserAction("Settings", Icons.Default.Settings, onSettings, Modifier.weight(1f))
            }
            Text(state.login?.let { "Connected as $it" } ?: "Connect your GitHub account to sync the people watching and their viewing data.")
            OutlinedTextField(
                value = token, onValueChange = { token = it },
                label = { Text(if (state.accountId == null) "GitHub token" else "Replacement GitHub token") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true, readOnly = !tokenEditing,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color(0xFF454B58),
                    focusedLabelColor = Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, showKeyboardOnFocus = false),
                keyboardActions = KeyboardActions(onDone = { finishTokenEditing() }),
                enabled = !state.syncing, modifier = Modifier.fillMaxWidth().focusRequester(first).focusProperties { canFocus = true }
                    .onFocusChanged { if (!it.isFocused) { tokenEditing = false; tokenEditKeyDown = false } }
                    .onPreInterceptKeyBeforeSoftKeyboard { event ->
                        if (tokenSessionActive && event.key == Key.Back) {
                            if (event.type == KeyEventType.KeyUp) finishTokenEditing()
                            true
                        } else false
                    }
                    .pointerInput(Unit) { awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (waitForUpOrCancellation(pass = PointerEventPass.Initial) != null) activateTokenEditing()
                    } }
                    .onPreviewKeyEvent { event ->
                        if (event.key in menuActivationKeys) {
                            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0)
                                tokenEditKeyDown = true
                            if (event.type == KeyEventType.KeyUp) {
                                if (tokenEditKeyDown) activateTokenEditing()
                                tokenEditKeyDown = false
                            }
                            true
                        } else false
                    }
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvPrimaryActionButton(onClick = { onConnect(token.trim()) },
                    enabled = token.isNotBlank() && !state.syncing, modifier = Modifier.weight(1f)) {
                    Text(if (state.accountId == null) "Connect" else "Replace token")
                }
                if (state.error != null || state.accountId != null) NikTvSecondaryActionButton(
                    onClick = { if (token.isNotBlank()) onConnect(token.trim()) else onRetry() },
                    enabled = !state.syncing, modifier = Modifier.weight(1f)) { Text("Retry sync") }
            }
            if (state.syncing) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Text(state.message.ifBlank { "Connecting and syncing…" })
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.error?.let { CopyErrorDiagnostics(it, "Account") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.initialized) NikTvPrimaryActionButton(onClick = onProfiles, modifier = Modifier.weight(1f)) {
                    Text(if (state.error == null && !state.reconnectRequired) "User profiles" else "Cached profiles")
                }
                if (state.accountId != null) NikTvSecondaryActionButton(onClick = { token = ""; onDisconnect() },
                    enabled = !state.syncing, modifier = Modifier.weight(1f)) { Text("Disconnect") }
            }
        }
    }
}

@Composable
internal fun UserProfilesScreen(
    profiles: List<UserProfile>, state: AccountSyncState, error: String?,
    onSelect: (UserProfile) -> Unit,
    onSave: ((UserProfile?, String, UserProfileType, Long, String) -> Unit)? = null,
    onDelete: (UserProfile) -> Unit, onAccount: () -> Unit, onSync: () -> Unit,
    onImportLegacy: ((UserProfile) -> Unit)? = null,
    onManagePortals: ((UserProfile) -> Unit)? = null,
    onChangePin: ((UserProfile) -> Unit)? = null,
    selectedProfileId: String? = null,
    onOfflineDownloads: ((UserProfile) -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    updateVersion: String? = null,
    onUpdate: (() -> Unit)? = null,
    onSaveSetup: (suspend (com.nikhil.niktv.data.ProfileSetupDraft) -> Unit)? = null,
    allProfiles: List<UserProfile> = profiles,
    onQuickLayout: ((UserProfile, Long?) -> Unit)? = null,
) {
    var adminPin by remember { mutableStateOf(false) }
    var adminCode by remember { mutableStateOf("") }
    val adminDigitFocus = remember { FocusRequester() }
    var adminError by remember { mutableStateOf<String?>(null) }
    var adminOpen by remember { mutableStateOf(false) }
    val adminContext = LocalContext.current
    val adminUsers = remember(adminContext) { UserSyncStore.get(adminContext) }
    val adminAccount by adminUsers.selectedAccount.collectAsStateWithLifecycle()
    val adminVerifier by remember(adminAccount) {
        adminAccount?.let(adminUsers::observeAdminVerifier) ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    var setupAdmin by remember { mutableStateOf(false) }
    var newAdminPin by remember { mutableStateOf("") }
    var confirmAdminPin by remember { mutableStateOf("") }
    var adminBusy by remember { mutableStateOf(false) }
    val adminCoroutine = rememberCoroutineScope()
    val adminLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(adminLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                ProfileAdministration.lock(); adminOpen = false; adminPin = false; setupAdmin = false
            }
        }
        adminLifecycle.addObserver(observer)
        onDispose { adminLifecycle.removeObserver(observer); ProfileAdministration.lock() }
    }
    if (adminOpen && ProfileAdministration.allowed(adminAccount)) {
        AdminProfilesScreen { ProfileAdministration.lock(); adminOpen = false }
        return
    }
    if (adminPin && !setupAdmin) ParentalPinDialog("Admin access", adminCode, { adminCode = it; adminError = null }, adminError,
        dismiss = { adminPin = false; adminCode = "" }, digitFocus = adminDigitFocus, autoConfirm = true,
        notice = if (adminVerifier == null) {
            if (BuildConfig.DEBUG) "First setup: enter 2564, then choose your separate Admin PIN."
            else "Set up the Admin PIN in NikTV Dev and sync it first."
        } else null, confirm = {
            if (!adminBusy) {
                adminBusy = true
                val capturedAccount = adminAccount
                val cachedVerifier = adminVerifier
                val code = adminCode
                adminCoroutine.launch {
                    try {
                        val verifier = cachedVerifier ?: AccountSyncManager.get(adminContext).adminVerifierForUnlock(requireNotNull(capturedAccount))
                        val accepted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            ProfileAdministration.unlock(capturedAccount, code, verifier)
                        }
                        if (accepted && capturedAccount == adminAccount && adminLifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                            adminCode = ""; adminPin = false
                            if (verifier == null) { ProfileAdministration.lock(); setupAdmin = true }
                            else adminOpen = true
                        } else { ProfileAdministration.lock(); adminError = "Incorrect Admin PIN"; adminDigitFocus.requestFocus(); adminCode = "" }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { ProfileAdministration.lock(); adminError = "Couldn't verify Admin access. Check GitHub and retry." }
                    finally { adminBusy = false }
                }
            }
        })
    if (setupAdmin) ParentalPinDialog("Set your Admin PIN", newAdminPin, { newAdminPin = it }, adminError,
        dismiss = { setupAdmin = false; newAdminPin = ""; confirmAdminPin = "" },
        confirmation = confirmAdminPin, onConfirmation = { confirmAdminPin = it }, confirmLabel = "Save Admin PIN", confirm = {
            if (!adminBusy) {
                if (newAdminPin != confirmAdminPin || newAdminPin == "2564") adminError = "Choose a matching PIN different from 2564."
                else {
                    adminBusy = true
                    val code = newAdminPin
                    val captured = adminAccount
                    adminCoroutine.launch {
                        try {
                            val verifier = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.nikhil.niktv.data.ProfilePin.create(code) }
                            require(captured == adminAccount)
                            adminUsers.setAdminVerifier(verifier)
                            captured?.let { AccountSyncManager.get(adminContext).requestAdminConfigurationSync(it) }
                            ProfileAdministration.unlock(captured, code, verifier)
                            setupAdmin = false; newAdminPin = ""; confirmAdminPin = ""; adminError = null; adminOpen = true
                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { adminError = "Could not save Admin access. Try again." }
                        finally { adminBusy = false }
                    }
                }
            }
        })
    var editing by remember { mutableStateOf<UserProfile?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<UserProfile?>(null) }
    var managementKeyTime by remember { mutableStateOf<Long?>(null) }
    var managementPicker by remember { mutableStateOf(false) }
    var offlinePicker by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf<UserProfile?>(null) }
    var deleting by remember { mutableStateOf<UserProfile?>(null) }
    var importing by remember { mutableStateOf<UserProfile?>(null) }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val remote = context.usesRemoteNavigation(configuration) ||
        androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
    // Entry focus belongs to this visit, not to selection/sync updates while a portal opens.
    val pullOnly by remember(context) { AccountSyncManager.get(context).manualPullOnly }.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    val entryProfileId = remember { selectedProfileId }
    val offlineEntry = remember { FocusRequester() }
    val managementEntry = remember { FocusRequester() }
    val managementPickerEntry = remember { FocusRequester() }
    val deleteCancel = remember { FocusRequester() }
    val preferred = entryProfileId?.takeIf { id -> profiles.any { it.id == id } } ?: profiles.firstOrNull()?.id
    fun edit(profile: UserProfile?) { if (!profileConfigurationAllowed(ProfileAdministration.allowed(adminAccount), profile?.id)) return; editing = profile; editorOpen = true; managing = null; managementPicker = false }

    if (editorOpen && profileConfigurationAllowed(ProfileAdministration.allowed(adminAccount), editing?.id)) ProfileSetupEditor(editing, onDismiss = { editorOpen = false }, onSave = { draft ->
        if (onSaveSetup != null) onSaveSetup(draft)
        else onSave?.invoke(editing, draft.profile.name, draft.profile.type, draft.profile.color, draft.profile.avatar)
        editorOpen = false
    }, onDelete = editing?.let { profile -> { deleting = profile } },
        load = { com.nikhil.niktv.data.ProfileSetupStore.load(context, editing) })
    else BoxWithConstraints(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
        listOf(Color(0xFF111318), Color(0xFF090A0C), Color(0xFF060606)))).safeDrawingPadding()) {
        val shortWide = maxWidth >= 600.dp && maxHeight < 600.dp
        val wide = maxWidth >= 600.dp
        val gap = if (wide) 24.dp else 12.dp
        val capacity = ((maxWidth - 32.dp + gap) / ((if (wide) 96.dp else 80.dp) + gap))
            .toInt().coerceIn(1, if (wide) 5 else 3)
        val count = profiles.size.coerceAtLeast(1)
        val rows = (count + capacity - 1) / capacity
        val columns = (count + rows - 1) / rows
        val cellWidth = (maxWidth - 32.dp + gap) / columns - gap
        val avatarSize = minOf(cellWidth,
            if (shortWide) 80.dp else if (wide) 104.dp else 88.dp)
        val tileWidth = if (wide) avatarSize else minOf(cellWidth, 200.dp)
        val compact = maxHeight < 460.dp
        val downloadsFocus = remember { FocusRequester() }
        val syncFocus = remember { FocusRequester() }
        val settingsFocus = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().initialFocusEntry(first, remote)
            .padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HiddenAdminLogo(true) { adminPin = true; adminError = null; adminCode = "" }
                Text("Who's watching?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (profiles.isEmpty()) Text(
                    if (allProfiles.isEmpty()) "Ask the administrator to add a profile." else "Enable a profile in Settings to show it here.",
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFF9699A2), textAlign = TextAlign.Center)
                if (updateVersion != null && onUpdate != null) {
                    Spacer(Modifier.height(8.dp))
                    NikTvPrimaryActionButton(onUpdate, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Update available · $updateVersion", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.height(if (shortWide) 12.dp else 20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    profiles.chunked(columns).forEachIndexed { rowIndex, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Top) {
                            row.forEachIndexed { index, profile ->
                                key(profile.id) {
                                    // Do not let a fast Down search the scroll container
                                    // again while the last avatar row is moving into view.
                                    val target = when {
                                        index * 2 < row.lastIndex && onOfflineDownloads != null -> downloadsFocus
                                        index * 2 > row.lastIndex || state.syncing -> settingsFocus
                                        else -> syncFocus
                                    }
                                    UserProfileTile(profile, tileWidth, avatarSize, selected = profile.id == selectedProfileId,
                                        modifier = Modifier.then(if (profile.id == preferred) Modifier.focusRequester(first) else Modifier)
                                            .then(if (rowIndex == rows - 1) Modifier.focusProperties { down = target } else Modifier),
                                        select = { onSelect(profile) },
                                        manage = { downTime ->
                                            if (profile.id == "debug-admin") { adminPin = true; adminError = null }
                                            else onQuickLayout?.invoke(profile, downTime)
                                        })
                                }
                            }
                        }
                    }
                }
            }
            val actions = buildList<Triple<String, ImageVector, () -> Unit>> {
                if (profiles.isNotEmpty()) onOfflineDownloads?.let { open ->
                    add(Triple("Downloads", Icons.Default.Download) {
                        if (profiles.size == 1) open(profiles.single()) else offlinePicker = true
                    })
                }
                add(Triple(if (pullOnly) "Pull profiles" else "Sync now", Icons.Default.Sync, onSync))
                if (onSettings != null) add(Triple("Settings", Icons.Default.Settings, onSettings))
                else add(Triple("GitHub account", Icons.Default.AccountCircle, onAccount))
            }
            Row(Modifier.widthIn(max = 416.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { (label, icon, action) -> key(icon) {
                    // An empty picker has no avatar to receive the first remote key.
                    // Keep the settings/account target mounted when sync adds profiles.
                    val entry = Modifier.focusRequester(when (icon) {
                        Icons.Default.Download -> downloadsFocus
                        Icons.Default.Sync -> syncFocus
                        else -> settingsFocus
                    }).then(if (profiles.isEmpty() && icon != Icons.Default.Sync) Modifier.focusRequester(first) else Modifier)
                    NikTvSecondaryActionButton(action, Modifier.weight(1f).heightIn(min = 52.dp).then(entry),
                        enabled = icon != Icons.Default.Sync || !state.syncing,
                        contentPadding = PaddingValues(4.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null, Modifier.size(20.dp))
                            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                } }
            }
            var showMessage by remember { mutableStateOf(false) }
            LaunchedEffect(state.message, state.syncing) {
                showMessage = !state.syncing && state.message.isNotBlank()
                if (showMessage) { kotlinx.coroutines.delay(3500); showMessage = false }
            }
            (error ?: state.error)?.let { Text(it, modifier = Modifier.widthIn(max = 640.dp),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
            (error ?: state.error)?.let { CopyErrorDiagnostics(it, "Profiles") }
            // Reserve the same footer through syncing, completion and dismissal.
            val line = MaterialTheme.typography.labelSmall.lineHeight
            val lines = if (compact) 1 else 2
            Box(Modifier.height(with(LocalDensity.current) { line.toDp() * lines + 6.dp }),
                contentAlignment = Alignment.Center) {
            if (state.syncing || showMessage) Row(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                if (state.syncing) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(if (state.syncing) state.message.ifBlank { "Syncing…" } else state.message,
                    maxLines = lines, overflow = TextOverflow.Ellipsis,
                    color = Color(0xFF9699A2), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
            }
        }
    }
    NikMenuSheet(managementPicker, { managementPicker = false }, title = "Manage profiles",
        modifier = Modifier.initialFocusEntry(managementPickerEntry, remote && allProfiles.isNotEmpty())) {
        allProfiles.forEach { profile -> key(profile.id) {
            NikDropdownMenuItem(text = {
                Column {
                    Text(profile.name)
                    if (profiles.none { it.id == profile.id }) Text("Not shown on this device", style = MaterialTheme.typography.labelSmall)
                }
            }, onClick = { edit(profile) },
                modifier = if (profile.id == (preferred ?: allProfiles.firstOrNull()?.id)) Modifier.focusRequester(managementPickerEntry) else Modifier)
        } }
    }
    if (onOfflineDownloads != null) NikMenuSheet(offlinePicker, { offlinePicker = false }, title = "Offline downloads",
        modifier = Modifier.initialFocusEntry(offlineEntry, remote && profiles.isNotEmpty())) {
        Text("Choose a profile to see downloads on this device.", style = MaterialTheme.typography.bodySmall)
        profiles.forEach { profile -> key(profile.id) {
            NikDropdownMenuItem(text = { Text(profile.name) }, onClick = {
                offlinePicker = false
                onOfflineDownloads(profile)
            }, modifier = Modifier.then(if (profile.id == (preferred ?: profiles.firstOrNull()?.id)) Modifier.focusRequester(offlineEntry) else Modifier)
                .semantics { contentDescription = "Offline downloads for ${profile.name}" })
        } }
    }
    managing?.let { profile -> NikMenuSheet(true, { managing = null }, title = profile.name,
        // The dialog receives the rest of the key gesture that opened it.
        // Swallow its repeats and release, but accept the next deliberate OK.
        modifier = Modifier.initialFocusEntry(managementEntry, remote).onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            val openingGesture = managementKeyTime == native.downTime && native.keyCode in setOf(
                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
                android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, android.view.KeyEvent.KEYCODE_MENU)
            if (openingGesture && event.type == KeyEventType.KeyUp) managementKeyTime = null
            openingGesture
        }) {
        NikDropdownMenuItem(text = { Text("Manage profile") }, onClick = { edit(profile) }, modifier = Modifier.focusRequester(managementEntry))
        onChangePin?.let { change -> NikDropdownMenuItem(text = { Text("Profile PIN") }, onClick = { managing = null; change(profile) }) }
        if (onImportLegacy != null || onManagePortals != null) NikDropdownMenuItem(text = { Text("Profile tools") }, onClick = { managing = null; tools = profile })
    } }
    tools?.let { profile -> NikMenuSheet(true, { tools = null }, title = "Tools for ${profile.name}") {
        onImportLegacy?.let { NikDropdownMenuItem(text = { Text("Import existing device viewing data") }, onClick = { tools = null; importing = profile }) }
        onManagePortals?.let { NikDropdownMenuItem(text = { Text("Map portals on this device") }, onClick = { tools = null; it(profile) }) }
    } }
    deleting?.let { profile -> AlertDialog(modifier = Modifier.initialFocusEntry(deleteCancel, remote),
        onDismissRequest = { deleting = null }, title = { Text("Delete ${profile.name} across devices?") },
        text = { Text("This removes this user profile and its viewing data from the account after the next sync. Local downloaded media files remain on their device.") },
        confirmButton = { NikTvPrimaryActionButton(onClick = { onDelete(profile); deleting = null; editorOpen = false }) { Text("Delete across devices") } },
        dismissButton = { NikTvTextActionButton(onClick = { deleting = null }, modifier = Modifier.focusRequester(deleteCancel)) { Text("Cancel") } }) }
    importing?.let { profile -> AlertDialog(onDismissRequest = { importing = null },
        title = { Text("Import into ${profile.name}?") },
        text = { Text("Assign this device's viewing data from the previous NikTV version to this user profile. This import is performed once and preserves existing account data.") },
        confirmButton = { NikTvPrimaryActionButton(onClick = { onImportLegacy?.invoke(profile); importing = null }) { Text("Import into ${profile.name}") } },
        dismissButton = { NikTvTextActionButton(onClick = { importing = null }) { Text("Cancel") } }) }
}

@Composable
private fun ProfileChooserAction(label: String, icon: ImageVector, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, compact: Boolean = false) {
    NikTvSecondaryActionButton(onClick, modifier.height(if (compact) 48.dp else 52.dp), enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserProfileTile(profile: UserProfile?, width: Dp, avatarSize: Dp, selected: Boolean, modifier: Modifier,
    select: () -> Unit, manage: (Long?) -> Unit) {
    var hasFocus by remember { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val focused = hasFocus && windowFocused
    var activationDownTime by remember { mutableStateOf<Long?>(null) }
    var activationKey by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val interaction = remember { MutableInteractionSource() }
    val keyScope = rememberCoroutineScope()
    var holdJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var keyPress by remember { mutableStateOf<androidx.compose.foundation.interaction.PressInteraction.Press?>(null) }
    fun finishKey() {
        holdJob?.cancel(); holdJob = null
        keyPress?.let { interaction.tryEmit(androidx.compose.foundation.interaction.PressInteraction.Release(it)) }
        keyPress = null; activationDownTime = null; activationKey = null
    }
    val pressed by interaction.collectIsPressedAsState()
    val label = profile?.let { "Watch as ${it.name}" } ?: "Add user profile"
    val shape = RoundedCornerShape(12.dp)
    val scale by animateFloatAsState(
        if (focused) com.nikhil.niktv.discovery.DiscoveryPosterFocusScale else 1f,
        tween(if (focused) 380 else 320, easing = CubicBezierEasing(.2f, 0f, 0f, 1f)),
        label = "profileFocusScale")
    Column(modifier.width(width).onFocusChanged { hasFocus = it.isFocused; if (!it.isFocused) finishKey() }
        .onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            val activation = native.keyCode in setOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)
            when {
                profile != null && native.keyCode == android.view.KeyEvent.KEYCODE_MENU -> {
                    if (event.type == KeyEventType.KeyDown && native.repeatCount == 0) manage(native.downTime)
                    true
                }
                activation && event.type == KeyEventType.KeyDown -> {
                    if (activationDownTime == null && native.repeatCount == 0) {
                        activationDownTime = native.downTime
                        activationKey = native.deviceId to native.keyCode
                        keyPress = androidx.compose.foundation.interaction.PressInteraction.Press(androidx.compose.ui.geometry.Offset.Zero)
                            .also { interaction.tryEmit(it) }
                        if (profile != null) holdJob = keyScope.launch {
                            kotlinx.coroutines.delay(android.view.ViewConfiguration.getLongPressTimeout().toLong())
                            // The sheet may receive KeyUp instead of this tile. Release the
                            // pressed state now so the next short OK works after dismissal.
                            finishKey()
                            manage(native.downTime)
                        }
                    }
                    // Consume every remote activation; combinedClickable handles touch only.
                    // Its internal keyboard press must never remain down behind the popup.
                    true
                }
                activation && event.type == KeyEventType.KeyUp -> {
                    // Virtual remotes can stamp Up with its own downTime. Pair it with
                    // the active key on this device, cleared on release or focus loss.
                    val start = activationDownTime ?: return@onPreviewKeyEvent true
                    if (activationKey != (native.deviceId to native.keyCode)) return@onPreviewKeyEvent true
                    val matches = !native.isCanceled && native.eventTime >= start
                    val long = native.eventTime - start >= android.view.ViewConfiguration.getLongPressTimeout()
                    finishKey()
                    if (matches) {
                        if (profile != null && long) manage(native.downTime)
                        else select()
                    }
                    true
                }
                else -> false
            }
        }.semantics(mergeDescendants = true) {
            contentDescription = label
            this.selected = selected
            if (selected) stateDescription = "Current profile"
            if (profile != null) customActions = listOf(CustomAccessibilityAction("App layout for ${profile.name}") { manage(null); true })
        }.combinedClickable(interactionSource = interaction, indication = null,
            role = Role.Button, onClickLabel = label, onClick = select,
            onLongClickLabel = profile?.let { "App layout for ${it.name}" }, onLongClick = profile?.let { { manage(activationDownTime) } }),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(avatarSize).graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (pressed) Modifier.shadow(8.dp, shape, clip = false) else Modifier)
            .border(if (focused || selected) 2.dp else 1.dp,
            if (focused || selected) Color.White else Color(0xFF343842), shape)
            .background(profile?.let { Color(it.color) } ?: Color(0xFF1B1E25), shape), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(Color.White.copy(alpha = .09f), Color.Black.copy(alpha = .14f))), shape))
            if (pressed) Box(Modifier.matchParentSize().background(Color.White.copy(alpha = .08f), shape))
            Text(profile?.avatar?.ifBlank { profile.name.take(1).uppercase() } ?: "+", color = Color.White,
                fontSize = (avatarSize.value * if (profile == null) .5f else .42f).sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (selected) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                .background(Color(0xFFE50925), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Text(profile?.name ?: "Add profile", color = if (focused || selected) Color.White else Color(0xFFB7B9C0),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Reserve the line so changing selection never moves neighbouring tiles.
        Text(if (selected) "Current profile" else " ", color = Color(0xFFB7B9C0),
            style = MaterialTheme.typography.labelSmall, maxLines = 1, textAlign = TextAlign.Center)
        if (profile?.type == UserProfileType.KIDS) Text("Kids profile", color = Color(0xFF9699A2), style = MaterialTheme.typography.labelSmall)
    }
}

private data class SyncedPortalChoice(val id: String, val name: String, val type: String) {
    val displayName: String get() = if (type.equals("XTREAM", true)) "Xtream" else "Stalker"
}

@Composable
private fun PortalMappingsDialog(owner: UserScope, name: String, store: UserSyncStore, legacy: ProfileStore, onDismiss: () -> Unit) {
    var remote by remember(owner) { mutableStateOf<List<SyncedPortalChoice>>(emptyList()) }
    var local by remember(owner) { mutableStateOf<List<PortalProfile>>(emptyList()) }
    var message by remember(owner) { mutableStateOf("Loading portal associations…") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner) {
        runCatching {
            local = legacy.connections.first()
            remote = store.snapshot(owner.accountId).filter { it.profileId == owner.profileId && it.collection == "portals" && !it.deleted }.map {
                val payload = JSONObject(it.payload)
                SyncedPortalChoice(it.recordId, payload.optString("name", "Portal"), payload.optString("type"))
            }
            message = if (remote.isEmpty()) "No synced portal associations. Select this user profile and configure a portal first." else "Match each synced portal to the same provider connection on this device. Viewing data is kept until a portal is mapped."
        }.onFailure { message = "Could not load portals. Retry after syncing." }
    }
    NikChoiceSheet(onDismissRequest = onDismiss,
        title = { Text("Portals for $name") },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(message)
            remote.forEach { portal ->
                Text("${portal.displayName}", style = MaterialTheme.typography.titleMedium)
                val candidates = local.filter { it.portalType.name == portal.type }
                if (candidates.isEmpty()) Text("Configure a ${portal.displayName} connection in Settings, then return here.")
                candidates.forEachIndexed { index, candidate ->
                    NikTvSecondaryActionButton(onClick = { scope.launch {
                        runCatching { store.mapPortal(owner, portal.id, candidate) }
                            .onSuccess { message = "Mapped ${portal.displayName} to device connection ${index + 1}." }
                            .onFailure { message = "Could not map this portal. Sync and retry." }
                    } }, modifier = Modifier.fillMaxWidth()) { Text("Use ${candidate.portalType.name.lowercase().replaceFirstChar { it.uppercase() }} connection ${index + 1}") }
                }
            }
        } },
        confirmButton = { NikTvTextActionButton(onClick = onDismiss) { Text("Done") } }, scrollBody = false)
}
