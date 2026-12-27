package com.nikhil.niktv.ui

import com.nikhil.niktv.discovery.components.ModernMediaListCard

import com.nikhil.niktv.discovery.components.*

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.R
import com.nikhil.niktv.data.TrendingMovie
import com.nikhil.niktv.data.TrendingSeries
import com.nikhil.niktv.data.TmdbMovie
import com.nikhil.niktv.data.artworkRequest
import com.nikhil.niktv.data.cast4kLegacyDeviceIdentity
import com.nikhil.niktv.model.*
import com.nikhil.niktv.update.AppUpdates
import com.nikhil.niktv.update.UpdateDownloadState
import com.nikhil.niktv.update.UpdateInfo
import com.nikhil.niktv.update.UpdatePackage
import com.nikhil.niktv.update.DownloadedApkCleanup
import com.nikhil.niktv.update.formatDownloadBytes
import com.nikhil.niktv.update.updateDownloadSizeText
import com.nikhil.niktv.data.OfflineMediaDownloads
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.data.RemoteCredentials
import com.nikhil.niktv.data.DevicePairing
import com.nikhil.niktv.data.PairingInvites
import com.nikhil.niktv.data.PairingCrypto
import com.nikhil.niktv.data.RemotePairing
import com.nikhil.niktv.data.RemotePairingSession
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Suppress("UNUSED_PARAMETER")
@Composable
private fun TvSafeSettingsTextField(
    value: String, onValueChange: (String) -> Unit, icon: ImageVector, title: String, subtitle: String,
    modifier: Modifier = Modifier, placeholder: String? = null, password: Boolean = false,
    requester: FocusRequester? = null, upRequester: FocusRequester? = null, downRequester: FocusRequester? = null,
    singleLine: Boolean = true
) {
    SettingsTextEditRow(title, value, onValueChange, subtitle,
        modifier.then(if (requester != null) Modifier.focusRequester(requester) else Modifier).focusProperties {
            if (upRequester != null) up = upRequester
            if (downRequester != null) down = downRequester
        }, placeholder, password)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AccountSyncSettingsRow() {
    val context = LocalContext.current
    val manager = remember(context) { com.nikhil.niktv.data.AccountSyncManager.get(context) }
    val sync by manager.state.collectAsStateWithLifecycle()
    val pullOnly by manager.manualPullOnly.collectAsStateWithLifecycle()
    val pending by remember(context) { com.nikhil.niktv.data.UserSyncStore.get(context).pendingChanges }.collectAsStateWithLifecycle(0)
    val owner by remember(context) { com.nikhil.niktv.data.UserSyncStore.get(context).selectedScope }.collectAsStateWithLifecycle()
    val modeFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    val canSync = sync.initialized && !sync.reconnectRequired && (!pullOnly || owner != null)
    Column {
        if (com.nikhil.niktv.BuildConfig.DEBUG) SettingsControlRow(
            "Manual pull only (debug)", checked = pullOnly,
            modifier = Modifier.focusRequester(modeFocus).focusProperties { if (canSync) down = actionFocus },
            description = if (pullOnly) "Uploads blocked. Pull replaces this profile's local edits with the server copy."
                else "Normal sync can upload local changes. Enable pull only before testing; pull before returning to normal sync to discard test edits.",
            onToggle = { manager.requestManualPullOnly(it) }, enabled = !sync.syncing)
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).widthIn(min = 160.dp)) {
                Text(if (pullOnly) "Manual profile pull" else "Enabled profile sync", style = MaterialTheme.typography.labelLarge)
                Text(if (sync.syncing) sync.message else sync.error ?: if (pending > 0 && !pullOnly) "Changes saved on this device" else sync.message,
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A9DA7), maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            NikTvSecondaryActionButton(onClick = { if (!sync.syncing) manager.requestManualSync() },
                modifier = Modifier.focusRequester(actionFocus).focusProperties {
                    if (com.nikhil.niktv.BuildConfig.DEBUG && !sync.syncing) up = modeFocus
                },
                enabled = canSync && (!sync.syncing || pullOnly)) {
                Text(if (sync.syncing) "Syncing…" else if (pullOnly) "Pull profile" else "Sync all enabled")
            }
        }
        if (pullOnly && owner == null) Text("Select a profile first to pull its latest server copy.",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = SettingsMuted)
    }
}

@Composable
internal fun ModernSettingsScreen(
    state: NikTvState,
    closeSettings: () -> Unit,
    reauthenticate: () -> Unit,
    editProfile: () -> Unit,
    addProfile: () -> Unit,
    exportBackup: (android.net.Uri) -> Unit,
    importBackup: (android.net.Uri) -> Unit,
    importBackupContent: (String) -> Unit,
    switchProfile: (PortalProfile) -> Unit,
    removeProfile: (PortalProfile) -> Unit,
    setPreconfiguredProfileEnabled: (PortalProfile, Boolean) -> Unit,
    logout: () -> Unit,
    setCacheIntervalMinutes: (Int) -> Unit,
    setInitialCatalogItems: (Int) -> Unit,
    setPlayerControlsTimeoutSeconds: (Int) -> Unit,
    setKeepAwakeOnlyDuringPlayback: (Boolean) -> Unit,
    setAutomaticReauthentication: (Boolean) -> Unit,
    setPlaybackEngine: (PlaybackEngine) -> Unit,
    setSeriesStartSeason: (SeriesStartSeason) -> Unit,
    setBrowseLayout: (BrowseLayout) -> Unit,
    openCategoryManager: (CatalogType) -> Unit
) {
    val openUserProfiles = LocalOpenUserProfiles.current
    val openAccount = LocalOpenAccountScreen.current
    val selectedUserProfile = LocalSelectedUserProfile.current
    SettingsInteractionTheme(shapes = MaterialTheme.shapes.copy(
        small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(10.dp),
        large = RoundedCornerShape(10.dp), extraLarge = RoundedCornerShape(10.dp)
    )) {
    val context = LocalContext.current
    val accessOwner = LocalViewingOwner.current
    val portalAccess = com.nikhil.niktv.data.ProfilePortalAccess
    val hiddenAccess = key(accessOwner) {
        remember(accessOwner) { portalAccess.observe(context, accessOwner) }
            .collectAsStateWithLifecycle(initialValue = null).value
    }
    val visibleProfiles = remember(state.profiles, hiddenAccess) {
        hiddenAccess?.let { hidden -> state.profiles.filter { portalAccess.key(it) !in hidden } }.orEmpty()
    }
    val profile = remember(state.savedProfile, hiddenAccess) {
        state.savedProfile?.takeIf { hiddenAccess != null && portalAccess.key(it) !in hiddenAccess }
    }
    val settingsWindow = remember(context) { context.findActivity()?.window }
    DisposableEffect(settingsWindow) {
        val previousMode = settingsWindow?.attributes?.softInputMode
        // Legacy Android needs ADJUST_RESIZE to dispatch usable IME insets.
        // The page owns top/sides only; the dock handles the bottom once.
        if (previousMode != null) settingsWindow?.setSoftInputMode(
            (previousMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { if (previousMode != null) settingsWindow?.setSoftInputMode(previousMode) }
    }
    var appBrightness by remember(context) {
        mutableFloatStateOf(AppBrightnessPreferences.get(context))
    }
    var followSystemBrightness by remember(context) {
        mutableStateOf(AppBrightnessPreferences.followsSystem(context))
    }
    val generatedIdentity = remember(context) { cast4kLegacyDeviceIdentity(context) }
    val remoteValues = RemoteCredentials.values
    val preconfiguredProfiles = remember(generatedIdentity, remoteValues) {
        listOf(
            PortalProfile(
                "Stalker",
                RemoteCredentials.get("NIKTV_DEFAULT_PORTAL_URL"),
                RemoteCredentials.get("NIKTV_DEFAULT_MAC_ADDRESS").ifBlank { generatedIdentity.macAddress },
                RemoteCredentials.get("NIKTV_DEFAULT_SERIAL_NUMBER").ifBlank { generatedIdentity.serialNumber },
                PortalType.STALKER
            ),
            PortalProfile(
                "Xtream",
                RemoteCredentials.get("NIKTV_XTREAM_PORTAL_URL"),
                macAddress = "",
                portalType = PortalType.XTREAM,
                username = RemoteCredentials.get("NIKTV_XTREAM_USERNAME"),
                password = RemoteCredentials.get("NIKTV_XTREAM_PASSWORD")
            )
        )
    }
    val scope = rememberCoroutineScope()
    val connectionStore = remember(context) { com.nikhil.niktv.data.ProfileStore(context) }
    val deviceConnections by connectionStore.connections.collectAsStateWithLifecycle(emptyList())
    var editingSharedConnection by remember { mutableStateOf<com.nikhil.niktv.model.PortalProfile?>(null) }
    editingSharedConnection?.let { connection ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { editingSharedConnection = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            PortalConnectionEditor(connection, false, connect = { updated -> scope.launch {
                try { connectionStore.saveConnection(updated); editingSharedConnection = null }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { /* Leave the editor open for retry. */ }
            } }, cancelEditor = { editingSharedConnection = null }, importBackup = {}, confirmLabel = "Save connection", showImport = false)
        }
    }

    // GITHUB_BACKUP_V2
    val githubBackupManager = remember(context) {
        com.nikhil.niktv.data.GitHubBackupManager(context)
    }
    var githubBackupConfig by remember {
        mutableStateOf(githubBackupManager.loadConfig())
    }
    var githubBackupDialogOpen by remember { mutableStateOf(false) }
    var githubBackupUploading by remember { mutableStateOf(false) }
    var githubBackupMessage by remember { mutableStateOf<String?>(null) }
    var githubBackupSucceeded by remember { mutableStateOf<Boolean?>(null) }

    var githubRestoreDialogOpen by remember { mutableStateOf(false) }
    var githubRestoreLoading by remember { mutableStateOf(false) }
    var githubRestoreMessage by remember { mutableStateOf<String?>(null) }
    var githubBackupFiles by remember {
        mutableStateOf<List<com.nikhil.niktv.data.GitHubBackupFile>>(emptyList())
    }
    var githubPendingRestore by remember {
        mutableStateOf<com.nikhil.niktv.data.GitHubBackupDecoded?>(null)
    }
    var githubSelectedBackupName by remember { mutableStateOf<String?>(null) }

    fun normalizedGitHubBackupConfig(): com.nikhil.niktv.data.GitHubBackupConfig =
        githubBackupConfig.copy(
            username = githubBackupConfig.username.trim(),
            repository = githubBackupConfig.repository
                .trim()
                .removeSuffix(".git"),
            token = githubBackupConfig.token.trim()
        )

    fun openGitHubRestoreBrowser() {
        val config = normalizedGitHubBackupConfig()
        githubBackupConfig = config
        githubBackupManager.saveConfig(config)
        githubBackupDialogOpen = false
        githubRestoreDialogOpen = true
        githubRestoreLoading = true
        githubRestoreMessage = "Loading encrypted backups…"
        githubPendingRestore = null
        githubSelectedBackupName = null

        scope.launch {
            runCatching {
                githubBackupManager.listBackups(config)
            }.onSuccess { backups ->
                githubBackupFiles = backups
                githubRestoreMessage =
                    if (backups.isEmpty()) {
                        "No encrypted NikTV backups found in /backups."
                    } else {
                        null
                    }
            }.onFailure { error ->
                githubBackupFiles = emptyList()
                githubRestoreMessage =
                    error.message ?: "Could not load GitHub backups"
            }
            githubRestoreLoading = false
        }
    }


    fun performGitHubExport() {
        val config = normalizedGitHubBackupConfig()
        githubBackupConfig = config
        githubBackupManager.saveConfig(config)
        githubBackupUploading = true
        githubBackupSucceeded = null
        githubBackupMessage =
            if (config.passphrase.isBlank()) {
                "Uploading backup to GitHub…"
            } else {
                "Encrypting backup locally…"
            }

        scope.launch {
            runCatching {
                val store =
                    com.nikhil.niktv.data.ProfileStore(
                        context.applicationContext
                    )
                val content = store.exportBackup()
                val fingerprint = store.backupFingerprint()
                val upload =
                    githubBackupManager.uploadBackup(
                        content,
                        config
                    )
                githubBackupManager.recordSuccessfulBackupFingerprint(
                    fingerprint,
                    config
                )
                upload
            }.onSuccess { upload ->
                githubBackupSucceeded = true
                githubBackupMessage =
                    if (config.passphrase.isBlank()) {
                        "Backup uploaded: ${upload.path}"
                    } else {
                        "Encrypted backup uploaded: ${upload.path}"
                    }
            }.onFailure { error ->
                githubBackupSucceeded = false
                githubBackupMessage =
                    error.message ?: "Could not upload GitHub backup"
            }
            githubBackupUploading = false
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(exportBackup)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(importBackup)
    }
    var pendingRemoval by remember { mutableStateOf<PortalProfile?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var downloadActionMessage by remember { mutableStateOf<String?>(null) }
    var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    val versionRequester = remember { FocusRequester() }
    val settingsContentEntryRequester = remember { FocusRequester() }
    var profileSetupExplanation by remember { mutableStateOf<String?>(null) }
    profileSetupExplanation?.let { explanation ->
        FullDescriptionDialog("Portal setup", explanation, dismiss = { profileSetupExplanation = null })
    }
    var restoreVersionFocus by remember { mutableStateOf(false) }
    var pendingPermissionUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var pendingPermissionInstallAfterDownload by remember { mutableStateOf(false) }
    val updates = settingsUpdateStreams()
    val downloadState by updates.download.collectAsStateWithLifecycle()
    val pendingUpdate by updates.pending.collectAsStateWithLifecycle()
    val deviceEnforcement by updates.enforcement.collectAsStateWithLifecycle()
    val deviceAutoCheck by updates.startupCheck.collectAsStateWithLifecycle()
    val managedEnforcement = LocalManagedUpdateEnforcement.current
    val updateEnforcementEnabled = managedEnforcement ?: deviceEnforcement
    val startupUpdateCheckEnabled = deviceAutoCheck || managedEnforcement == true
    val updatePackagePreference by updates.updatePackage.collectAsStateWithLifecycle()
    var obsoleteApks by remember { mutableStateOf<DownloadedApkCleanup?>(null) }
    var cleaningObsoleteApks by remember { mutableStateOf(false) }
    var apkCleanupMessage by remember { mutableStateOf<String?>(null) }
    var apkCleanupScanFailed by remember { mutableStateOf(false) }
    var apkCleanupNeedsAccess by remember { mutableStateOf(false) }
    var apkCleanupRefresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { apkCleanupRefresh++ }
    LaunchedEffect(downloadState::class, downloadState.updateInfoOrNull()?.version, apkCleanupRefresh) {
        try {
            obsoleteApks = updates.obsoleteApks(context)
            apkCleanupScanFailed = false
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            obsoleteApks = null
            apkCleanupScanFailed = true
        }
    }
    val performDownload: (UpdateInfo) -> Unit = { update ->
        downloadActionMessage = null
        runCatching { AppUpdates.download(context, update, restartWaiting = true) }
            .onSuccess {
                updateMessage = "Downloading ${update.version}…"
            }
            .onFailure {
                downloadActionMessage = it.message ?: "Could not start the update download"
                updateMessage = "Could not start download: ${it.message}"
            }
    }
    val performDownloadAndInstall: (UpdateInfo) -> Unit = { update ->
        downloadActionMessage = null
        runCatching { AppUpdates.downloadAndInstall(context, update) }
            .onSuccess {
                updateMessage = "Updating to ${update.version} · installer will open automatically"
            }
            .onFailure {
                downloadActionMessage = it.message ?: "Could not start the one-click update"
                updateMessage = "Could not start update: ${it.message}"
            }
    }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val update = pendingPermissionUpdate
        val installAfterDownload = pendingPermissionInstallAfterDownload
        if ((granted || AppUpdates.canWritePublicDownloads(context)) && update != null) {
            pendingPermissionUpdate = null
            pendingPermissionInstallAfterDownload = false
            if (installAfterDownload) {
                performDownloadAndInstall(update)
            } else {
                performDownload(update)
            }
        } else {
            downloadActionMessage =
                "${AppUpdates.PUBLIC_DOWNLOADS_PERMISSION_MESSAGE} Select Save APK to Downloads to request it again, or use Download & Install without storage permission."
            updateMessage = AppUpdates.PUBLIC_DOWNLOADS_PERMISSION_MESSAGE
        }
    }
    fun requestUpdateDownload(
        update: UpdateInfo,
        installAfterDownload: Boolean = false
    ) {
        if (installAfterDownload || AppUpdates.canWritePublicDownloads(context)) {
            if (installAfterDownload) {
                performDownloadAndInstall(update)
            } else {
                performDownload(update)
            }
        } else {
            pendingPermissionUpdate = update
            pendingPermissionInstallAfterDownload = installAfterDownload
            downloadActionMessage = AppUpdates.PUBLIC_DOWNLOADS_PERMISSION_MESSAGE
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
    LaunchedEffect(pendingUpdate) {
        pendingUpdate?.let { update ->
            availableUpdate = update
            updateMessage = "NikTV ${update.version} is available"
            downloadActionMessage = null
        }
    }
    val updateParentWindowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(availableUpdate, restoreVersionFocus, updateParentWindowFocused) {
        if (availableUpdate == null && restoreVersionFocus && updateParentWindowFocused) {
            runCatching { versionRequester.requestFocus() }
            restoreVersionFocus = false
        }
    }
    val deviceMacAddress = remember(context) { cast4kStyleDeviceMacAddress(context) }
    val downloadStatus = when (val download = downloadState) {
        UpdateDownloadState.Idle ->
            updateMessage ?: if (startupUpdateCheckEnabled) {
                "Updates are checked on startup and every 24 hours"
            } else {
                "Startup update checks are off · background checks still run every 24 hours"
            }
        is UpdateDownloadState.Queued ->
            "NikTV ${download.version} is queued in Android Download Manager"
        is UpdateDownloadState.Downloading ->
            "Downloading NikTV ${download.version}" +
                (download.percent?.let { " · $it%" } ?: "")
        is UpdateDownloadState.Paused -> download.reason
        is UpdateDownloadState.Ready -> if (download.awaitingUnknownSourcesPermission) {
            "Allow NikTV to install unknown apps, then return here and select Install again"
        } else {
            "NikTV ${download.version} is ready to install"
        }
        is UpdateDownloadState.Installing -> "Opening Android's package installer…"
        is UpdateDownloadState.InstallerLaunched ->
            "Android's installer was opened. Complete installation there, or select Install again."
        is UpdateDownloadState.Failed -> download.message
    }
    val downloadedBytes = when (val download = downloadState) {
        is UpdateDownloadState.Downloading -> download.bytesDownloaded to download.totalBytes
        is UpdateDownloadState.Paused -> download.bytesDownloaded to download.totalBytes
        is UpdateDownloadState.Queued -> 0L to null
        else -> null
    }
    var backupActivityOpen by remember { mutableStateOf(false) }
    if (backupActivityOpen) BackupActivityDialog { backupActivityOpen = false }
    var preferLocalCatalog by remember { mutableStateOf(com.nikhil.niktv.data.CatalogPreferences.preferLocal(context)) }
    var catalogProfileId by remember(visibleProfiles) {
        mutableStateOf(
            com.nikhil.niktv.data.CatalogScanPreferences.selectedProfileId(context)
                ?.takeIf { saved -> visibleProfiles.any { com.nikhil.niktv.data.CatalogScanPreferences.id(it) == saved } }
                ?: profile?.let(com.nikhil.niktv.data.CatalogScanPreferences::id)
        )
    }
    val catalogProfile = visibleProfiles.firstOrNull {
        com.nikhil.niktv.data.CatalogScanPreferences.id(it) == catalogProfileId
    } ?: profile ?: visibleProfiles.firstOrNull()
    val settingsConfiguration = LocalConfiguration.current
    val settingsIsTv = context.isTvLikeDevice(settingsConfiguration)
    val compactSettingsHeader = settingsConfiguration.usesPhoneLayout(settingsIsTv)
    val shortWideSettings = settingsConfiguration.usesShortWideLayout(settingsIsTv)
    // One category rail on wide screens, with larger rows and text for TV.
    val tabletSettingsLayout =
        !settingsIsTv && !compactSettingsHeader
    var selectedSettingsPage by rememberSaveable {
        mutableStateOf(if (PairingInvites.pending != null) SettingsPage.PAIRING else SettingsPage.PLAYBACK)
    }
    var selectedSettingsDestination by rememberSaveable { mutableStateOf(selectedSettingsPage.destination) }
    var mobileCategoriesOpen by rememberSaveable { mutableStateOf(PairingInvites.pending == null) }
    var returnToMobileCategory by remember { mutableStateOf(false) }
    val mobileCategoryScrollState = rememberScrollState()
    var managedProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var managedViewerId by rememberSaveable { mutableStateOf<String?>(null) }
    var returnToSettingsPage by remember { mutableStateOf<SettingsPage?>(null) }
    var enterSettingsPage by remember { mutableStateOf(false) }
    val settingsPageParents = rememberSaveable(saver = mapSaver<MutableMap<SettingsPage, SettingsPage>>(
        save = { parents -> parents.entries.associate { it.key.name to it.value.name } },
        restore = { saved -> saved.entries.associate { SettingsPage.valueOf(it.key) to SettingsPage.valueOf(it.value as String) }.toMutableMap() }
    )) { mutableMapOf<SettingsPage, SettingsPage>() }
    val settingsPageRequesters = remember { SettingsPage.entries.associateWith { FocusRequester() } }
    val settingsScrollStates = remember { mutableMapOf<SettingsPage, ScrollState>() }
    val settingsFocusEntries = remember { mutableMapOf<SettingsPage, SettingsFocusEntries>() }
    var settingsSearchOpen by rememberSaveable { mutableStateOf(false) }
    // The editor is authoritative. Mirroring it through a String callback and
    // copying older props back into TextFieldState can overwrite rapid IME edits.
    val settingsSearchEditorState = rememberTextFieldState()
    val settingsSearchQuery = settingsSearchEditorState.text.toString()
    var searchOriginPage by rememberSaveable { mutableStateOf(selectedSettingsPage) }
    var searchOriginCategories by rememberSaveable { mutableStateOf(mobileCategoriesOpen) }
    var searchDetailPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var selectedSearchResult by rememberSaveable { mutableStateOf<String?>(null) }
    var searchEntryResult by remember { mutableStateOf<String?>(null) }
    var restoringSearchResults by remember { mutableStateOf(false) }
    var pendingSearchTarget by remember { mutableStateOf<String?>(null) }
    var highlightedSetting by remember { mutableStateOf<String?>(null) }
    var restoreSearchDock by remember { mutableStateOf(false) }
    var searchOpening by remember { mutableIntStateOf(0) }
    val searchDockRequester = remember { FocusRequester() }
    val searchEditorRequester = remember(searchOpening) { FocusRequester() }
    val searchTargetEntry = remember(pendingSearchTarget, selectedSettingsPage) { InitialFocusEntry() }
    val searchDockEntry = remember(searchOpening) { InitialFocusEntry() }
    val searchResultRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val settingsKeyboard = LocalSoftwareKeyboardController.current
    val settingsSearchView = LocalView.current
    fun hideSettingsKeyboardBeforeUnmount() {
        if (android.os.Build.VERSION.SDK_INT == 30) {
            // The legacy resize path can already report hidden IME insets
            // while its native input surface still intercepts the dock. Send
            // the platform hide while the editor still owns its window token.
            context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .hideSoftInputFromWindow(settingsSearchView.windowToken, 0)
        } else settingsKeyboard?.hide()
    }
    val settingsImeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val settingsSearchScroll = rememberLazyListState()
    val adminAccess = rememberProfileAdministration()
    val torrentSettings = hiddenAccess != null && portalAccess.TORRENTS !in hiddenAccess
    val searchableSettings = remember(profile != null, adminAccess, torrentSettings) {
        settingsSearchEntries(profile != null, BuildConfig.DEBUG).filterNot {
            (!adminAccess && it.page in setOf(SettingsPage.MANAGE_PROFILES, SettingsPage.PROFILE_DETAILS)) ||
                (!torrentSettings && it.page == SettingsPage.TORRENT_SOURCES)
        }
    }
    val settingsSearchResults = remember(searchableSettings, settingsSearchQuery) { searchSettings(searchableSettings, settingsSearchQuery) }
    val changeSettingsQuery: (String) -> Unit = { query ->
        settingsSearchEditorState.setTextAndPlaceCursorAtEnd(query)
    }
    LaunchedEffect(settingsSearchQuery) {
        restoringSearchResults = false
        settingsSearchScroll.scrollToItem(0)
    }
    val searchHistory = remember(context) { SettingsSearchHistory(context.applicationContext) }
    var recentSettingsQueries by remember { mutableStateOf(emptyList<String>()) }
    var recentSettingsIds by remember { mutableStateOf(emptyList<String>()) }
    val searchHistoryUpdates = remember { kotlinx.coroutines.channels.Channel<Pair<List<String>, List<String>>>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    LaunchedEffect(searchHistory) {
        val saved = withContext(Dispatchers.IO) { searchHistory.queries() to searchHistory.recentIds() }
        recentSettingsQueries = saved.first; recentSettingsIds = saved.second
    }
    LaunchedEffect(searchHistory) {
        for ((queries, ids) in searchHistoryUpdates) withContext(Dispatchers.IO) { searchHistory.save(queries, ids) }
    }
    fun saveSearchHistory() {
        searchHistoryUpdates.trySend(recentSettingsQueries to recentSettingsIds)
    }
    fun rememberSettingsQuery(save: Boolean = true) {
        val query = settingsSearchEditorState.text.toString().trim().replace("\n", " ").take(120)
        if (query.isNotEmpty()) recentSettingsQueries = (listOf(query) + recentSettingsQueries.filterNot { it.equals(query, true) }).take(8)
        if (save) saveSearchHistory()
    }
    val closeSettingsSearch = {
        traceSettingsSearch(context, "close ime=$settingsImeVisible restoreDock=$restoreSearchDock")
        hideSettingsKeyboardBeforeUnmount()
        settingsSearchOpen = false; settingsSearchEditorState.setTextAndPlaceCursorAtEnd(""); searchDetailPage = null
        highlightedSetting = null
        selectedSettingsPage = searchOriginPage; selectedSettingsDestination = searchOriginPage.destination
        mobileCategoriesOpen = searchOriginCategories
        pendingSearchTarget = null; enterSettingsPage = false; returnToSettingsPage = null
        restoreSearchDock = true
    }
    val openSettingsSearch: () -> Unit = {
        traceSettingsSearch(context, "activate ime=$settingsImeVisible restoreDock=$restoreSearchDock")
        // Explicit activation supersedes any still-pending closed-dock return.
        restoreSearchDock = false
        searchOriginPage = selectedSettingsPage; searchOriginCategories = mobileCategoriesOpen
        restoringSearchResults = false; searchEntryResult = null; searchOpening++; settingsSearchOpen = true
        scope.launch { settingsSearchScroll.scrollToItem(0) }
    }
    val pickSetting: (SettingsSearchEntry) -> Unit = { entry ->
        rememberSettingsQuery(save = false)
        recentSettingsIds = (listOf(entry.id) + recentSettingsIds.filterNot { it == entry.id }).take(6)
        saveSearchHistory()
        hideSettingsKeyboardBeforeUnmount(); selectedSearchResult = entry.id
        pendingSearchTarget = entry.id.takeUnless { it.startsWith("page:") }
        highlightedSetting = pendingSearchTarget
        searchDetailPage = entry.page; settingsSearchOpen = false
        returnToSettingsPage = null; enterSettingsPage = true
        selectedSettingsDestination = entry.page.destination; selectedSettingsPage = entry.page
        mobileCategoriesOpen = false
    }
    val openSettingsPage: (SettingsPage) -> Unit = { page ->
        highlightedSetting = null
        settingsPageParents[page] = selectedSettingsPage
        enterSettingsPage = true
        selectedSettingsPage = page
    }
    val settingsBack: () -> Unit = {
        val current = selectedSettingsPage
        val parent = settingsPageParents[current] ?: current.parent
        if (settingsSearchOpen) {
            if (settingsImeVisible) settingsKeyboard?.hide()
            else if (settingsSearchEditorState.text.isNotEmpty()) { searchEditorRequester.requestFocus(); changeSettingsQuery("") }
            else closeSettingsSearch()
        } else if (searchDetailPage == current) {
            pendingSearchTarget = null; enterSettingsPage = false; returnToSettingsPage = null
            searchEntryResult = selectedSearchResult
            restoringSearchResults = true; settingsSearchOpen = true
        } else if (compactSettingsHeader && mobileCategoriesOpen) closeSettings()
        else if (parent != null) {
            settingsPageParents.remove(current)
            returnToSettingsPage = current
            selectedSettingsPage = parent
        } else if (compactSettingsHeader) {
            mobileCategoriesOpen = true
            returnToMobileCategory = true
            enterSettingsPage = false
        } else closeSettings()
    }
    BackHandler(onBack = settingsBack)
    val settingsRailRequesters = remember {
        SettingsDestination.entries.associateWith { FocusRequester() }
    }
    LaunchedEffect(mobileCategoriesOpen, compactSettingsHeader) {
        if (compactSettingsHeader && mobileCategoriesOpen && returnToMobileCategory) {
            withFrameNanos { }
            withFrameNanos { }
            runCatching { settingsRailRequesters.getValue(selectedSettingsDestination).requestFocus() }
            returnToMobileCategory = false
        }
    }
    LaunchedEffect(compactSettingsHeader) {
        withFrameNanos { }
        if (!compactSettingsHeader && !settingsSearchOpen && pendingSearchTarget == null && !restoreSearchDock) {
            runCatching {
                settingsRailRequesters
                    .getValue(selectedSettingsDestination)
                    .requestFocus()
            }
        }
    }

    CompositionLocalProvider(
        LocalSamsungSettingsStyle provides true,
        LocalSettingsHighlightedId provides highlightedSetting,
        LocalSettingsPage provides selectedSettingsPage,
        LocalSettingsTv provides settingsIsTv,
        LocalRemoteFocusColor provides Color.White,
        LocalRemoteFocusShape provides RoundedCornerShape(10.dp),
        LocalRemoteFocusMargin provides 6.dp,
        LocalOpenSettingsPage provides openSettingsPage,
        LocalSettingsPageRequesters provides settingsPageRequesters,
        LocalSettingsRailFocus provides if (compactSettingsHeader || settingsSearchOpen) null else settingsRailRequesters.getValue(selectedSettingsDestination)
    ) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            // Keep the page/header at full height. Only the floating dock owns
            // bottom system/IME insets; results get its measured clearance.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .focusProperties {
                onEnter = {
                    when {
                        restoreSearchDock -> if (!searchDockEntry.request { runCatching { searchDockRequester.requestFocus() }.getOrDefault(false) }) cancelFocusChange()
                        pendingSearchTarget != null -> if (!searchTargetEntry.request { settingsFocusEntries[selectedSettingsPage]?.request(pendingSearchTarget!!) == true }) cancelFocusChange()
                    }
                }
            }.focusGroup(),
        containerColor = NikDesign.settingsBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (settingsSearchOpen) SamsungSettingsTopBar(null, closeSettingsSearch, "Close settings search", compact = shortWideSettings)
            else if (!(compactSettingsHeader && mobileCategoriesOpen))
                SamsungSettingsTopBar(if (compactSettingsHeader) selectedSettingsPage.title else "Settings", settingsBack,
                    profile = if (compactSettingsHeader) null else selectedUserProfile?.name)
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                SettingsSearchDock(settingsSearchOpen, settingsSearchEditorState,
                    onOpen = openSettingsSearch, clear = { searchEditorRequester.requestFocus(); changeSettingsQuery("") },
                    submit = { rememberSettingsQuery() }, dockRequester = searchDockRequester,
                    editorRequester = searchEditorRequester,
                    showKeyboardOnEntry = !restoringSearchResults && !settingsIsTv && LocalView.current.isInTouchMode,
                    modifier = Modifier.widthIn(max = if (settingsSearchOpen) 680.dp else 400.dp)
                        .fillMaxWidth(if (settingsSearchOpen || !compactSettingsHeader) 1f else .72f)
                        .onGloballyPositioned {
                            if (restoreSearchDock && !settingsSearchOpen && searchDockEntry.request { runCatching { searchDockRequester.requestFocus() }.getOrDefault(false) })
                                restoreSearchDock = false
                        })
            }
        }

    ) { padding ->
        val settingsPageContent: @Composable () -> Unit = {
        val activeDestination = LocalSettingsDestination.current ?: selectedSettingsDestination
        val activePage = LocalSettingsPage.current
        val pageScroll = settingsScrollStates.getOrPut(activePage) { ScrollState(0) }
        val pageFocusEntries = settingsFocusEntries.getOrPut(activePage) { SettingsFocusEntries() }
        SideEffect {
            pageFocusEntries.revealTop = {
                if (pageScroll.value > 0) scope.launch { pageScroll.scrollTo(0) }
            }
        }
        CompositionLocalProvider(LocalSettingsFocusEntries provides pageFocusEntries) {
        Column(
        Modifier
            .widthIn(max = NikDesign.settingsContentWidth)
            .fillMaxSize()
            .background(Color.Black)
            .padding(padding)
            .focusRequester(settingsContentEntryRequester)
            .focusProperties {
                onEnter = {
                    val target = pendingSearchTarget
                    if (target != null && !searchTargetEntry.request { pageFocusEntries.request(target) }) cancelFocusChange()
                }
            }
            .focusGroup()
            .onGloballyPositioned {
                // Transfer only once the new page's targets are attached and laid out,
                // before drawing an intermediate focus highlight on a reused row.
                val target = pendingSearchTarget
                val returning = returnToSettingsPage
                if (target != null) {
                    if (!pageFocusEntries.contains(target)) {
                        // A conditional/disabled row may disappear after indexing.
                        // Keep its owning page usable instead of trapping entry.
                        pendingSearchTarget = null
                        enterSettingsPage = !pageFocusEntries.requestFirst()
                    } else if (searchTargetEntry.request { pageFocusEntries.request(target) }) { pendingSearchTarget = null; enterSettingsPage = false }
                } else if (returning != null) {
                    if (runCatching { settingsPageRequesters.getValue(returning).requestFocus() }.getOrDefault(false))
                        returnToSettingsPage = null
                } else if (enterSettingsPage) {
                    val entered = settingsFocusEntries[activePage]?.requestFirst() == true ||
                        runCatching { settingsContentEntryRequester.requestFocus() }.getOrDefault(false)
                    if (entered) enterSettingsPage = false
                }
            }
            .then(if (activePage in setOf(SettingsPage.XTREAM_CONTENT, SettingsPage.STORAGE)) Modifier else Modifier.verticalScroll(pageScroll))
            .padding(
                horizontal =
                    when {
                        shortWideSettings -> 14.dp
                        compactSettingsHeader -> 16.dp
                        tabletSettingsLayout -> 24.dp
                        else -> 18.dp
                    },
                vertical =
                    when {
                        shortWideSettings -> 10.dp
                        compactSettingsHeader -> 20.dp
                        tabletSettingsLayout -> 20.dp
                        else -> 18.dp
                    }
            ),
        verticalArrangement = Arrangement.spacedBy(
            when {
                shortWideSettings -> 12.dp
                compactSettingsHeader -> 20.dp
                tabletSettingsLayout -> 18.dp
                else -> 20.dp
            }
        )
    ) {
        val parentPage = settingsPageParents[activePage] ?: activePage.parent
        if (parentPage != null && !compactSettingsHeader && activePage != SettingsPage.XTREAM_CONTENT) {
            NikTvTextActionButton(onClick = settingsBack, modifier = Modifier.focusProperties { canFocus = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(parentPage.title)
            }
        }
        if (!compactSettingsHeader) Text(activePage.title, style = if (shortWideSettings || activePage == SettingsPage.XTREAM_CONTENT) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold)

        if (managedViewerId != null && (activePage == SettingsPage.VIEWER_PORTALS || activePage == SettingsPage.XTREAM_CONTENT) &&
            !managedSettingsReady(managedViewerId!!)) return@Column

        if (activePage == SettingsPage.PROFILES) {
            SettingsSection("Account & sync", page = SettingsPage.PROFILES) {
                SettingsLinkRow(SettingsPage.PROFILE_SYNC, "Sync this device with your GitHub profile")
            }
            DeviceProfileSettings { id -> managedViewerId = id; openSettingsPage(SettingsPage.VIEWER_PORTALS) }
            SettingsSection("Portals & access", page = SettingsPage.PROFILES) {
                if (adminAccess) SettingsLinkRow(SettingsPage.MANAGE_PROFILES, "${state.profiles.size} saved")
                if (profile != null) SettingsLinkRow(SettingsPage.CONNECTION, profile.displayName)
                SettingsLinkRow(SettingsPage.PRIVATE_CONFIGURATION, if (RemoteCredentials.configured(context)) "Configured" else "Set up")
                SettingsLinkRow(SettingsPage.PAIRING, "Nearby, remote or file")
            }
        }
        if (activePage == SettingsPage.PROFILE_SYNC) {
            SettingsSection("Profile sync", page = SettingsPage.PROFILE_SYNC) { AccountSyncSettingsRow() }
        }
        if (activePage == SettingsPage.VIEWER_PORTALS) {
            ViewerProfileSettings(managedViewerId, state.profiles)
        }
        if (activePage == SettingsPage.XTREAM_CONTENT) {
            Box(Modifier.weight(1f)) { XtreamContentSettings(managedViewerId, state.profiles) { managedViewerId = it } }
        }
        if (activePage == SettingsPage.DOWNLOADS) DownloadSettings(visibleProfiles, torrentSettings)
        if (activePage == SettingsPage.STORAGE) {
            Box(Modifier.weight(1f)) { ProfileStorageSettings(state) }
        }
        if (activePage == SettingsPage.LIBRARY) {
            SettingsSection("Library & backup", page = SettingsPage.LIBRARY) {
                SettingsLinkRow(SettingsPage.CATALOG_UPDATES, catalogProfile?.name ?: "Choose portal")
                SettingsControlRow("Use local catalog first", checked = preferLocalCatalog, onToggle = {
                    preferLocalCatalog = it
                    com.nikhil.niktv.data.CatalogPreferences.setPreferLocal(context, it)
                })
                SettingsLinkRow(SettingsPage.BROWSE_REFRESH, "Search behavior, sources & cached lists")
                SettingsLinkRow(SettingsPage.DOWNLOADS, "Speed, IPTV connections & offline playback")
                SettingsLinkRow(SettingsPage.STORAGE, "Files & stream cache by profile and portal")
                SettingsLinkRow(SettingsPage.BACKUPS, "App data & settings")
            }
        }
        if (activePage == SettingsPage.BACKUPS) {
            SettingsSection("Back up & restore", page = SettingsPage.BACKUPS) {
                SettingsLinkRow(SettingsPage.DEVICE_BACKUP, "Tiles, favorites, history & settings")
                SettingsLinkRow(SettingsPage.BACKUP_DESTINATION, if (githubBackupConfig.backupMode == com.nikhil.niktv.data.BackupMode.GITHUB) "GitHub" else "Local file")
                SettingsControlRow("Backup activity", onClick = { backupActivityOpen = true })
            }
        }

        SettingsSection("Device & display") {
            val modernSearch = SearchLayoutPreferences.rememberModern()
            SettingsControlRow("Modern menu search", checked = modernSearch,
                onToggle = { SearchLayoutPreferences.setModern(context, it) },
                description = "On: search replaces the wide menu. Off: open a separate search page. Applies to all portals on this device.")
            if (!settingsIsTv && settingsConfiguration.smallestScreenWidthDp < 600) {
                val onScreenDpad by rememberOnScreenDpadEnabled()
                SettingsControlRow("On-screen D-pad", checked = onScreenDpad,
                    onToggle = { OnScreenDpadPreferences.setEnabled(context, it) },
                    description = "Show the movable remote overlay for testing focus navigation.")
            }
            if (!settingsIsTv) {
                SettingsPickerRow("Brightness", listOf(true to "System", false to "Manual"), followSystemBrightness, {
                    followSystemBrightness = it
                    AppBrightnessPreferences.setFollowsSystem(context, it)
                }, "Use system brightness, or choose an app-only level.")
                if (!followSystemBrightness) {
                    SettingsControlRow("App brightness", "${(appBrightness * 100).toInt()}%")
                    Slider(value = appBrightness, onValueChange = {
                        appBrightness = it
                        AppBrightnessPreferences.set(context, it)
                    }, valueRange = AppBrightnessPreferences.MIN..AppBrightnessPreferences.MAX, steps = 16,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).remoteFocusFrame(RoundedCornerShape(10.dp)))
                }
                val orientation by rememberUiOrientationMode()
                SettingsPickerRow("Screen orientation", UiOrientationMode.entries.map { it to it.title }, orientation,
                    { UiOrientationPreferences.set(context, it) }, "Auto follows the device rotation setting.")
            }
            SettingsPickerRow("Keep screen awake", listOf(true to "During playback", false to "While NikTV is open"),
                state.keepAwakeOnlyDuringPlayback, setKeepAwakeOnlyDuringPlayback,
                "Playback always stays awake. Choose whether browsing can sleep normally.")
        }
        SettingsSection("Playback") {
            val engines = listOf(PlaybackEngine.AUTO to "Automatic", PlaybackEngine.MEDIA3 to "ExoPlayer",
                PlaybackEngine.FLOW to "Flow", PlaybackEngine.VLC to "VLC", PlaybackEngine.MPV to "MPV")
                .filter { it.first != PlaybackEngine.MPV || mpvSupportedSdk(android.os.Build.VERSION.SDK_INT) }
            SettingsPickerRow("Playback engine", engines, state.playbackEngine, setPlaybackEngine,
                "Automatic learns compatibility and uses VLC when needed.")
            val queueLayout = rememberPlayerQueueLayout()
            SettingsPickerRow("Player media browser", PlayerQueueLayout.entries.map { it to it.label }, queueLayout,
                { PlayerQueuePreferences.setLayout(context, it) }, "Browse media while the video continues.")
            SettingsPickerRow("Default season", SeriesStartSeason.entries.map { it to if (it == SeriesStartSeason.FIRST) "First season" else "Latest season" },
                state.seriesStartSeason, setSeriesStartSeason, "Used when a series has no remembered season.")
            WatchingSettingsContent()
            SettingsLinkRow(SettingsPage.COMPATIBILITY, "Audio recovery")
        }
        SettingsSection("Compatibility") {
            var audioFallbackEnabled by remember { mutableStateOf(AudioFailurePreferences.enabled(context)) }
            SettingsControlRow("Continue video if audio fails", description = "ExoPlayer only. Retry audio when earphones connect.",
                checked = audioFallbackEnabled, onToggle = { audioFallbackEnabled = it; AudioFailurePreferences.setEnabled(context, it) })
        }
        SettingsSection("Storage & refresh") {
            val searchOwner = LocalViewingOwner.current
            val searchSettings = remember(connectionStore, searchOwner) { searchOwner?.let(connectionStore::scoped) ?: connectionStore }
            SettingsGroupHeading("Provider searches", "Search behavior for the current profile. Cached titles remain available while typing.")
            ProviderSearchSetting(state.automaticProviderSearch,
                change = { enabled -> scope.launch { searchSettings.setAutomaticProviderSearch(enabled) } })
            if (torrentSettings) SettingsLinkRow(SettingsPage.TORRENT_SOURCES, "Torrent websites & Stremio add-ons")
            SettingsGroupHeading("Cached lists & updates", "These refresh preferences apply to this device.")
            if (com.nikhil.niktv.data.NewEpisodeNotifications.supported(context)) {
                var backgroundEpisodes by remember { mutableStateOf(com.nikhil.niktv.data.NewEpisodeNotificationScheduler.enabled(context)) }
                SettingsControlRow("Background episode notifications", description = "Check followed series while this device's app is closed. Off by default; Home checks when opened.",
                    checked = backgroundEpisodes, onToggle = { backgroundEpisodes = it; com.nikhil.niktv.data.NewEpisodeNotificationScheduler.setEnabled(context, it) })
            }
            SettingsPickerRow("Refresh cached lists after", listOf(30 to "30 minutes", 60 to "1 hour", 360 to "6 hours", 1440 to "24 hours"),
                state.cacheIntervalMinutes, setCacheIntervalMinutes, "How long category and media lists stay cached on this device.")
            if (profile != null) SettingsPickerRow("Initial category load", listOf(14, 28, 42, 56).map { it to "$it items" },
                state.initialCatalogItems, setInitialCatalogItems, "How many IPTV items load when a category opens.")
        }
        val knownProfiles = com.nikhil.niktv.data.connectionsWithDefaults(deviceConnections, preconfiguredProfiles)
        if (adminAccess) SettingsSection("Portals") {
            knownProfiles.forEach { entry ->
                val saved = deviceConnections.any { it.cacheKey() == entry.cacheKey() }
                SettingsControlRow(entry.displayName,
                    if (entry.cacheKey() == profile?.cacheKey()) "Active" else if (saved) "Saved on this device" else "Set up connection",
                    modifier = if (entry.cacheKey() == managedProfileId) Modifier.focusRequester(settingsPageRequesters.getValue(SettingsPage.PROFILE_DETAILS)) else Modifier,
                    onClick = { managedProfileId = entry.cacheKey(); openSettingsPage(SettingsPage.PROFILE_DETAILS) })
            }
            SettingsControlRow("Configure portal", description = "Stalker / MAG or Xtream Codes", onClick = addProfile)
        }
        if (adminAccess) SettingsSection("Portal details", page = SettingsPage.PROFILE_DETAILS) {
            val managed = knownProfiles.firstOrNull { it.cacheKey() == managedProfileId }
            if (managed != null) {
                val saved = deviceConnections.firstOrNull { it.cacheKey() == managed.cacheKey() }
                val builtIn = preconfiguredProfiles.firstOrNull {
                    it.cacheKey() == managed.cacheKey() || com.nikhil.niktv.data.sameStalkerCredentials(it, managed)
                }
                SettingsControlRow(managed.displayName, managed.portalType.displayName())
                if (builtIn != null) {
                    SettingsControlRow("Connection on this device", if (saved != null) "Saved" else "Not saved")
                }
                SettingsControlRow("Edit connection", description = "Credentials are shared on this device. Choose profile access in profile setup.",
                    onClick = { editingSharedConnection = managed })
                if (saved != null && saved.cacheKey() != profile?.cacheKey()) SettingsControlRow("Open portal", onClick = { switchProfile(saved) })
                if (saved != null && saved.cacheKey() == profile?.cacheKey()) SettingsLinkRow(SettingsPage.CONNECTION, "Active portal")
                if (saved != null) SettingsControlRow("Remove portal", danger = true, onClick = { pendingRemoval = saved })
            }
        }
        if (profile != null) SettingsSection("Connection") {
            SettingsValueRow(
                Icons.Default.AccountCircle,
                "Portal",
                profile.displayName
            )
            SettingsDivider()
            SettingsValueRow(
                Icons.Default.Language,
                "Portal",
                profile.portalUrl
            )
            SettingsDivider()
            SettingsValueRow(
                Icons.Default.Security,
                "Session",
                if (state.session != null) {
                    "Authenticated"
                } else {
                    "Authentication required"
                }
            )
            SettingsDivider()
            SettingsControlRow("Renew expired sessions automatically", checked = state.automaticReauthentication,
                onToggle = setAutomaticReauthentication, description = "Retry an interrupted load or playback once with a fresh session.")
            SettingsDivider()
            SettingsValueRow(
                Icons.Default.Wifi,
                "Device MAC Address",
                deviceMacAddress
            )

            SettingsDivider()
            ResponsiveSettingsOptionRow(
                icon = Icons.Default.Refresh,
                title = "Re-authenticate",
                subtitle =
                    "Request a fresh session token using the saved portal",
                modifier = Modifier
                    .remoteFocusFrame(NikDesign.settingsRowShape)
                    .clickable(onClick = reauthenticate),
                trailingContent = {
                    Icon(Icons.Default.ChevronRight, "Re-authenticate")
                }
            )
            SettingsDivider()
            ResponsiveSettingsOptionRow(
                icon = Icons.Default.Edit,
                title = "Edit connection",
                subtitle = "Change portal address or credentials",
                modifier = Modifier
                    .remoteFocusFrame(NikDesign.settingsRowShape)
                    .clickable(onClick = editProfile),
                trailingContent = {
                    Icon(Icons.Default.ChevronRight, "Edit connection")
                }
            )

        }
        if (activePage == SettingsPage.PARENTAL) SettingsSection("Parental controls", page = SettingsPage.PARENTAL) {
            ParentalControlsSettings(managedViewerId)
        }
        if (activePage in setOf(SettingsPage.CATALOG_UPDATES, SettingsPage.CATALOG_MEDIA_TYPES, SettingsPage.CATALOG_TOOLS)) {
            SettingsSection("Data and sync", page = activePage) {
                SettingsGroupHeading("Local catalog", "Choose a portal, build its catalog and review scan progress.")
                if (catalogProfile == null && adminAccess) SettingsControlRow("Configure a portal", description = "A connection is needed before building a catalog.", onClick = addProfile)
                else if (catalogProfile == null) Text("No IPTV portal available for this profile.")
                else CatalogProfileSettings(visibleProfiles, catalogProfile) { selected ->
                    catalogProfileId = com.nikhil.niktv.data.CatalogScanPreferences.id(selected)
                }
            }
        }
        SettingsSection("Backup destination") {
            val backupModes =
                listOf(
                    com.nikhil.niktv.data.BackupMode.GITHUB to "GitHub",
                    com.nikhil.niktv.data.BackupMode.DEVICE to "Device"
                )


            SettingsPickerRow("Save backups to", backupModes, githubBackupConfig.backupMode, { mode ->
                val updated = githubBackupConfig.copy(backupMode = mode)
                githubBackupConfig = updated
                githubBackupManager.saveConfig(updated)
            }, "Device backups can contain portal credentials.")

            var backupDeviceName by remember { mutableStateOf(com.nikhil.niktv.data.DeviceBackupIdentity.name(context)) }
            SettingsTextEditRow("Backup device name", backupDeviceName, {
                backupDeviceName = it
                com.nikhil.niktv.data.DeviceBackupIdentity.rename(context, it)
            }, "A label to distinguish this device in the list of backups.")

            if (
                githubBackupConfig.backupMode ==
                com.nikhil.niktv.data.BackupMode.GITHUB
            ) {
                SettingsDivider()
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val githubUsernameRequester =
                        remember { FocusRequester() }
                    val githubRepositoryRequester =
                        remember { FocusRequester() }
                    val githubTokenRequester =
                        remember { FocusRequester() }
                    val githubPasswordRequester =
                        remember { FocusRequester() }

                    TvSafeSettingsTextField(
                        value = githubBackupConfig.username,
                        onValueChange = {
                            githubBackupConfig =
                                githubBackupConfig.copy(username = it)
                        },
                        icon = Icons.Default.AccountCircle,
                        title = "GitHub username",
                        subtitle =
                            "Account that owns the backup repository.",
                        placeholder = "GitHub username",
                        requester = githubUsernameRequester,
                        downRequester = githubRepositoryRequester
                    )
                    TvSafeSettingsTextField(
                        value = githubBackupConfig.repository,
                        onValueChange = {
                            githubBackupConfig =
                                githubBackupConfig.copy(repository = it)
                        },
                        icon = Icons.Default.Folder,
                        title = "Repository",
                        subtitle =
                            "Repository where NikTV stores backup files.",
                        placeholder = "Repository name",
                        requester = githubRepositoryRequester,
                        upRequester = githubUsernameRequester,
                        downRequester = githubTokenRequester
                    )
                    TvSafeSettingsTextField(
                        value = githubBackupConfig.token,
                        onValueChange = {
                            githubBackupConfig =
                                githubBackupConfig.copy(token = it)
                        },
                        icon = Icons.Default.Key,
                        title = "Personal access token (PAT)",
                        subtitle =
                            "Uses the cached private G_TOKEN when blank. " +
                                "A changed token is stored encrypted on this device.",
                        placeholder = "Personal access token",
                        password = true,
                        requester = githubTokenRequester,
                        upRequester = githubRepositoryRequester,
                        downRequester = githubPasswordRequester
                    )
                    TvSafeSettingsTextField(
                        value = githubBackupConfig.passphrase,
                        onValueChange = {
                            githubBackupConfig =
                                githubBackupConfig.copy(
                                    passphrase = it,
                                    rememberPassphrase = it.isNotBlank()
                                )
                        },
                        icon = Icons.Default.Lock,
                        title = "Backup password",
                        subtitle =
                            "Required for GitHub full backups. Use 12+ characters; enter the same password on another device to restore.",
                        placeholder = "Backup password (12+ characters)",
                        password = true,
                        requester = githubPasswordRequester,
                        upRequester = githubTokenRequester
                    )

                    if (githubBackupConfig.passphrase.isBlank()) {
                        Text(
                            "GitHub full backups contain portal credentials and require encryption. Set a password of at least 12 characters before uploading. Existing readable backups can still be imported.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (githubBackupConfig.passphrase.length < 12) {
                        Text(
                            "Finish the password to at least 12 characters. Automatic GitHub backup is paused until encryption is configured.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    val scheduleOptions =
                        listOf(
                            0 to "Off",
                            6 to "6h",
                            12 to "12h",
                            24 to "24h"
                        )
                    val scheduleSummary =
                        if (
                            githubBackupConfig.autoBackupIntervalHours == 0
                        ) {
                            "Automatic backup is off."
                        } else {
                            "Check every ${githubBackupConfig.autoBackupIntervalHours} hours and upload only when data changes."
                        }


                    SettingsPickerRow("Automatic device backup", scheduleOptions, githubBackupConfig.autoBackupIntervalHours, { hours ->
                        val updated = githubBackupConfig.copy(autoBackupIntervalHours = hours)
                        githubBackupConfig = updated
                        githubBackupManager.saveConfig(updated)
                    }, scheduleSummary)

                    NikTvSecondaryActionButton(
                        onClick = {
                            val config = normalizedGitHubBackupConfig()
                            githubBackupManager.saveConfig(config)
                            githubBackupConfig =
                                githubBackupManager.loadConfig()
                            githubBackupSucceeded = true
                            githubBackupMessage =
                                "GitHub backup settings saved"
                        },
                        enabled =
                            githubBackupConfig.username.isNotBlank() &&
                                githubBackupConfig.repository.isNotBlank() &&
                                (
                                    githubBackupConfig.token.isNotBlank() ||
                                        RemoteCredentials.get("G_TOKEN").isNotBlank()
                                    ) &&
                                (
                                    githubBackupConfig.passphrase.isBlank() ||
                                        githubBackupConfig.passphrase.length >=
                                        12
                                    ),
                        modifier = Modifier
                            .align(Alignment.End)
                            .remoteFocusFrame(RoundedCornerShape(12.dp))
                    ) {
                        Icon(Icons.Default.Save, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save GitHub settings")
                    }

                    githubBackupMessage?.let { message ->
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color =
                                when (githubBackupSucceeded) {
                                    true ->
                                        MaterialTheme.colorScheme.primary
                                    false ->
                                        MaterialTheme.colorScheme.error
                                    null ->
                                        MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                }
                        )
                    }
                }
            } else {
                Text(
                    "Export opens Android's document picker. Import lets you choose a local NikTV JSON backup.",
                    modifier = Modifier.padding(
                        horizontal = 16.dp,
                        vertical = 12.dp
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SettingsDivider()
        }
        SettingsSection("Device backup") {
            SettingsLinkRow(SettingsPage.BACKUP_DESTINATION, if (githubBackupConfig.backupMode == com.nikhil.niktv.data.BackupMode.GITHUB) "GitHub" else "Local file")
            ResponsiveSettingsOptionRow(
                icon =
                    if (
                        githubBackupConfig.backupMode ==
                        com.nikhil.niktv.data.BackupMode.GITHUB
                    ) {
                        Icons.Default.CloudUpload
                    } else {
                        Icons.Default.FileUpload
                    },
                title = "Export device backup",
                subtitle =
                    if (
                        githubBackupConfig.backupMode ==
                        com.nikhil.niktv.data.BackupMode.GITHUB
                    ) {
                        if (githubBackupConfig.passphrase.isBlank()) {
                            "Upload the current NikTV setup to GitHub as JSON"
                        } else {
                            "Encrypt and upload the current NikTV setup to GitHub"
                        }
                    } else {
                        "Save the current NikTV setup to this device"
                    },
                modifier = Modifier
                    .remoteFocusFrame(NikDesign.settingsRowShape)
                    .clickable(enabled = !githubBackupUploading) {
                        if (
                            githubBackupConfig.backupMode ==
                            com.nikhil.niktv.data.BackupMode.GITHUB
                        ) {
                            performGitHubExport()
                        } else {
                            exportLauncher.launch(
                                githubBackupManager.suggestedBackupFileName(
                                    encrypted = false
                                )
                            )
                        }
                    },
                trailingContent = {
                    if (githubBackupUploading) {
                        CircularProgressIndicator(
                            Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.ChevronRight, "Export backup")
                    }
                }
            )

            SettingsDivider()
            ResponsiveSettingsOptionRow(
                icon =
                    if (
                        githubBackupConfig.backupMode ==
                        com.nikhil.niktv.data.BackupMode.GITHUB
                    ) {
                        Icons.Default.CloudDownload
                    } else {
                        Icons.Default.FileDownload
                    },
                title = "Import device backup",
                subtitle =
                    if (
                        githubBackupConfig.backupMode ==
                        com.nikhil.niktv.data.BackupMode.GITHUB
                    ) {
                        "Choose one of the backups stored in GitHub"
                    } else {
                        "Choose a NikTV JSON backup from this device"
                    },
                modifier = Modifier
                    .remoteFocusFrame(NikDesign.settingsRowShape)
                    .clickable {
                        if (
                            githubBackupConfig.backupMode ==
                            com.nikhil.niktv.data.BackupMode.GITHUB
                        ) {
                            openGitHubRestoreBrowser()
                        } else {
                            importLauncher.launch(
                                arrayOf(
                                    "application/json",
                                    "text/json",
                                    "text/plain"
                                )
                            )
                        }
                    },
                trailingContent = {
                    Icon(Icons.Default.ChevronRight, "Import backup")
                }
            )
        }


        githubBackupMessage?.let { message ->
            Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                color = if (githubBackupSucceeded == false) MaterialTheme.colorScheme.error else SettingsMuted)
        }
        if (githubRestoreDialogOpen) {
            AlertDialog(
                onDismissRequest = {
                    if (!githubRestoreLoading) {
                        githubRestoreDialogOpen = false
                        githubPendingRestore = null
                    }
                },
                icon = { Icon(Icons.Default.Restore, null) },
                title = { Text("Restore GitHub backup") },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when {
                            githubRestoreLoading -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        Modifier.size(24.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        githubRestoreMessage
                                            ?: "Loading backup…"
                                    )
                                }
                            }

                            githubPendingRestore != null -> {
                                val decoded = githubPendingRestore!!
                                val preview = decoded.preview
                                Column(Modifier.heightIn(max = (settingsConfiguration.screenHeightDp * .55f).dp)
                                    .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "Backup ready",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text("Device: ${preview.deviceName}")
                                preview.deviceId?.let { Text("Device ID: $it") }
                                preview.backupNumber?.let { Text("Backup number: $it") }
                                Text("Backup date: ${preview.exportedAt}")
                                Text("NikTV version: ${preview.appVersion}")
                                Text("Settings version: ${preview.settingsVersion}")
                                Text("Portals: ${preview.profileCount}")
                                githubSelectedBackupName?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                NikTvSecondaryActionButton(
                                    onClick = {
                                        githubPendingRestore = null
                                        githubSelectedBackupName = null
                                        githubRestoreMessage = null
                                    }
                                ) {
                                    Text("Choose another backup")
                                }
                                }
                            }

                            else -> {
                                githubRestoreMessage?.let { message ->
                                    Text(
                                        message,
                                        color =
                                            if (githubBackupFiles.isEmpty()) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            }
                                    )
                                    if (!message.startsWith("No encrypted NikTV backups")) CopyErrorDiagnostics(message, "Backup restore")
                                }

                                if (githubBackupFiles.isNotEmpty()) {
                                    LazyColumn(
                                        modifier = Modifier.heightIn(max = 340.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        items(
                                            githubBackupFiles,
                                            key = { it.path }
                                        ) { backup ->
                                            ListItem(
                                                headlineContent = {
                                                    Text(
                                                        backup.displayLabel,
                                                        maxLines = 4,
                                                        overflow = TextOverflow.Visible,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                },
                                                supportingContent = {
                                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(
                                                            "${formatOfflineBytes(backup.size)} · " + if (backup.encrypted) "Encrypted backup" else "Readable JSON",
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                },
                                                leadingContent = {
                                                    Icon(if (backup.encrypted) Icons.Default.Lock else Icons.Default.Description, null)
                                                },
                                                trailingContent = {
                                                    Icon(
                                                        Icons.Default.ChevronRight,
                                                        "Open ${backup.name}"
                                                    )
                                                },
                                                modifier = Modifier
                                                    .padding(4.dp)
                                                    .remoteFocusFrame(RoundedCornerShape(10.dp))
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        val config =
                                                            normalizedGitHubBackupConfig()
                                                        githubRestoreLoading = true
                                                        githubRestoreMessage =
                                                            "Loading ${backup.name}…"
                                                        githubSelectedBackupName =
                                                            backup.name

                                                        scope.launch {
                                                            runCatching {
                                                                githubBackupManager
                                                                    .downloadAndDecryptBackup(
                                                                        backup,
                                                                        config
                                                                    )
                                                            }.onSuccess { decoded ->
                                                                githubPendingRestore =
                                                                    decoded
                                                                githubRestoreMessage =
                                                                    null
                                                            }.onFailure { error ->
                                                                githubPendingRestore =
                                                                    null
                                                                githubRestoreMessage =
                                                                    error.message
                                                                        ?: "Could not open backup"
                                                            }
                                                            githubRestoreLoading = false
                                                        }
                                                    },
                                                colors = ListItemDefaults.colors(
                                                    containerColor =
                                                        MaterialTheme.colorScheme
                                                            .surfaceContainerHigh
                                                )
                                            )
                                        }
                                    }
                                }

                            }
                        }
                    }
                },
                confirmButton = {
                    if (
                        githubPendingRestore != null &&
                        !githubRestoreLoading
                    ) {
                        NikTvPrimaryActionButton(
                            onClick = {
                                val decoded =
                                    githubPendingRestore ?: return@NikTvPrimaryActionButton
                                importBackupContent(decoded.rawBackup)
                                githubRestoreDialogOpen = false
                                githubPendingRestore = null
                                githubBackupMessage =
                                    "GitHub backup restored"
                                githubBackupSucceeded = true
                            }
                        ) {
                            Text("Restore this backup")
                        }
                    }
                },
                dismissButton = {
                    NikTvTextActionButton(
                        enabled = !githubRestoreLoading,
                        onClick = {
                            githubRestoreDialogOpen = false
                            githubPendingRestore = null
                        }
                    ) {
                        Text("Close")
                    }
                }
            )
        }

        SettingsSection("Update preferences") {
            Column {
                if (managedEnforcement != null) SettingsControlRow("Require available updates",
                    description = managedUpdateDescription(managedEnforcement))
                else SettingsControlRow("Require available updates", checked = updateEnforcementEnabled,
                    onToggle = { AppUpdates.setUpdateEnforcementEnabled(it) },
                    description = "Block app access until an available update is installed.")
                SettingsDivider()
                val updatePackageSummary =
                    if (updatePackagePreference == UpdatePackage.AUTO) {
                        "Automatic · ${AppUpdates.effectiveUpdatePackage().displayName} detected"
                    } else {
                        "Use ${updatePackagePreference.displayName} for future updates"
                    }


                SettingsPickerRow("Installer package", UpdatePackage.entries.map { it to it.displayName },
                    updatePackagePreference, { option ->
                        AppUpdates.setUpdatePackage(option)
                        availableUpdate = null
                        updateMessage = "Update APK set to ${if (option == UpdatePackage.AUTO) AppUpdates.effectiveUpdatePackage().displayName else option.displayName}"
                    }, updatePackageSummary)

                SettingsDivider()
            }
        }
        SettingsSection("App updates") {
            Column {
                if (managedEnforcement == true) SettingsControlRow("Check for updates on startup", "On · Managed by Admin")
                else SettingsControlRow("Check for updates on startup", checked = startupUpdateCheckEnabled,
                    onToggle = { AppUpdates.setStartupUpdateCheckEnabled(it) })
                SettingsDivider()

                val versionStatus =
                    buildString {
                        append(downloadStatus)
                        if (
                            downloadState !is UpdateDownloadState.Idle &&
                            updateMessage != null
                        ) {
                            append(" · ")
                            append(updateMessage)
                        }
                    }

                ResponsiveSettingsOptionRow(
                    icon = Icons.Default.SystemUpdate,
                    title = "Check for updates",
                    inlineTrailing = true,
                    subtitle = "NikTV ${BuildConfig.VERSION_NAME} · $versionStatus",
                    modifier = Modifier
                        .focusRequester(versionRequester)
                        .remoteFocusFrame(NikDesign.settingsRowShape)
                        .clickable {
                            if (!checkingUpdate) {
                                checkingUpdate = true
                                updateMessage = "Checking for updates…"
                                scope.launch {
                                    runCatching { AppUpdates.check() }
                                        .onSuccess { update ->
                                            availableUpdate = update
                                            if (update != null) AppUpdates.notifyAvailable(context, update)
                                            updateMessage =
                                                if (update == null) {
                                                    "You're up to date"
                                                } else {
                                                    "Version ${update.version} is available"
                                                }
                                        }
                                        .onFailure {
                                            updateMessage =
                                                updateCheckFailureMessage(it)
                                        }
                                    checkingUpdate = false
                                    if (availableUpdate == null) {
                                        delay(80L)
                                        runCatching {
                                            versionRequester.requestFocus()
                                        }
                                    }
                                }
                            }
                        },
                    trailingContent = {
                        if (checkingUpdate) {
                            CircularProgressIndicator(
                                Modifier.size(24.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.ChevronRight,
                                "Check for updates"
                            )
                        }
                    }
                )

                val updateProgressModifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start =
                            56.dp,
                        end = 16.dp
                    )

                when (val download = downloadState) {
                    is UpdateDownloadState.Queued -> {
                        LinearProgressIndicator(updateProgressModifier)
                    }
                    is UpdateDownloadState.Downloading -> {
                        if (download.totalBytes != null) {
                            LinearProgressIndicator(
                                progress = {
                                    (download.percent ?: 0) / 100f
                                },
                                modifier = updateProgressModifier
                            )
                        } else {
                            LinearProgressIndicator(updateProgressModifier)
                        }
                    }
                    is UpdateDownloadState.Paused -> {
                        if (download.totalBytes != null) {
                            LinearProgressIndicator(
                                progress = {
                                    (
                                        download.bytesDownloaded.toFloat() /
                                            download.totalBytes
                                        ).coerceIn(0f, 1f)
                                },
                                modifier = updateProgressModifier
                            )
                        }
                    }
                    else -> Unit
                }

                downloadedBytes?.let { (bytes, total) ->
                    Text(
                        updateDownloadSizeText(bytes, total),
                        Modifier.padding(
                            start =
                                56.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = 8.dp
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (
                    downloadState is UpdateDownloadState.Ready ||
                    downloadState is UpdateDownloadState.InstallerLaunched
                ) {
                    val version =
                        when (val download = downloadState) {
                            is UpdateDownloadState.Ready ->
                                download.version
                            is UpdateDownloadState.InstallerLaunched ->
                                download.version
                            else -> ""
                        }
                    Text(
                        "Saved in ${AppUpdates.savedLocation(version)}",
                        Modifier.padding(
                            start =
                                56.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 4.dp
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 12.dp,
                                vertical = 8.dp
                            ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NikTvPrimaryActionButton(
                            onClick = {
                                downloadActionMessage = null
                                runCatching {
                                    AppUpdates.install(context)
                                }.onFailure {
                                    downloadActionMessage = it.message
                                }
                            },
                            modifier = Modifier.remoteFocusFrame(drawBorder = false)
                        ) {
                            Text("Install")
                        }
                        NikTvSecondaryActionButton(
                            onClick = {
                                downloadActionMessage = null
                                runCatching {
                                    AppUpdates.openDownloads(context)
                                }.onFailure {
                                    downloadActionMessage = it.message
                                }
                            },
                            modifier = Modifier.remoteFocusFrame(drawBorder = false)
                        ) {
                            Text("Open Downloads")
                        }
                    }
                }

                if (downloadState is UpdateDownloadState.Failed) {
                    NikTvPrimaryActionButton(
                        onClick = {
                            val failed =
                                downloadState as UpdateDownloadState.Failed
                            requestUpdateDownload(
                                UpdateInfo(
                                    failed.version,
                                    failed.downloadUrl
                                ), installAfterDownload = true
                            )
                        },
                        modifier = Modifier
                            .padding(
                                horizontal = 16.dp,
                                vertical = 8.dp
                            )
                            .remoteFocusFrame(drawBorder = false)
                    ) {
                        Text("Retry download")
                    }
                }

                SettingsDivider()
                val olderInstallers = obsoleteApks
                val offerFolderAccess = olderInstallers?.folderAccessRequired == true &&
                    (olderInstallers.fileCount == 0 || apkCleanupNeedsAccess)
                val cleanupShape = RoundedCornerShape(14.dp)
                ResponsiveSettingsOptionRow(
                    icon = Icons.Default.DeleteSweep,
                    title = "Delete older update APKs",
                    inlineTrailing = true,
                    subtitle = when {
                        apkCleanupScanFailed -> "Could not check Downloads/NikTV · Select to retry"
                        olderInstallers == null -> "Checking Downloads/NikTV…"
                        offerFolderAccess -> "Allow file access to manage older installers"
                        olderInstallers.fileCount > 0 ->
                            "${olderInstallers.fileCount} installer${if (olderInstallers.fileCount == 1) "" else "s"} · ${formatDownloadBytes(olderInstallers.totalBytes)}"
                        else -> "No accessible older NikTV installers found"
                    },
                    modifier = Modifier
                        .clip(cleanupShape)
                        .remoteFocusFrame(cleanupShape)
                        .clickable {
                            if (cleaningObsoleteApks) return@clickable
                            if (apkCleanupScanFailed) {
                                apkCleanupRefresh++
                                return@clickable
                            }
                            if (offerFolderAccess) {
                                apkCleanupMessage = runCatching { AppUpdates.requestInstallerFolderAccess(context) }
                                    .exceptionOrNull()?.let { "Could not open Fire TV file access settings." }
                                return@clickable
                            }
                            if (olderInstallers == null || olderInstallers.fileCount == 0) {
                                apkCleanupMessage = if (olderInstallers == null) "Still checking Downloads/NikTV for older installers"
                                    else "No accessible older NikTV installers found"
                                return@clickable
                            }
                            cleaningObsoleteApks = true
                            apkCleanupMessage = null
                            scope.launch {
                                runCatching {
                                    AppUpdates.deleteObsoleteDownloadedApks(
                                        context
                                    )
                                }.onSuccess { result ->
                                    val remaining = result.fileCount - result.deletedCount
                                    apkCleanupNeedsAccess = remaining > 0 && result.folderAccessRequired
                                    apkCleanupMessage = when {
                                        result.fileCount == 0 -> "No accessible older NikTV installers found"
                                        result.deletedCount == 0 -> "Could not delete the older installers in Downloads/NikTV"
                                        remaining > 0 -> "Deleted ${result.deletedCount} · Could not delete $remaining"
                                        else -> "Deleted ${result.deletedCount} installer${if (result.deletedCount == 1) "" else "s"} · ${formatDownloadBytes(result.deletedBytes)} reclaimed"
                                    }
                                    apkCleanupRefresh++
                                }.onFailure {
                                    apkCleanupMessage =
                                        "Could not delete old installers: ${it.message}"
                                }
                                cleaningObsoleteApks = false
                            }
                        },
                    trailingContent = {
                        if (cleaningObsoleteApks) {
                            CircularProgressIndicator(
                                Modifier.size(24.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.ChevronRight,
                                "Delete older update APKs"
                            )
                        }
                    }
                )

                apkCleanupMessage?.let {
                    Text(
                        it,
                        Modifier.padding(
                            horizontal = 16.dp,
                            vertical = 8.dp
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                downloadActionMessage?.let {
                    Text(
                        it,
                        Modifier.padding(
                            horizontal = 16.dp,
                            vertical = 8.dp
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        SettingsSection("Tools", page = SettingsPage.APP) {
            SettingsLinkRow(SettingsPage.DIAGNOSTICS, "Capture & share logs")
            SettingsDivider()
            SettingsLinkRow(SettingsPage.UPDATE_PREFERENCES, "Package & enforcement")
            SettingsDivider()
            SettingsLinkRow(SettingsPage.RESET, "Account & profile actions")
        }
        if (activePage == SettingsPage.DIAGNOSTICS) DiagnosticCaptureSettings()
        if (torrentSettings && activePage == SettingsPage.TORRENT_SOURCES) {
            StremioAddonSettings()
            MyTorrentClubUrlSettings()
        }
        TmdbCredentialSettingsSection()
        SettingsSection("Data & reset") {
            SettingsControlRow("User profiles", description = "Manage people or explicitly delete a user profile across devices.", onClick = openUserProfiles)
            SettingsControlRow("Remote control", onClick = LocalOpenLanPlayback.current)
            SettingsControlRow("GitHub account", description = "Disconnect local authentication while keeping local and remote viewing data.", onClick = openAccount)
        }
        if (
            activePage == SettingsPage.RESET
        ) {
            Text(
                "Disconnecting removes this device's account authentication and keeps viewing data. Deleting a user profile is a separate action on User profiles and syncs that deletion across devices.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        } } }
        if (settingsSearchOpen) {
            val entry = searchEntryResult?.let { searchResultRequesters.getOrPut(it) { FocusRequester() } }
                ?: searchEditorRequester
            BoxWithConstraints(Modifier.fillMaxSize().initialFocusEntry(entry)) {
                // Native resize, a tall keyboard or split-screen can leave only
                // one row above the dock, even with zero remaining IME insets.
                // Use the actual available viewport, not a keyboard flag.
                val availableSearchHeight = maxHeight - padding.calculateTopPadding() - padding.calculateBottomPadding()
                val compactSearchResults = availableSearchHeight < 180.dp
                SideEffect { traceSettingsSearch(context,
                    "viewport max=$maxHeight top=${padding.calculateTopPadding()} bottom=${padding.calculateBottomPadding()} " +
                        "available=$availableSearchHeight ime=$settingsImeVisible compact=$compactSearchResults") }
                SettingsSearchPage(settingsSearchQuery, searchableSettings, settingsSearchResults,
                    recentSettingsQueries, recentSettingsIds, settingsSearchScroll, searchResultRequesters,
                    pick = pickSetting,
                    useQuery = changeSettingsQuery,
                    removeQuery = { query -> searchEditorRequester.requestFocus(); recentSettingsQueries = recentSettingsQueries.filterNot { it == query }; saveSearchHistory() },
                    clearQueries = { searchEditorRequester.requestFocus(); recentSettingsQueries = emptyList(); saveSearchHistory() },
                    modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
                    bottomPadding = padding.calculateBottomPadding(), compactResults = compactSearchResults)
            }
        } else if (compactSettingsHeader) {
            if (mobileCategoriesOpen) {
                SettingsCategoryIndex(Modifier.fillMaxSize().padding(padding), mobileCategoryScrollState, settingsRailRequesters) { destination ->
                    returnToSettingsPage = null
                    settingsPageParents.clear()
                    selectedSettingsDestination = destination
                    selectedSettingsPage = destination.rootPage()
                    mobileCategoriesOpen = false
                    enterSettingsPage = true
                }
            } else settingsPageContent()
        } else {
            Row(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                SettingsDestinationRail(
                    selected = selectedSettingsDestination,
                    onSelected = {
                        returnToSettingsPage = null
                        enterSettingsPage = false
                        settingsPageParents.clear()
                        selectedSettingsDestination = it
                        selectedSettingsPage = it.rootPage()
                    },
                    requesters = settingsRailRequesters,
                    detailRequester = settingsContentEntryRequester,
                    onEnterContent = { destination ->
                        if (selectedSettingsDestination != destination) {
                            selectedSettingsDestination = destination
                            selectedSettingsPage = destination.rootPage()
                        }
                        if (settingsFocusEntries[selectedSettingsPage]?.requestFirst() != true) enterSettingsPage = true
                    },
                    modifier = Modifier
                        .width(
                            when {
                                settingsIsTv -> NikDesign.settingsTvRailWidth
                                shortWideSettings -> 148.dp
                                tabletSettingsLayout -> NikDesign.settingsTabletRailWidth
                                else -> 176.dp
                            }
                        )
                        .fillMaxHeight()
                        .padding(padding)
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(
                            top = padding.calculateTopPadding(),
                            bottom = padding.calculateBottomPadding()
                        ),
                    color = Color(0xFF25272D)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    CompositionLocalProvider(
                        LocalSettingsDestination provides
                            selectedSettingsDestination
                    ) {
                        settingsPageContent()
                    }
                }
            }
        }
    }
    }
    pendingRemoval?.let { target ->
        ProjectCardConfirmationDialog(
            title = "Remove ${target.name}?",
            message = selectedUserProfile?.let {
                "Remove ${it.name}'s portal association in this GitHub account across devices after sync. Device credentials and session are removed only when no other user profile uses this portal. Viewing records are kept."
            } ?: "Remove this device's saved portal credentials and session. User profile associations and viewing records are kept.",
            confirmLabel = "Remove", close = { pendingRemoval = null },
            confirm = { removeProfile(target); pendingRemoval = null; selectedSettingsPage = SettingsPage.MANAGE_PROFILES }
        )
    }
    availableUpdate?.let { update ->
        val dismissUpdate = {
            AppUpdates.dismissPendingUpdate(update)
            restoreVersionFocus = true
            availableUpdate = null
            pendingPermissionUpdate = null
        }
        NikContentSheet(dismissUpdate, sheetMaxWidth = 640.dp) {
            MandatoryNikTvUpdateScreen(false, update, downloadState, updateEnforcementEnabled,
                setEnforcementEnabled = AppUpdates::setUpdateEnforcementEnabled,
                downloadUpdate = { requestUpdateDownload(it, installAfterDownload = true) },
                onLater = dismissUpdate, embedded = true,
                onSaveApk = { requestUpdateDownload(update, installAfterDownload = false) },
                externalError = downloadActionMessage)
        }
    }
    }
}

@Composable
private fun managedSettingsReady(profileId: String): Boolean {
    val context = LocalContext.current
    val users = remember(context) { com.nikhil.niktv.data.UserSyncStore.get(context) }
    val account by users.selectedAccount.collectAsStateWithLifecycle()
    val owner = account?.let { com.nikhil.niktv.data.UserScope(it, profileId) } ?: return false
    return key(owner) {
        var ready by remember { mutableStateOf(profileId in users.enabledProfileIds(owner.accountId)) }
        var failure by remember { mutableStateOf<String?>(null) }
        var attempt by remember { mutableIntStateOf(0) }
        LaunchedEffect(attempt) {
            if (!ready) try {
                com.nikhil.niktv.data.AccountSyncManager.get(context).refreshManagedProfileIfDisabled(owner)
                ready = true
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { failure = error.message ?: "Could not load profile settings." }
        }
        if (!ready) {
            Text(failure ?: "Loading profile settings…", style = MaterialTheme.typography.bodyMedium)
            if (failure != null) NikTvSecondaryActionButton({ failure = null; attempt++ }) { Text("Retry") }
        }
        ready
    }
}

@Composable
internal fun DeviceProfileSettings(manage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { com.nikhil.niktv.data.UserSyncStore.get(context) }
    val profiles by store.profiles.collectAsStateWithLifecycle(emptyList())
    val enabled by store.enabledProfiles.collectAsStateWithLifecycle(emptySet())
    SettingsSection("Profiles on this device", page = SettingsPage.PROFILES) {
        Text("Choose a profile to manage its access and playback preferences.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = SettingsMuted)
        profiles.forEach { profile ->
            SettingsControlRow(profile.name, if (profile.id in enabled) "Enabled · Profile settings" else "Disabled on this device",
                onClick = { manage(profile.id) })
        }
    }
}

@Composable
internal fun ViewerProfileSettings(profileId: String?, portals: List<com.nikhil.niktv.model.PortalProfile>) {
    val context = LocalContext.current
    val openConfiguredViewer = LocalOpenConfiguredViewer.current
    val activeProfile = LocalSelectedUserProfile.current
    val users = remember(context) { com.nikhil.niktv.data.UserSyncStore.get(context) }
    val profiles by users.profiles.collectAsStateWithLifecycle(emptyList())
    val enabled by users.enabledProfiles.collectAsStateWithLifecycle(emptySet())
    val account by users.selectedAccount.collectAsStateWithLifecycle()
    val profile = profiles.firstOrNull { it.id == profileId }
    val opensDashboard = profile != null && profile.id == activeProfile?.id && openConfiguredViewer != null
    val owner = account?.let { id -> profile?.let { com.nikhil.niktv.data.UserScope(id, it.id) } }
    val access = com.nikhil.niktv.data.ProfilePortalAccess
    val permissions = key(owner) {
        remember(owner) { access.observeSettings(context, owner) }
            .collectAsStateWithLifecycle(initialValue = null).value
    }
    if (owner != null && permissions == null) {
        Text("Loading profile settings…", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val hidden = permissions?.hidden.orEmpty()
    val pinchToZoom by rememberPinchToZoomEnabled(owner)
    val torrentPrefetch by remember(owner) { com.nikhil.niktv.torrent.TorrentPlaybackPreferences.observe(context, owner) }
        .collectAsStateWithLifecycle(false)
    val swipeControls by rememberPlayerSwipeControls(owner)
    val viewerLayout by rememberViewerLayout(owner)
    val scope = rememberCoroutineScope()
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var editingProfile by remember(owner) { mutableStateOf(false) }
    var setupConnection by remember(owner) { mutableStateOf<com.nikhil.niktv.model.PortalProfile?>(null) }
    val connections by remember(context) { com.nikhil.niktv.data.ProfileStore(context).connections }
        .collectAsStateWithLifecycle(emptyList())
    val associations by remember(owner) { owner?.let { users.portalAssociations(it) }
        ?: kotlinx.coroutines.flow.flowOf(emptySet()) }.collectAsStateWithLifecycle(emptySet())
    val choices by produceState<List<com.nikhil.niktv.data.ProfilePortalChoice>>(emptyList(), connections) {
        value = com.nikhil.niktv.data.ProfileSetupStore.choices(context)
    }
    val assigned by produceState<Set<String>>(emptySet(), owner, choices, associations, hidden) {
        value = owner?.let { viewer -> choices.filter {
            users.hasPortalAssociation(viewer, it.portal) && it.key !in hidden
        }.mapTo(mutableSetOf()) { it.key } }.orEmpty()
    }
    fun update(action: suspend () -> Unit) { scope.launch {
        try { action(); error = null }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not save profile settings. Please try again." }
    } }
    SettingsSection(profile?.name ?: "Profile", page = SettingsPage.VIEWER_PORTALS) {
        if (profile != null && owner != null) {
            SettingsControlRow("Edit profile", description = "Name, layout, portals, content, playback and safety in one place.", onClick = { editingProfile = true })
            SettingsPickerRow("App layout", com.nikhil.niktv.data.ViewerLayout.entries.map { it to it.label }, viewerLayout,
                onSelect = { layout -> update { com.nikhil.niktv.data.ProfileBrowsePreferences.setLayout(context, owner, layout) } },
                description = "Easy gives this profile a simpler Home with large, labeled shortcuts for IPTV and Torrents.")
            SettingsControlRow("Show and sync on this device", checked = profile.id in enabled,
                description = "Controls whether this profile appears on Who’s watching.",
                onToggle = { checked -> update {
                    users.setProfileEnabled(profile.id, checked)
                    val manager = com.nikhil.niktv.data.AccountSyncManager.get(context)
                    if (checked && !manager.manualPullOnly.value) manager.requestManualSync()
                } })
            SettingsDivider()
            val limits = requireNotNull(permissions).limits
            val allowedSports = access.sportsSources - limits
            SettingsGroupHeading("Available portals for ${profile.name}", "Choose portals here. Use Edit profile to choose tabs within each portal.")
            choices.filter { it.key !in limits && (it.ready || ProfileAdministration.allowed(owner.accountId)) }.forEach { choice ->
                SettingsControlRow(choice.portal.displayName, checked = choice.key in assigned,
                    description = if (choice.ready) "Ready" else "Needs connection setup",
                    onToggle = { checked ->
                        if (checked && !choice.ready && com.nikhil.niktv.ui.ProfileAdministration.allowed(owner.accountId)) setupConnection = choice.portal
                        else update { com.nikhil.niktv.data.ProfileSetupStore.setPortalAllowed(context, owner, choice.portal, checked) }
                    })
            }
            val sportsAccess = com.nikhil.niktv.data.ProfilePortalAccess.sportsAllowed(hidden)
            if (allowedSports.isNotEmpty()) SettingsControlRow("Sports", checked = sportsAccess, description = "Events, channels and highlights in one portal.",
                onToggle = { allowed -> update {
                    val keys = if (allowed) allowedSports.filter { it == access.SPORTS || it == access.CRICBUZZ }.ifEmpty { allowedSports.take(1) }
                        else com.nikhil.niktv.data.ProfilePortalAccess.sportsSources
                    keys.forEach { com.nikhil.niktv.data.ProfilePortalAccess.setAllowed(context, owner, it, allowed) }
                } })
            if (sportsAccess) Column(Modifier.padding(start = 12.dp)) {
                SettingsGroupHeading("Sports sources", "Choose which services appear inside Sports.")
                listOf(com.nikhil.niktv.data.ProfilePortalAccess.SPORTS to "Cricfy",
                    com.nikhil.niktv.data.ProfilePortalAccess.PLAYFY to "Playfy",
                    com.nikhil.niktv.data.ProfilePortalAccess.CRICBUZZ to "Cricbuzz highlights",
                    com.nikhil.niktv.data.ProfilePortalAccess.FLIXQUEST_LIVE to "FlixQuest Live").filter { it.first in allowedSports }.forEach { (key, label) ->
                    SettingsControlRow(label, checked = key !in hidden,
                        onToggle = { allowed -> update { com.nikhil.niktv.data.ProfilePortalAccess.setAllowed(context, owner, key, allowed) } })
                }
            }
            if (access.TORRENTS !in limits) SettingsControlRow("Torrents", checked = com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS !in hidden,
                description = "Search sources and stream directly on this device.",
                onToggle = { checked -> update { com.nikhil.niktv.data.ProfilePortalAccess.setAllowed(context, owner,
                    com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS, checked) } })
            if (choices.any { it.key !in limits && it.portal.portalType == com.nikhil.niktv.model.PortalType.XTREAM }) {
                SettingsLinkRow(SettingsPage.XTREAM_CONTENT, "Xtream · Languages, content & sports")
            }
            SettingsLinkRow(SettingsPage.PARENTAL)
            SettingsDivider()
            SettingsGroupHeading("Playback & gestures", "These preferences follow this profile across devices.")
            if (com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS !in hidden) SettingsControlRow("Prefetch next torrent episode", checked = torrentPrefetch,
                description = "Prepare the next episode in the background while protecting current playback.",
                onToggle = { checked -> update { com.nikhil.niktv.torrent.TorrentPlaybackPreferences.set(context, owner, checked) } })
            SettingsControlRow("Pinch to zoom", checked = pinchToZoom,
                description = "Allow two-finger zoom in the player for this profile.",
                onToggle = { checked -> update {
                    com.nikhil.niktv.data.PlayerGesturePreferences.setPinchToZoom(context, owner, checked)
                } })
            PlayerSwipeSettings(swipeControls) { gesture, checked -> update {
                com.nikhil.niktv.data.PlayerGesturePreferences.setSwipe(context, owner, gesture, checked)
            } }
            SettingsDivider()
            if (rememberProfileAdministration()) SettingsLinkRow(SettingsPage.MANAGE_PROFILES, "Shared portal connections")
            error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        } else Text("This profile is no longer available.")
    }
    if (editingProfile && profile != null) androidx.compose.ui.window.Dialog(
        onDismissRequest = { editingProfile = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        ProfileSetupEditor(profile, { editingProfile = false }, onSave = { draft ->
            val saved = com.nikhil.niktv.data.ProfileSetupStore.save(context, draft)
            if (opensDashboard && draft.canOpen) openConfiguredViewer.invoke(saved)
            editingProfile = false
        }, onDelete = null, openAfterSave = opensDashboard,
            load = { com.nikhil.niktv.data.ProfileSetupStore.load(context, profile, settingsAlreadyLoaded = true) })
    }
    setupConnection?.let { connection -> androidx.compose.ui.window.Dialog(
        onDismissRequest = { setupConnection = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        PortalConnectionEditor(connection, false, connect = { portal -> update {
            if (owner != null) com.nikhil.niktv.data.ProfileSetupStore.setPortalAllowed(context, owner, portal, true)
            setupConnection = null
        } }, cancelEditor = { setupConnection = null }, importBackup = {}, confirmLabel = "Use connection", showImport = false)
    } }
}

private fun updateCheckFailureMessage(error: Throwable): String {
    val detail = error.message.orEmpty()
    return if (detail.contains("HTTP 404", ignoreCase = true)) {
        "The update is still being published. Try again shortly."
    } else {
        "Could not check for updates: ${detail.ifBlank { "Unknown error" }}"
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun LiveTvPlaybackScreen(
    state: NikTvState,
    play: (MediaItem) -> Unit,
    onBack: () -> Unit,
    onRetry: (Long) -> Unit,
    onRetryAlternateDecoder: (Long) -> Unit,
    onPlaybackAuthorizationFailure: (Long) -> Unit,
    onPlayPrevious: () -> Unit,
    onPlayNext: () -> Unit,
    onProgress: (String, Long, Long) -> Unit,
    toggleFavorite: (MediaItem) -> Unit,
    loadMoreCatalog: () -> Unit,
    refreshPlaybackQueue: () -> Unit,
    loadMorePlaybackQueue: () -> Boolean
) {
    val playing = state.nowPlaying ?: return
    val channels = playing.episodeQueue.ifEmpty { listOf(playing.media) }
    var fullscreen by remember {
        mutableStateOf(false)
    }

    /*
     * One stable FocusRequester per channel.
     */
    val channelFocusRequesters = remember {
        mutableMapOf<String, FocusRequester>()
    }

    val channelListState = rememberLazyListState()

    /*
     * Used only when returning from fullscreen.
     */
    var restorePlayingChannelRequest by remember {
        mutableIntStateOf(0)
    }

    /*
     * Load More state.
     */
    var loadMorePending by remember {
        mutableStateOf(false)
    }

    var loadMoreObservedLoading by remember {
        mutableStateOf(false)
    }

    /*
     * Number of channels before pagination.
     *
     * When new channels are appended, this is the index of
     * the first newly loaded channel.
     */
    var loadMoreStartItemCount by remember {
        mutableIntStateOf(0)
    }

    /*
     * Preserve the exact viewport that existed when Load More
     * was activated.
     *
     * This prevents the first newly loaded channel from being
     * moved to the top of the screen.
     */
    var loadMoreFirstVisibleItemIndex by remember {
        mutableIntStateOf(0)
    }

    var loadMoreFirstVisibleItemScrollOffset by remember {
        mutableIntStateOf(0)
    }

    val playerConfiguration =
        LocalConfiguration.current

    val narrowPlayerLayout =
        playerConfiguration.screenWidthDp < 900

    val mobilePlaylistLayout =
        playerConfiguration.screenWidthDp < 600

    val mobilePlayerHeight =
        (playerConfiguration.screenWidthDp.dp * 9f / 16f)

    val playerWidthFraction =
        if (narrowPlayerLayout) {
            0.58f
        } else {
            0.72f
        }

    val channelWidthFraction =
        1f - playerWidthFraction

    /*
     * Used when we deliberately want to navigate to a channel:
     *
     * - opening Live TV
     * - returning from fullscreen
     *
     * Pagination does NOT use this because it intentionally
     * places the requested channel at the start of the viewport.
     */
    suspend fun focusChannelAt(
        index: Int,
        channel: MediaItem
    ) {
        if (index < 0) return

        val requester =
            channelFocusRequesters.getOrPut(channel.id) {
                FocusRequester()
            }

        channelListState.scrollToItem(
            index = index,
            scrollOffset = 0
        )

        /*
         * Wait for LazyColumn to actually lay out the row.
         */
        snapshotFlow {
            channelListState.layoutInfo.visibleItemsInfo
                .any { visibleItem ->
                    visibleItem.index == index
                }
        }.first { visible ->
            visible
        }

        /*
         * Give the FocusRequester modifier one frame to attach.
         */
        withFrameNanos { }

        runCatching {
            requester.requestFocus()
        }
    }

    /*
     * Initial Live TV entry.
     */
    LaunchedEffect(Unit) {
        val playingIndex =
            channels.indexOfFirst {
                it.id == playing.media.id
            }

        val playingChannel =
            channels.getOrNull(
                playingIndex
            )

        if (
            playingIndex >= 0 &&
            playingChannel != null
        ) {
            focusChannelAt(
                index = playingIndex,
                channel = playingChannel
            )
        }
    }

    /*
     * Restore the playing row only after leaving fullscreen.
     */
    LaunchedEffect(
        restorePlayingChannelRequest
    ) {
        if (
            restorePlayingChannelRequest == 0 ||
            fullscreen
        ) {
            return@LaunchedEffect
        }

        val playingIndex =
            channels.indexOfFirst {
                it.id == playing.media.id
            }

        val playingChannel =
            channels.getOrNull(
                playingIndex
            )

        if (
            playingIndex >= 0 &&
            playingChannel != null
        ) {
            focusChannelAt(
                index = playingIndex,
                channel = playingChannel
            )
        }
    }

    /*
     * Seamless pagination focus handoff.
     *
     * Expected behaviour:
     *
     * 8
     * 9
     * 10
     * Load More     <- focus
     *
     * after loading:
     *
     * 8
     * 9
     * 10
     * 11            <- focus
     *
     * The viewport itself should remain essentially unchanged.
     */
    LaunchedEffect(
        loadMorePending,
        state.playbackQueueLoadingMore,
        channels.size
    ) {
        if (!loadMorePending) {
            return@LaunchedEffect
        }

        /*
         * Loading started.
         *
         * Leave focus on Load More.
         */
        if (state.playbackQueueLoadingMore) {
            loadMoreObservedLoading = true
            return@LaunchedEffect
        }

        val receivedNewChannels =
            channels.size >
                    loadMoreStartItemCount

        val loadFinished =
            loadMoreObservedLoading ||
                    receivedNewChannels

        if (!loadFinished) {
            return@LaunchedEffect
        }

        if (receivedNewChannels) {
            val firstNewChannel =
                channels.getOrNull(
                    loadMoreStartItemCount
                )

            if (firstNewChannel != null) {
                /*
                 * Pre-create the requester.
                 */
                val requester =
                    channelFocusRequesters.getOrPut(
                        firstNewChannel.id
                    ) {
                        FocusRequester()
                    }

                /*
                 * Restore exactly the viewport that existed when
                 * Load More was pressed.
                 *
                 * Since pagination only appends channels, existing
                 * channel indexes have not changed.
                 */
                channelListState.scrollToItem(
                    index =
                        loadMoreFirstVisibleItemIndex,

                    scrollOffset =
                        loadMoreFirstVisibleItemScrollOffset
                )

                /*
                 * Wait until the first new channel exists in
                 * LazyColumn's visible layout.
                 *
                 * Because it replaces the Load More row visually,
                 * it should already be near the bottom of the
                 * viewport rather than at the top.
                 */
                snapshotFlow {
                    channelListState.layoutInfo
                        .visibleItemsInfo
                        .any { visibleItem ->
                            visibleItem.index ==
                                    loadMoreStartItemCount
                        }
                }.first { visible ->
                    visible
                }

                withFrameNanos { }

                /*
                 * Change focus only.
                 *
                 * Do not scroll to the new channel.
                 */
                runCatching {
                    requester.requestFocus()
                }
            }
        }

        /*
         * Pagination is completely finished.
         *
         * No delayed focus operations remain after this point.
         */
        loadMorePending = false
        loadMoreObservedLoading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Color(0xFF090909)
            )
    ) {
        PlayerScreen(
            media = playing,

            onBack =
                if (fullscreen) {
                    {
                        fullscreen = false
                        restorePlayingChannelRequest++
                        Unit
                    }
                } else {
                    onBack
                },

            onRetry =
                onRetry,

            onRetryAlternateDecoder =
                onRetryAlternateDecoder,

            onPlaybackAuthorizationFailure =
                onPlaybackAuthorizationFailure,

            onPlayPrevious =
                onPlayPrevious,

            onPlayNext =
                onPlayNext,

            onProgress =
                onProgress,

            controlsTimeoutSeconds =
                state.playerControlsTimeoutSeconds,

            playbackEngine =
                state.playbackEngine,

            modifier =
                if (fullscreen) {
                    Modifier.fillMaxSize()
                } else if (mobilePlaylistLayout) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .align(Alignment.TopCenter)
                } else {
                    Modifier
                        .fillMaxWidth(
                            playerWidthFraction
                        )
                        .aspectRatio(
                            16f / 9f
                        )
                        .align(
                            Alignment.CenterStart
                        )
                },

            embeddedMode =
                !fullscreen,

            fullscreenOverride =
                fullscreen,

            onFullscreenChanged = {
                if (
                    fullscreen &&
                    !it
                ) {
                    restorePlayingChannelRequest++
                }

                fullscreen = it
            }
        )

        if (!fullscreen) {
            Column(
                modifier = (if (mobilePlaylistLayout) {
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxSize()
                        .padding(top = mobilePlayerHeight)
                } else {
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxWidth(channelWidthFraction)
                        .fillMaxHeight()
                })
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF1A1A1A),
                                Color(0xFF0D0D0D)
                            )
                        )
                    )
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            if (mobilePlaylistLayout) {
                                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                            } else {
                                WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom
                            }
                        )
                    )
                    .padding(
                        top = if (mobilePlaylistLayout) 12.dp else 8.dp,
                        bottom = 8.dp
                    ),

                verticalArrangement =
                    Arrangement.spacedBy(
                        5.dp
                    )
            ) {
                /*
                 * LIVE TV HEADER
                 */
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (mobilePlaylistLayout) 16.dp else 6.dp
                        ),

                    verticalArrangement =
                        Arrangement.spacedBy(
                            1.dp
                        )
                ) {
                    Text(
                        text =
                            "LIVE · ${
                                state.selectedCategory?.title
                                    ?: "Channels"
                            }",

                        color =
                            Color(0xFFE50914),

                        style =
                            if (mobilePlaylistLayout) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,

                        fontWeight =
                            FontWeight.Bold,

                        maxLines = 1,

                        overflow =
                            TextOverflow.Ellipsis
                    )

                    Text(
                        text =
                            playing.media.title,

                        color =
                            Color.White,

                        style =
                            if (mobilePlaylistLayout) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,

                        fontWeight =
                            FontWeight.Bold,

                        maxLines = 1,

                        overflow =
                            TextOverflow.Ellipsis
                    )

                    Text(
                        text =
                            rememberCurrentLiveProgramme(playing.media).value
                                ?.title
                                ?: "${channels.size} channels",

                        color =
                            Color.LightGray,

                        style =
                            if (mobilePlaylistLayout) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,

                        maxLines = 1,

                        overflow =
                            TextOverflow.Ellipsis
                    )

                    NikTvTextActionButton(onClick = refreshPlaybackQueue) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear cache & refresh")
                    }
                }

                /*
                 * CHANNEL LIST
                 */
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),

                    state =
                        channelListState,

                    contentPadding =
                        PaddingValues(
                            vertical = 2.dp
                        ),

                    verticalArrangement =
                        Arrangement.spacedBy(
                            3.dp
                        )
                ) {
                    items(
                        items =
                            channels,

                        /*
                         * Stable keys preserve row identity when
                         * another page is appended.
                         */
                        key = { item ->
                            "live-player-${item.id}"
                        }
                    ) { item ->
                        val isPlaying =
                            item.id ==
                                    playing.media.id

                        val itemFocusRequester =
                            remember(channelFocusRequesters, item.id) {
                                channelFocusRequesters.getOrPut(item.id) { FocusRequester() }
                            }

                        ModernMediaListCard(
                            item =
                                item,

                            modifier =
                                Modifier
                                    .focusRequester(
                                        itemFocusRequester
                                    ),

                            onClick = {
                                if (isPlaying) {
                                    fullscreen = true
                                } else {
                                    play(item)
                                }
                            },

                            isFavorite =
                                state.favorites.any {
                                    it.kind ==
                                            FavoriteKind.CHANNEL &&
                                            it.media.id ==
                                            item.id
                                },

                            toggleFavorite = {
                                toggleFavorite(
                                    item
                                )
                            },

                            supportingText =
                                liveChannelSupportingText(
                                    item, rememberCurrentLiveProgramme(item).value
                                ),

                            compact =
                                true,

                            isCurrentlyPlaying =
                                isPlaying
                        )
                    }

                    /*
                     * LOAD MORE CHANNELS
                     *
                     * Keep this row alive while pagination is pending.
                     *
                     * This is especially important on the final page,
                     * because catalogHasMore may become false before
                     * focus has moved to the newly appended channel.
                     */
                    if (
                        state.playbackQueueHasMore ||
                        state.playbackQueueLoadingMore ||
                        loadMorePending
                    ) {
                        item(
                            key =
                                "live-player-load-more"
                        ) {
                            NikTvPrimaryActionButton(
                                onClick = {
                                    /*
                                     * Button deliberately stays enabled
                                     * so it never loses focus simply
                                     * because loading started.
                                     *
                                     * Ignore repeated activations instead.
                                     */
                                    if (
                                        state.playbackQueueLoadingMore ||
                                        loadMorePending
                                    ) {
                                        return@NikTvPrimaryActionButton
                                    }

                                    /*
                                     * The first new channel will appear
                                     * at this index after append.
                                     */
                                    loadMoreStartItemCount =
                                        channels.size

                                    /*
                                     * Capture EXACT viewport position
                                     * before modifying the list.
                                     */
                                    loadMoreFirstVisibleItemIndex =
                                        channelListState
                                            .firstVisibleItemIndex

                                    loadMoreFirstVisibleItemScrollOffset =
                                        channelListState
                                            .firstVisibleItemScrollOffset

                                    loadMoreObservedLoading =
                                        false

                                    loadMorePending =
                                        loadMorePlaybackQueue()
                                },

                                /*
                                 * IMPORTANT:
                                 *
                                 * No enabled=false here.
                                 *
                                 * Keeping the button focusable prevents
                                 * focus from being evicted while the
                                 * network request is running.
                                 */

                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(
                                        46.dp
                                    )
                                    .remoteFocusFrame(
                                        RoundedCornerShape(
                                            10.dp
                                        )
                                    ),

                                colors =
                                    ButtonDefaults.buttonColors(
                                        containerColor =
                                            Color(
                                                0xFFE50914
                                            ),

                                        contentColor =
                                            Color.White
                                    )
                            ) {
                                if (
                                    state.playbackQueueLoadingMore ||
                                    loadMorePending
                                ) {
                                    CircularProgressIndicator(
                                        modifier =
                                            Modifier.size(
                                                20.dp
                                            ),

                                        strokeWidth =
                                            2.dp,

                                        color =
                                            Color.White
                                    )
                                } else {
                                    Icon(
                                        imageVector =
                                            Icons.Default.ExpandMore,

                                        contentDescription =
                                            null
                                    )
                                }

                                Spacer(
                                    modifier =
                                        Modifier.width(
                                            8.dp
                                        )
                                )

                                Text(
                                    text =
                                        if (
                                            state.catalogLoadingMore ||
                                            loadMorePending
                                        ) {
                                            "Loading channels…"
                                        } else {
                                            "Load more channels"
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlaybackEngineSettingsContent(
    selectedEngine: PlaybackEngine,
    setPlaybackEngine: (PlaybackEngine) -> Unit,
    compact: Boolean,
    entryRequester: FocusRequester,
    upRequester: FocusRequester? = null,
    downRequester: FocusRequester
) {
    val engines = listOf(
        Triple(
            PlaybackEngine.AUTO,
            "Auto",
            "Learn compatibility automatically and use VLC when needed."
        ),
        Triple(
            PlaybackEngine.MEDIA3,
            "ExoPlayer",
            "Use NikTV decoder fallback and recovery."
        ),
        Triple(
            PlaybackEngine.FLOW,
            "Flow",
            "Use Flow-inspired rendering and memory-aware buffering with NikTV controls."
        ),
        Triple(
            PlaybackEngine.VLC,
            "VLC",
            "Use hardware decoding with broad format compatibility."
        ),
        Triple(
            PlaybackEngine.MPV,
            "MPV",
            "Use an alternative player with a 32 MB packet buffer."
        )
    ).filter { it.first != PlaybackEngine.MPV || mpvSupportedSdk(android.os.Build.VERSION.SDK_INT) }

    if (compact) {
        val selectedDescription =
            engines.firstOrNull { it.first == selectedEngine }
                ?.third
                ?: "Choose the playback engine NikTV should use."

        CompactSettingsOptionRow(
            icon = Icons.Default.PlayCircle,
            title = "Playback engine",
            subtitle = selectedDescription,
            belowContent = {
                Spacer(Modifier.height(8.dp))
                SettingsChoiceRow(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 40.dp, end = 2.dp)
                ) {
                    engines.forEachIndexed {
                            index,
                            (engine, label, _) ->
                        val shape =
                            settingsChoiceShape(
                                index,
                                engines.size
                            )
                        val selected =
                            selectedEngine == engine
                        SettingsChoiceButton(
                            selected = selected,
                            onClick = {
                                setPlaybackEngine(engine)
                            },
                            modifier = Modifier
                                .then(
                                    if (selected) {
                                        Modifier.focusRequester(
                                            entryRequester
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .focusProperties {
                                    if (upRequester != null) {
                                        up = upRequester
                                    }
                                    down = downRequester
                                }
                                .remoteFocusFrame(shape),
                            shape = shape
                        ) {
                            Text(
                                label,
                                style =
                                    MaterialTheme.typography
                                        .labelLarge,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        )
    } else {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Used for Live TV, movies and episodes",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Auto learns compatibility per series. You can force a specific engine here.",
                color = Color.Gray
            )
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = 2
            ) {
                engines.forEach {
                        (engine, label, description) ->
                    val selected = selectedEngine == engine
                    Surface(
                        onClick = {
                            setPlaybackEngine(engine)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(min = 150.dp)
                            .remoteFocusFrame(
                                RoundedCornerShape(16.dp)
                            ),
                        shape = RoundedCornerShape(16.dp),
                        color =
                            if (selected) {
                                Color(0xFF351416)
                            } else {
                                Color(0xFF1A1F2E)
                            },
                        border = BorderStroke(
                            if (selected) 2.dp else 1.dp,
                            if (selected) {
                                Color(0xFFE50914)
                            } else {
                                Color(0xFF30384B)
                            }
                        )
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected,
                                onClick = null
                            )
                            Column(
                                Modifier.padding(start = 6.dp)
                            ) {
                                Text(
                                    label,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    description,
                                    style =
                                        MaterialTheme.typography
                                            .bodySmall,
                                    color = Color.Gray,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }
        }
    }

}

@Composable
internal fun AppearanceSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    requester: FocusRequester,
    upRequester: FocusRequester,
    downRequester: FocusRequester,
    valueText: String = "${(value * 100).toInt()}%",
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontWeight = FontWeight.Medium)
            Text(valueText, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .focusRequester(requester)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> {
                            upRequester.requestFocus()
                            true
                        }
                        Key.DirectionDown -> {
                            downRequester.requestFocus()
                            true
                        }
                        else -> false
                    }
                }
        )
    }
}

@Composable
internal fun ScheduleTimelineRow(
    entry: VideoAppearanceScheduleEntry,
    profiles: List<VideoAppearanceProfile>,
    canRemove: Boolean,
    onChange: (VideoAppearanceScheduleEntry) -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth().focusGroup(),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF1B2130),
        border = BorderStroke(1.dp, Color(0xFF30384B))
    ) {
        Column(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ScheduleTimeControl(
                    label = "Start",
                    minutes = entry.startMinutes,
                    modifier = Modifier.weight(1f),
                    onChange = { onChange(entry.copy(startMinutes = it)) }
                )
                ScheduleTimeControl(
                    label = "End",
                    minutes = entry.endMinutes,
                    modifier = Modifier.weight(1f),
                    onChange = { onChange(entry.copy(endMinutes = it)) }
                )
                ScheduleProfileControl(
                    profileId = entry.profileId,
                    profiles = profiles,
                    modifier = Modifier.weight(1.2f),
                    onChange = { onChange(entry.copy(profileId = it)) }
                )
                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.remoteFocusFrame(CircleShape)
                    ) { Icon(Icons.Default.DeleteOutline, "Remove time period") }
                }
            }
        }
    }
}

@Composable
internal fun ScheduleTimeControl(
    label: String,
    minutes: Int,
    modifier: Modifier = Modifier,
    onChange: (Int) -> Unit
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.Gray, style = MaterialTheme.typography.labelMedium)
        IconButton(
            onClick = { onChange((minutes - 15 + 1440) % 1440) },
            modifier = Modifier.remoteFocusFrame(CircleShape)
        ) { Icon(Icons.Default.Remove, "$label 15 minutes earlier") }
        Text(
            formatScheduleTime(minutes),
            Modifier.widthIn(min = 92.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            fontWeight = FontWeight.SemiBold
        )
        IconButton(
            onClick = { onChange((minutes + 15) % 1440) },
            modifier = Modifier.remoteFocusFrame(CircleShape)
        ) { Icon(Icons.Default.Add, "$label 15 minutes later") }
    }
}

@Composable
internal fun ScheduleProfileControl(
    profileId: String,
    profiles: List<VideoAppearanceProfile>,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit
) {
    val profile = profiles.firstOrNull { it.id == profileId } ?: profiles.first()
    val profileIndex = profiles.indexOf(profile)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(videoAppearanceIcon(profile.id), null, Modifier.size(22.dp), tint = Color(0xFFFF6973))
        IconButton(
            onClick = { onChange(profiles[(profileIndex - 1 + profiles.size) % profiles.size].id) },
            modifier = Modifier.remoteFocusFrame(CircleShape)
        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous schedule") }
        Text(profile.name, Modifier.widthIn(min = 112.dp), fontWeight = FontWeight.SemiBold)
        IconButton(
            onClick = { onChange(profiles[(profileIndex + 1) % profiles.size].id) },
            modifier = Modifier.remoteFocusFrame(CircleShape)
        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next schedule") }
    }
}

internal fun formatScheduleTime(minutes: Int): String {
    val normalized = (minutes % 1440 + 1440) % 1440
    val hour = normalized / 60
    val minute = normalized % 60
    val displayHour = (hour % 12).takeIf { it != 0 } ?: 12
    val period = if (hour < 12) "AM" else "PM"
    return "$displayHour:${minute.toString().padStart(2, '0')} $period"
}

private val LocalSettingsDestination =
    compositionLocalOf<SettingsDestination?> { null }

@Composable
internal fun SettingsDestinationRail(
    selected: SettingsDestination,
    onSelected: (SettingsDestination) -> Unit,
    requesters: Map<SettingsDestination, FocusRequester>,
    detailRequester: FocusRequester,
    modifier: Modifier = Modifier,
    onEnterContent: ((SettingsDestination) -> Unit)? = null
) {
    val samsung = LocalSamsungSettingsStyle.current
    val television = LocalSettingsTv.current
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode
    val showRemoteBorder = !samsung || television || inputMode == androidx.compose.ui.input.InputMode.Keyboard
    Surface(
        modifier = modifier,
        color = NikDesign.settingsBackground
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsDestination.entries.forEach { destination ->
                val isSelected = destination == selected
                val shape = RoundedCornerShape(10.dp)
                Surface(
                    onClick = { onSelected(destination) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .focusRequester(requesters.getValue(destination))
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight && onEnterContent != null) {
                                onEnterContent(destination)
                                true
                            } else false
                        }
                        .focusProperties {
                            right = detailRequester
                        }
                        .remoteFocusFrame(shape, drawBorder = showRemoteBorder)
                        .semantics {
                            role = Role.Tab
                            this.selected = isSelected
                        },
                    shape = shape,
                    color =
                        if (isSelected) {
                            if (samsung) NikDesign.samsungSettingsSurface else Color(0xFF3A1014)
                        } else {
                            Color.Transparent
                        },
                    border =
                        if (isSelected) {
                            BorderStroke(1.dp, if (samsung) Color.Transparent else Color(0xFFE50914))
                        } else {
                            BorderStroke(1.dp, Color.Transparent)
                        }
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            destination.icon(),
                            null,
                            Modifier.size(22.dp),
                            tint =
                                if (samsung) settingsCategoryColor(destination) else if (isSelected) {
                                    Color(0xFFFF6973)
                                } else {
                                    Color(0xFFB4B7BF)
                                }
                        )
                        Text(
                            destination.title,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight =
                                if (isSelected) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Medium
                                },
                            color =
                                if (isSelected) {
                                    Color.White
                                } else {
                                    Color(0xFFD4D6DA)
                                }
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "NikTV ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF686D76)
            )
        }
    }
}

@Composable
internal fun CompactSettingsOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    inlineTrailing: Boolean = false,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 12.dp,
    trailingContent: @Composable RowScope.() -> Unit = {},
    belowContent: @Composable ColumnScope.() -> Unit = {}
) {
    val tv = LocalSettingsTv.current
    val samsung = LocalSamsungSettingsStyle.current
    val rowId = settingsSearchId(LocalSettingsPage.current, title)
    val highlighted = actionFocusVisible(LocalSettingsHighlightedId.current == rowId)
    val searchTarget = if (samsung) Modifier.settingsFocusEntry(key = rowId) else Modifier
    BoxWithConstraints(searchTarget.then(modifier).fillMaxWidth().clip(NikDesign.settingsRowShape)
        .background(if (highlighted) NikDesign.samsungSettingsHighlight else Color.Transparent)) {
        val narrow = maxWidth < 520.dp
        Column(Modifier.fillMaxWidth().heightIn(min = if (tv) 68.dp else 60.dp)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(icon, null, Modifier.size(22.dp), tint = iconTint)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = SettingsTypography.title,
                        fontWeight = FontWeight.Medium, color = titleColor)
                    if (subtitle.isNotBlank()) Text(subtitle,
                        style = MaterialTheme.typography.bodySmall, color = subtitleColor)
                }
                if (!narrow || inlineTrailing) trailingContent()
            }
            if (narrow && !inlineTrailing) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically, content = trailingContent)
            belowContent()
        }
    }
}

@Composable
private fun ResponsiveSettingsOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    inlineTrailing: Boolean = false,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingContent: @Composable RowScope.() -> Unit = {}
) {
    CompactSettingsOptionRow(
        icon = icon, title = title, subtitle = subtitle, modifier = modifier, inlineTrailing = inlineTrailing,
        iconTint = iconTint, titleColor = titleColor, subtitleColor = subtitleColor,
        trailingContent = trailingContent
    )
}

@Composable
internal fun SettingsSection(
    title: String,
    page: SettingsPage = compactSettingsPageFor(title),
    content: @Composable ColumnScope.() -> Unit
) {
    if (LocalSettingsPage.current != page) return

    val danger = title == "Data & reset"

    Column(
        modifier = Modifier
            .widthIn(max = NikDesign.settingsContentWidth)
            .fillMaxWidth()
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (title != page.title && title !in setOf("Device & display", "Storage & refresh", "Data and sync", "Data & reset", "App updates")) {
            Text(title, Modifier.padding(horizontal = 4.dp), color = SettingsMuted,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            shape = if (LocalSamsungSettingsStyle.current) NikDesign.samsungSettingsGroupShape else NikDesign.settingsRowShape,
            color = if (danger) Color(0xFF171012) else if (LocalSamsungSettingsStyle.current) NikDesign.samsungSettingsSurface else SettingsSurface,
            border = if (LocalSamsungSettingsStyle.current) null else BorderStroke(
                1.dp, if (danger) Color(0xFF542229) else SettingsOutline
            )
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                content = content
            )
        }
    }
}

@Composable
internal fun SettingsValueRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    CompactSettingsOptionRow(icon = icon, title = label, subtitle = value)
}

@Composable
internal fun RowScope.ExpressiveBottomNavigationItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        if (selected) Color(0xFF4A171B) else Color(0xFF191B20),
        label = "navigationContainer"
    )
    val contentColor by animateColorAsState(
        if (selected) Color(0xFFFFA2A8) else Color(0xFFB4B7BF),
        label = "navigationContent"
    )
    Surface(
        onClick = onClick,
        modifier = modifier
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = if (selected) 2.dp else 0.dp
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, if (selected) null else label, Modifier.size(22.dp))
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally()
            ) {
                Text(
                    label,
                    Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyTorrentClubUrlSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var base by rememberSaveable { mutableStateOf("") }
    var backup by rememberSaveable { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        try {
            com.nikhil.niktv.torrent.MyTorrentClubPreferences.load(context)
            val saved = com.nikhil.niktv.torrent.MyTorrentClubPreferences.current
            if (base.isEmpty()) base = saved.baseUrl
            if (backup.isEmpty()) backup = saved.backupUrl
            ready = true
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true; message = "Could not load MyTorrentClub URLs." }
    }
    fun save(reset: Boolean) {
        if (saving || !ready) return
        // Capture the entered text without enforcing a URL format.
        val submittedBase = base
        val submittedBackup = backup
        val defaults = com.nikhil.niktv.torrent.MyTorrentClubUrls()
        val values = if (reset) defaults else
            com.nikhil.niktv.torrent.MyTorrentClubUrls(submittedBase, submittedBackup)
        saving = true
        scope.launch {
            try {
                com.nikhil.niktv.torrent.MyTorrentClubPreferences.save(context, values.baseUrl, values.backupUrl)
                if (reset && base == submittedBase) base = values.baseUrl
                if (reset && backup == submittedBackup) backup = values.backupUrl
                failed = false
                message = if (reset) "Default URLs restored." else "URLs saved. New searches use these addresses."
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { failed = true; message = error.message ?: "Could not save URLs." }
            finally { saving = false }
        }
    }
    SettingsSection("MyTorrentClub", page = SettingsPage.TORRENT_SOURCES) {
        SettingsGroupHeading("MyTorrentClub", "Website addresses for search and backup download sources. Applies to all profiles on this device.")
        if (ready) {
            val urlKeyboard = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done, showKeyboardOnFocus = false)
            SettingsTextEditRow("Base URL", base, { base = it; message = null },
                "Address used for searches and torrent details. Saved exactly as entered.", keyboardOptions = urlKeyboard)
            SettingsTextEditRow("Backup URL", backup, { backup = it; message = null },
                "Address used for optional web seeds. Can be left empty; saved exactly as entered.", keyboardOptions = urlKeyboard)
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NikTvSecondaryActionButton(onClick = { save(false) }, enabled = ready && !saving) {
                Text(if (saving) "Saving…" else "Save")
            }
            NikTvSecondaryActionButton(onClick = { save(true) }, enabled = ready && !saving) {
                Text("Restore defaults")
            }
        }
        message?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (failed) MaterialTheme.colorScheme.error else SettingsMuted) }
    }
}

@Composable
internal fun TmdbCredentialSettingsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var owner by remember { mutableStateOf(RemoteCredentials.owner(context)) }
    var repository by remember { mutableStateOf(RemoteCredentials.repository(context)) }
    var filePath by remember { mutableStateOf(RemoteCredentials.filePath(context)) }
    var tokenInput by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf<DevicePairing?>(null) }
    var pairingMessage by remember { mutableStateOf<String?>(null) }
    var pairAddress by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var pairingMode by remember { mutableStateOf("Nearby") }
    var relayUrl by remember { mutableStateOf(RemotePairing.relay(context)) }
    var remoteSession by remember { mutableStateOf<RemotePairingSession?>(null) }
    var inviteLink by remember { mutableStateOf("") }
    var pendingRemoteApproval by remember { mutableStateOf<RemotePairingSession?>(null) }
    var remoteJob by remember { mutableStateOf<Job?>(null) }
    var manualPackage by remember { mutableStateOf<String?>(null) }
    var manualCode by remember { mutableStateOf("") }
    var importedPackage by remember { mutableStateOf<String?>(null) }
    var importCode by remember { mutableStateOf("") }
    var manualBusy by remember { mutableStateOf(false) }
    val incomingInvite = PairingInvites.pending
    LaunchedEffect(incomingInvite) {
        incomingInvite?.let {
            if (it.remote != null) {
                pairingMode = "Remote"
                relayUrl = it.remote.relay
                inviteLink = it.remote.inviteUri
            } else {
                pairingMode = "Nearby"
                pairAddress = it.address
                pairPort = it.port
                pairCode = it.code
            }
            PairingInvites.clear()
        }
    }
    var pairingBusy by remember { mutableStateOf(false) }
    var paired by remember { mutableStateOf(RemoteCredentials.configured(context)) }
    var syncing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val values = RemoteCredentials.values
    val updatedAt = RemoteCredentials.lastUpdatedAt
    val fileExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) { manualPackage = null; manualCode = "" }
        else {
            val encrypted = manualPackage
            if (encrypted != null) scope.launch {
                runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(encrypted.toByteArray(Charsets.UTF_8)) }
                            ?: error("Could not write the pairing file.")
                    }
                }.onSuccess { pairingMessage = "Encrypted pairing file saved. Send the file and code separately." }
                    .onFailure { pairingMessage = it.message ?: "Could not save pairing file." }
                manualPackage = null
            }
        }
    }
    val fileImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (output.size() <= 32_768) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                        val bytes = output.toByteArray()
                        require(bytes.size <= 32_768) { "Pairing file is too large." }
                        String(bytes, Charsets.UTF_8)
                    } ?: error("Could not read the pairing file.")
                }
            }.onSuccess { importedPackage = it; pairingMessage = "Encrypted file selected. Enter its separate code to import." }
                .onFailure { pairingMessage = it.message ?: "Could not read pairing file." }
        }
    }
    DisposableEffect(Unit) { onDispose { pairing?.close(); remoteJob?.cancel() } }
    pendingRemoteApproval?.let { request ->
        ProjectCardConfirmationDialog(
            title = "Approve remote device?",
            message = "Confirm request ${request.id} is displayed on your other device. This sends an encrypted copy of this device's GitHub read token and private repository settings through ${request.relay}. The other device will then have the same repository access.",
            confirmLabel = "Approve device",
            close = { pendingRemoteApproval = null },
            confirm = {
                pendingRemoteApproval = null
                pairingBusy = true
                pairingMessage = null
                scope.launch {
                    runCatching { RemotePairing.approve(context, request) }
                        .onSuccess { inviteLink = ""; pairingMessage = "Remote device approved. Waiting for it to receive the configuration." }
                        .onFailure { pairingMessage = it.message ?: "Could not approve remote pairing." }
                    pairingBusy = false
                }
            }
        )
    }

    SettingsSection("Private configuration") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Read a private GitHub repository. The token and NikTV values " +
                    "are encrypted on this device. Cached values are used immediately and refreshed every 24 hours.",
                style = MaterialTheme.typography.bodyMedium
            )
            TvSafeSettingsTextField(
                value = owner,
                onValueChange = { owner = it },
                icon = Icons.Default.Person,
                title = "GitHub owner",
                subtitle = "Account that owns the private repository",
                placeholder = "nikhilmenghani"
            )
            TvSafeSettingsTextField(
                value = repository,
                onValueChange = { repository = it },
                icon = Icons.Default.Folder,
                title = "Private GitHub repository",
                subtitle = "Enter the repository name",
                placeholder = "myenv"
            )
            TvSafeSettingsTextField(
                value = filePath,
                onValueChange = { filePath = it },
                icon = Icons.Default.Description,
                title = "Configuration file",
                subtitle = "Enter the file name in the repository (for example .env)",
                placeholder = ".env"
            )
            TvSafeSettingsTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                icon = Icons.Default.Key,
                title = "GitHub read token",
                subtitle = if (RemoteCredentials.configured(context))
                    "Stored securely on this device · leave blank to keep it"
                else "Enter once, or use the token saved for GitHub backups",
                placeholder = if (RemoteCredentials.configured(context)) "••••••••••••  Saved token" else null,
                password = true
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvSecondaryActionButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val pasted = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                        if (pasted.isBlank()) {
                            message = "Clipboard is empty. Copy the token on this device, then try again."
                        } else {
                            tokenInput = pasted
                            message = "Token pasted. Select Save and sync to store it securely."
                        }
                    },
                    enabled = !syncing
                ) { Text("Paste token") }
                NikTvSecondaryActionButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        syncing = true
                        message = null
                        scope.launch {
                            try {
                                RemoteCredentials.saveConnection(context, tokenInput, owner, repository, filePath)
                                paired = true
                                tokenInput = ""
                                RemoteCredentials.refresh(context, force = true)
                                message = "Configuration synced. Open Portals in Settings to enable the preconfigured portals."
                            } catch (failure: Exception) {
                                message = failure.message ?: "Could not sync configuration"
                            } finally {
                                syncing = false
                            }
                        }
                    },
                    enabled = !syncing
                ) { Text(if (syncing) "Syncing…" else "Save and sync") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                if (updatedAt > 0L) "Last sync: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(updatedAt))}"
                else "Last sync: never",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "After syncing, open Portals in Settings and turn on the preconfigured portals you want to use.",
                style = MaterialTheme.typography.bodySmall
            )
            SettingsValueRow(Icons.Default.Key, "TMDB", if (values["NIKTV_TMDB_API_KEY"].isNullOrBlank() && values["NIKTV_TMDB_READ_ACCESS_TOKEN"].isNullOrBlank()) "Not configured" else "Available")
            SettingsValueRow(Icons.Default.Subtitles, "OpenSubtitles", if (values["OPEN_SUBTITLES_KEY"].isNullOrBlank()) "Not configured" else "Available")
        }
    }
    SettingsSection("Pair devices") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Pairing transfers private configuration once. It does not transfer watch history or backups.",
                style = MaterialTheme.typography.bodyMedium)
            PairingModeSelector(pairingMode) { pairingMode = it }
            if (!RemoteCredentials.canPairDevices(context)) {
                if (paired) Text("This paired device can receive an updated configuration but cannot approve another device.",
                    style = MaterialTheme.typography.bodySmall)
                if (pairingMode == "Nearby") {
                Text("Nearby device", style = MaterialTheme.typography.titleMedium)
                Text("Connect both devices to the same local network.", style = MaterialTheme.typography.bodySmall)
                NikTvSecondaryActionButton(onClick = {
                    pairingMessage = null
                    scope.launch {
                        runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DevicePairing.start() } }
                            .onSuccess { session ->
                                pairing = session
                                pairingMessage = "Enter this address, port and code on the configured device. Expires in 3 minutes."
                                scope.launch {
                                    runCatching { session.receive(context) }
                                        .onSuccess {
                                            paired = true
                                            pairingMessage = if (runCatching { RemoteCredentials.refresh(context, force = true) }.isSuccess) {
                                                "Device paired and configuration synced."
                                            } else {
                                                "Device paired. Select Save and sync to retry the GitHub refresh."
                                            }
                                        }
                                        .onFailure { pairingMessage = it.message ?: "Pairing failed or timed out." }
                                    pairing = null
                                }
                            }.onFailure { pairingMessage = it.message ?: "Could not start pairing." }
                    }
                }, enabled = pairing == null) { Text("Receive configuration") }
                pairing?.let { session ->
                    PairingQr(session.inviteUri)
                    Text("Address: ${session.address}")
                    Text("Port: ${session.port}")
                    Text("One-time code: ${session.code}")
                    NikTvSecondaryActionButton(onClick = { session.close(); pairing = null; pairingMessage = "Pairing cancelled." }) {
                        Text("Cancel pairing")
                    }
                }
                }
                if (pairingMode == "Remote") {
                Text("Remote device", style = MaterialTheme.typography.titleMedium)
                TvSafeSettingsTextField(relayUrl, { relayUrl = it }, Icons.Default.Cloud,
                    "Pairing relay URL", "HTTPS address of your NikTV pairing relay", placeholder = "https://pair.example.com")
                NikTvSecondaryActionButton(onClick = {
                    pairingBusy = true
                    pairingMessage = "Creating remote pairing request…"
                    scope.launch {
                        runCatching { RemotePairing.create(context, relayUrl) }
                            .onSuccess { session ->
                                remoteSession = session
                                pairingMessage = "Share this link or QR code with the configured device. Keep this screen open for up to 15 minutes."
                                remoteJob = scope.launch {
                                    runCatching { RemotePairing.await(context, session) }
                                        .onSuccess {
                                            paired = true
                                            pairingMessage = if (runCatching { RemoteCredentials.refresh(context, force = true) }.isSuccess)
                                                "Remote pairing complete and configuration synced."
                                            else "Remote pairing complete. Select Save and sync to retry GitHub."
                                        }.onFailure { if (remoteSession == session) pairingMessage = it.message ?: "Remote pairing failed." }
                                    remoteSession = null
                                }
                            }.onFailure { pairingMessage = it.message ?: "Could not reach pairing relay." }
                        pairingBusy = false
                    }
                }, enabled = !pairingBusy && remoteSession == null && relayUrl.isNotBlank()) {
                    Text(if (pairingBusy) "Starting…" else "Request remote pairing")
                }
                remoteSession?.let { session ->
                    PairingQr(session.inviteUri)
                    Text("Request ID: ${session.id}", style = MaterialTheme.typography.bodyMedium)
                    Text("Pairing link: ${session.inviteUri}", style = MaterialTheme.typography.bodySmall)
                    NikTvSecondaryActionButton(onClick = {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, session.inviteUri)
                        }
                        context.startActivity(Intent.createChooser(share, "Send NikTV pairing link"))
                    }) { Text("Share pairing link") }
                    NikTvSecondaryActionButton(onClick = {
                        remoteJob?.cancel()
                        remoteSession = null
                        scope.launch { RemotePairing.cancel(session) }
                        pairingMessage = "Remote pairing cancelled."
                    }) { Text("Cancel remote pairing") }
                }
                }
                if (pairingMode == "File") {
                Text("Encrypted file", style = MaterialTheme.typography.titleMedium)
                NikTvSecondaryActionButton(onClick = {
                    fileImportLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                }) { Text("Select pairing file") }
                importedPackage?.let {
                    TvSafeSettingsTextField(importCode, { importCode = it }, Icons.Default.Key,
                        "File unlock code", "Get this separately from the configured device", password = true)
                    Text("Importing replaces this device's current private configuration.", style = MaterialTheme.typography.bodySmall)
                    NikTvSecondaryActionButton(onClick = {
                        manualBusy = true
                        pairingMessage = null
                        scope.launch {
                            runCatching {
                                val configuration = PairingCrypto.open(it, importCode)
                                RemoteCredentials.savePairedConnection(context, configuration)
                            }.onSuccess {
                                paired = true
                                importedPackage = null
                                importCode = ""
                                pairingMessage = if (runCatching { RemoteCredentials.refresh(context, force = true) }.isSuccess)
                                    "Configuration imported and synced."
                                else "Configuration imported. Select Save and sync to retry GitHub."
                            }.onFailure { pairingMessage = it.message ?: "Could not import pairing file." }
                            manualBusy = false
                        }
                    }, enabled = !manualBusy && importCode.isNotBlank()) { Text("Import configuration") }
                }
                }
            } else {
                Text("This device entered the GitHub token manually and can approve another device.",
                    style = MaterialTheme.typography.bodySmall)
                if (pairingMode == "Nearby") {
                Text("Nearby device", style = MaterialTheme.typography.titleMedium)
                TvSafeSettingsTextField(pairAddress, { pairAddress = it }, Icons.Default.Wifi,
                    "New device address", "Shown on the receiving device")
                TvSafeSettingsTextField(pairPort, { pairPort = it }, Icons.Default.Numbers,
                    "Pairing port", "Shown on the receiving device")
                TvSafeSettingsTextField(pairCode, { pairCode = it }, Icons.Default.Key,
                    "One-time code", "Shown on the receiving device", password = true)
                NikTvSecondaryActionButton(onClick = {
                    pairingBusy = true
                    pairingMessage = null
                    scope.launch {
                        runCatching { DevicePairing.send(context, pairAddress, pairPort.toIntOrNull() ?: 0, pairCode) }
                            .onSuccess { pairCode = ""; pairingMessage = "Configuration sent to the new device." }
                            .onFailure { pairingMessage = it.message ?: "Could not pair the device." }
                        pairingBusy = false
                    }
                }, enabled = !pairingBusy && pairAddress.isNotBlank() && pairPort.isNotBlank() && pairCode.isNotBlank()) {
                    Text(if (pairingBusy) "Pairing…" else "Approve new device")
                }
                }
                if (pairingMode == "Remote") {
                Text("Remote device", style = MaterialTheme.typography.titleMedium)
                TvSafeSettingsTextField(inviteLink, { inviteLink = it }, Icons.Default.Link,
                    "Remote pairing link", "Scan the other device's QR code or paste its link")
                NikTvSecondaryActionButton(onClick = {
                    runCatching { RemotePairing.parseInvite(inviteLink) }
                        .onSuccess { pendingRemoteApproval = it }
                        .onFailure { pairingMessage = it.message ?: "Invalid pairing link." }
                }, enabled = !pairingBusy && inviteLink.isNotBlank()) { Text("Approve remote device") }
                }
                if (pairingMode == "File") {
                Text("Encrypted file", style = MaterialTheme.typography.titleMedium)
                NikTvSecondaryActionButton(onClick = {
                    runCatching {
                        val code = PairingCrypto.newSecret()
                        val encrypted = PairingCrypto.seal(RemoteCredentials.pairingConfiguration(context), code,
                            System.currentTimeMillis() + 24 * 60 * 60 * 1000L)
                        manualCode = code
                        manualPackage = encrypted
                        fileExportLauncher.launch("niktv-pairing.json")
                    }.onFailure { pairingMessage = it.message ?: "Could not create pairing file." }
                }) { Text("Create encrypted pairing file") }
                if (manualCode.isNotBlank()) {
                    Text("File unlock code: $manualCode", style = MaterialTheme.typography.bodyMedium)
                    Text("Send this code separately from the file. The file expires in 24 hours.",
                        style = MaterialTheme.typography.bodySmall)
                }
                }
            }
            pairingMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun PairingModeSelector(selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Nearby", "Remote", "File").forEach { mode ->
            val content: @Composable RowScope.() -> Unit = { Text(mode, maxLines = 1) }
            if (selected == mode) {
                NikTvPrimaryActionButton(onClick = { onSelect(mode) }, modifier = Modifier.weight(1f), content = content)
            } else {
                NikTvSecondaryActionButton(onClick = { onSelect(mode) }, modifier = Modifier.weight(1f), content = content)
            }
        }
    }
}

@Composable
private fun PairingQr(link: String) {
    val bitmap = remember(link) {
        val bits = com.google.zxing.qrcode.QRCodeWriter().encode(
            link, com.google.zxing.BarcodeFormat.QR_CODE, 280, 280
        )
        Bitmap.createBitmap(280, 280, Bitmap.Config.ARGB_8888).also { image ->
            for (y in 0 until 280) for (x in 0 until 280) {
                image.setPixel(x, y, if (bits[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
    }
    Image(bitmap.asImageBitmap(), "Scan pairing link with the configured device", Modifier.size(220.dp))
}

internal fun String.credentialDiagnosticValue(revealed: Boolean): String = when {
    isBlank() -> "Not embedded in this build"
    revealed -> this
    length <= 8 -> "Embedded · ${"•".repeat(length)}"
    else -> "Embedded · ${take(4)}${"•".repeat(8)}${takeLast(4)} · $length characters"
}

internal fun CatalogType.icon() = when (this) { CatalogType.LIVE_TV -> Icons.Default.LiveTv; CatalogType.MOVIES -> Icons.Default.Movie; CatalogType.SERIES -> Icons.Default.VideoLibrary; CatalogType.RADIO -> Icons.Default.Radio }
internal fun CatalogType.favoriteKind() = when (this) {
    CatalogType.LIVE_TV, CatalogType.RADIO -> FavoriteKind.CHANNEL
    CatalogType.MOVIES -> FavoriteKind.MOVIE
    CatalogType.SERIES -> FavoriteKind.SERIES
}
internal fun PortalType.displayName() = when (this) { PortalType.STALKER -> "Stalker / MAG"; PortalType.XTREAM -> "Xtream Codes" }
internal fun String.isAuthorizationFailureText() =
    contains("Authorization failed", ignoreCase = true) || contains("HTTP status: 401") || contains("HTTP status: 403")
internal fun CatalogType.itemLabel(count: Int) = when (this) {
    CatalogType.LIVE_TV -> if (count == 1) "channel" else "channels"
    CatalogType.MOVIES -> if (count == 1) "movie" else "movies"
    CatalogType.SERIES -> if (count == 1) "series" else "series"
    CatalogType.RADIO -> if (count == 1) "station" else "stations"
}
internal fun FavoriteKind.sectionTitle() = when (this) {
    FavoriteKind.CHANNEL -> "Channels"
    FavoriteKind.MOVIE -> "Movies"
    FavoriteKind.SERIES -> "Series"
    FavoriteKind.EPISODE -> "Episodes"
}
internal fun FavoriteKind.mediaTypeLabel() = when (this) {
    FavoriteKind.CHANNEL -> "Live TV"
    FavoriteKind.MOVIE -> "Movie"
    FavoriteKind.SERIES -> "Series"
    FavoriteKind.EPISODE -> "Episode"
}
internal fun String.episodeNumberFromTitle(): Int? {
    val patterns = listOf(
        Regex("(?i)S\\d+[ ._-]*E(?:P(?:ISODE)?)?[ ._-]*(\\d+)"),
        Regex("(?i)\\bEP(?:ISODE)?[ ._:-]*(\\d+)"),
        Regex("(?i)\\bE[ ._:-]*(\\d+)"),
        Regex("\\b(\\d+)\\b")
    )
    return patterns.firstNotNullOfOrNull { pattern ->
        pattern.findAll(this).lastOrNull()?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
}

internal fun MediaItem.actionEpisodeLabel(): String {
    val season = seasonNumber ?: title.seasonNumberFromTitle()
    val episode = episodeNumber ?: title.episodeNumberFromTitle()
    return when {
        season != null && episode != null -> "S$season · Episode $episode"
        episode != null -> "Episode $episode"
        else -> title.replace(Regex("[,.|]\\s*\\d{4}[-/]\\d{1,2}.*$"), "")
            .trim().ifBlank { title }.take(28).trimEnd('.', ',', '-', ' ')
    }
}

@Composable
internal fun BackupSettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    SettingsControlRow(title, description = subtitle, onClick = onClick, enabled = enabled)
}
