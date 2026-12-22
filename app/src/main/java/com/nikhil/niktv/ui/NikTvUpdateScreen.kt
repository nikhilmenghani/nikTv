package com.nikhil.niktv.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.update.*

/** Null keeps the original device preference for unmanaged profiles. */
internal val LocalManagedUpdateEnforcement = compositionLocalOf<Boolean?> { null }

internal fun managedUpdateDescription(required: Boolean) = if (required)
    "Required by Admin for at least one profile enabled on this device."
else "Optional for all profiles enabled on this device. Managed by Admin."

/** One recovery-capable update panel for startup, profiles and Settings. */
@Composable
internal fun MandatoryNikTvUpdateScreen(
    checking: Boolean, update: UpdateInfo?, downloadState: UpdateDownloadState,
    enforcementEnabled: Boolean, setEnforcementEnabled: (Boolean) -> Unit,
    downloadUpdate: ((UpdateInfo) -> Unit)? = null, installUpdate: (() -> Unit)? = null,
    onLater: (() -> Unit)? = null, cancelUpdate: (() -> Unit)? = null,
    embedded: Boolean = false, onSaveApk: (() -> Unit)? = null, externalError: String? = null,
    onSkipCheck: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val managed = LocalManagedUpdateEnforcement.current
    var showSkip by remember(checking) { mutableStateOf(false) }
    LaunchedEffect(checking, onSkipCheck != null) {
        if (checking && onSkipCheck != null) {
            kotlinx.coroutines.delay(3_000L)
            showSkip = true
        }
    }
    val actionRequester = remember(checking) { FocusRequester() }
    val settingsRequester = remember { FocusRequester() }
    val enforcementRequester = remember { FocusRequester() }
    var restoreSettings by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    val windowActive = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(restoreSettings, settingsOpen, windowActive) {
        if (restoreSettings && !settingsOpen && windowActive && runCatching { settingsRequester.requestFocus() }.getOrDefault(false))
            restoreSettings = false
    }
    BackHandler { onLater?.invoke() }
    val total = when (downloadState) {
        is UpdateDownloadState.Downloading -> downloadState.totalBytes
        is UpdateDownloadState.Paused -> downloadState.totalBytes
        else -> null
    }?.takeIf { it > 0 } ?: update?.totalBytes?.takeIf { it > 0 }
    val downloaded = when (downloadState) {
        is UpdateDownloadState.Downloading -> downloadState.bytesDownloaded
        is UpdateDownloadState.Paused -> downloadState.bytesDownloaded
        else -> 0L
    }
    val actualPercent = downloadPercent(downloaded, total)
    val percent = if (downloadState is UpdateDownloadState.Downloading && actualPercent != null)
        steppedUpdatePercent(downloadState.downloadId, actualPercent) else actualPercent
    val downloading = downloadState is UpdateDownloadState.Downloading
    val transferring = downloading || downloadState is UpdateDownloadState.Paused
    val installing = downloadState is UpdateDownloadState.Installing
    val ready = downloadState is UpdateDownloadState.Ready || downloadState is UpdateDownloadState.InstallerLaunched
    val problem = actionError ?: externalError ?: (downloadState as? UpdateDownloadState.Failed)?.message
    val status = when {
        checking -> "Checking for updates…"
        problem != null -> "Download needs attention"
        downloading -> "Downloading"
        downloadState is UpdateDownloadState.Queued -> "Waiting to start"
        downloadState is UpdateDownloadState.Paused -> "Download paused"
        installing -> "Opening installer…"
        ready -> "Ready to install"
        else -> "Ready to download"
    }
    val guidance = when {
        problem != null -> problem
        downloadState is UpdateDownloadState.Paused -> downloadState.reason + " Tap Retry download to restart manually."
        downloadState is UpdateDownloadState.Queued -> "Android has queued this download. If it does not start, select Download now."
        downloadState is UpdateDownloadState.Ready && downloadState.awaitingUnknownSourcesPermission ->
            "Allow NikTV to install apps on the next Android screen, then return and select Install update."
        installing || ready -> "Android will ask you to confirm installation."
        checking && showSkip -> "You can skip the wait. The check will continue in the background."
        checking -> "Looking for the latest version of NikTV."
        downloading -> "Your download continues in the background."
        else -> "Download & Install uses NikTV’s update cache. No storage permission is needed."
    }
    val primaryLabel = when {
        downloading -> "Cancel download"
        installing -> "Opening installer…"
        downloadState is UpdateDownloadState.Ready && downloadState.awaitingUnknownSourcesPermission -> "Allow installation"
        ready -> "Install update"
        downloadState is UpdateDownloadState.Queued -> "Download now"
        downloadState is UpdateDownloadState.Paused || downloadState is UpdateDownloadState.Failed -> "Retry download"
        else -> "Download & Install"
    }
    val shape = RoundedCornerShape(10.dp)
    Surface(if (embedded) Modifier.fillMaxWidth() else Modifier.fillMaxSize(), color = Color.Transparent) {
        BoxWithConstraints((if (embedded) Modifier.fillMaxWidth() else Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF090D14), Color(0xFF141C29))))
            .statusBarsPadding().navigationBarsPadding().padding(16.dp)), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = maxHeight)
                .onPreviewKeyEvent {
                    // A user can navigate before the dialog's window-focus callback.
                    // Do not let the deferred return override that newer selection.
                    if (!settingsOpen && it.type == KeyEventType.KeyDown) restoreSettings = false
                    false
                }
                .initialFocusEntry(actionRequester, enabled = !checking && update != null),
                shape = RoundedCornerShape(20.dp), color = if (embedded) Color.Transparent else Color(0xFF1D222D),
                border = if (embedded) null else BorderStroke(1.dp, Color(0xFF3C4554))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(Modifier.size(44.dp), shape = RoundedCornerShape(12.dp), color = Color(0xFF45202D)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.SystemUpdateAlt, null, Modifier.size(24.dp), tint = Color(0xFFFF7B8C))
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(if (checking) "Checking for updates…" else if (onLater != null) "Update available" else "Update required",
                                color = Color.White, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
                            if (!checking && update != null) Text("NikTV ${BuildConfig.VERSION_NAME} → ${update.version}", color = Color(0xFFBFC9D9),
                                fontSize = 14.sp, lineHeight = 20.sp)
                        }
                        if (onLater != null) TileSheetCloseButton(onLater, label = if (embedded) "Later" else "Back to profiles", size = 40.dp)
                    }
                    HorizontalDivider(color = Color(0xFF343E4C))
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!checking) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(status, Modifier.weight(1f), color = if (problem != null) Color(0xFFFFC277) else Color.White,
                                style = MaterialTheme.typography.titleSmall)
                            if (transferring && percent != null) Text("$percent%", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            else if (!transferring && total != null) Text("APK size: ${formatDownloadBytes(total)}",
                                color = Color(0xFFADB8C9), style = MaterialTheme.typography.bodySmall)
                        }
                        if (checking || downloading || downloadState is UpdateDownloadState.Queued || downloadState is UpdateDownloadState.Paused) {
                            val bar = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(6.dp))
                            if (percent != null && (downloading || downloadState is UpdateDownloadState.Paused))
                                LinearProgressIndicator(progress = { percent / 100f }, modifier = bar,
                                    color = Color(0xFFE50925), trackColor = Color(0xFF343E4C), gapSize = 0.dp, drawStopIndicator = {})
                            else LinearProgressIndicator(modifier = bar, color = Color(0xFFE50925), trackColor = Color(0xFF343E4C), gapSize = 0.dp)
                        }
                        if (transferring)
                            Text(updateDownloadSizeText(downloaded, total), color = Color(0xFFCCD4E0), style = MaterialTheme.typography.bodySmall)
                        Text(guidance, color = if (problem != null) Color(0xFFFFC277) else Color(0xFFADB8C9),
                            style = MaterialTheme.typography.bodySmall)
                        if (problem != null) CopyErrorDiagnostics(problem, "App update")
                        if (problem != null && onSaveApk != null && !AppUpdates.canWritePublicDownloads(context)) {
                            NikTvTextActionButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"))) }) { Text("Open Android app settings") }
                        }
                    }
                    if (checking && showSkip && onSkipCheck != null) {
                        NikTvSecondaryActionButton(onClick = onSkipCheck,
                            modifier = Modifier.fillMaxWidth().focusRequester(actionRequester).initialFocusEntry(actionRequester)) {
                            Text("Skip")
                        }
                    }
                    if (!checking && update != null) {
                        // Keep one focus target across transfer state changes, including Cancel.
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val button = Modifier.weight(1f).heightIn(min = 46.dp).fillMaxHeight()
                            val inset = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            NikTvActionSurface(onClick = {
                                actionError = null
                                runCatching {
                                    when {
                                        installing -> Unit // Keep the focused node mounted while Android opens.
                                        downloading -> if (cancelUpdate != null) cancelUpdate() else AppUpdates.cancelDownload(context)
                                        ready -> if (installUpdate != null) installUpdate() else AppUpdates.install(context)
                                        else -> if (downloadUpdate != null) downloadUpdate(update) else AppUpdates.downloadAndInstall(context, update)
                                    }
                                }.onFailure { actionError = it.message ?: "Could not complete the update action. Try again." }
                            }, modifier = button.focusRequester(actionRequester), enabled = true, shape = shape,
                                emphasis = if (downloading) NikTvActionEmphasis.SECONDARY else NikTvActionEmphasis.PRIMARY,
                                minHeight = 34.dp, contentPadding = inset) {
                                Text(primaryLabel, fontSize = 13.sp, lineHeight = 17.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                            NikTvSecondaryActionButton(onClick = { restoreSettings = true; settingsOpen = true },
                                modifier = button.focusRequester(settingsRequester), shape = shape, contentPadding = inset) {
                                Text("Update settings", fontSize = 13.sp, lineHeight = 17.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                    }
                    onSaveApk?.let { save -> NikTvTextActionButton(onClick = save, modifier = Modifier.fillMaxWidth()) { Text("Save APK to Downloads") } }
                    if (onLater == null && !checking) Text("Install the latest version to continue.", color = Color(0xFF8895A8),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (settingsOpen) NikChoiceSheet(onDismissRequest = { settingsOpen = false }, title = { Text("Update settings") }, text = {
        if (managed != null) Text(managedUpdateDescription(managed))
        else SettingsControlRow("Require updates before using NikTV", checked = enforcementEnabled,
            description = "Turn off to continue without installing an available update.", modifier = Modifier.focusRequester(enforcementRequester)
                .initialFocusEntry(enforcementRequester), onToggle = { enabled -> setEnforcementEnabled(enabled); if (!enabled) settingsOpen = false })
    }, closeModifier = if (managed != null)
        Modifier.focusRequester(enforcementRequester).initialFocusEntry(enforcementRequester) else Modifier)
}

/** Android reports in bursts. Only interpolate between confirmed samples. */
@Composable
internal fun steppedUpdatePercent(id: Long, target: Int): Int {
    var displayed by remember(id) { mutableIntStateOf(target) }
    LaunchedEffect(id, target) {
        val gap = target - displayed
        if (gap <= 1) displayed = target
        else {
            val stepMs = (650L / gap).coerceIn(16L, 90L)
            while (displayed < target) {
                displayed++
                if (displayed < target) kotlinx.coroutines.delay(stepMs)
            }
        }
    }
    return minOf(displayed, target)
}
