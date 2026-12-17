package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.PortalProfile
import com.nikhil.niktv.model.CatalogType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
internal fun CatalogProfileSettings(
    profiles: List<PortalProfile>,
    active: PortalProfile?,
    onProfileSelected: (PortalProfile) -> Unit = {}
) {
    val page = LocalSettingsPage.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedId by remember(profiles) {
        mutableStateOf(
            CatalogScanPreferences.selectedProfileId(context)
                ?.takeIf { saved -> profiles.any { CatalogScanPreferences.id(it) == saved } }
                ?: active?.let(CatalogScanPreferences::id)
        )
    }
    val profile = profiles.firstOrNull { CatalogScanPreferences.id(it) == selectedId } ?: active ?: profiles.firstOrNull()
    if (profile == null) return
    val id = CatalogScanPreferences.id(profile)
    val restoreRevision by remember { CatalogOperations.observe(context, CatalogOperations.RESTORE) }.collectAsState(0L)
    val restoredAt = remember(id, restoreRevision) { CatalogScanPreferences.restoredAt(context, id) }
    var restoredCursor by remember(id, restoreRevision) {
        mutableIntStateOf(CatalogScanPreferences.restoredCursor(context, id))
    }
    val restoredType = listOf(CatalogType.LIVE_TV, CatalogType.MOVIES, CatalogType.SERIES).getOrNull(restoredCursor)
    LaunchedEffect(id, restoreRevision, restoredAt) {
        if (restoredAt > 0L) {
            val corrected = withContext(Dispatchers.IO) {
                CatalogRepository(context).resumeScanIndex(profile)
            }
            if (corrected != restoredCursor) {
                CatalogScanPreferences.restoredCursor(context, id, corrected)
                restoredCursor = corrected
            }
        }
    }
    LaunchedEffect(id) {
        if (CatalogScanPreferences.selectedProfileId(context) == null) {
            CatalogScanPreferences.selectedProfileId(context, id)
        }
    }
    var chooseProfile by remember { mutableStateOf(false) }
    val portalEntry = remember { FocusRequester() }
    var hours by remember(id) { mutableIntStateOf(CatalogScanPreferences.hours(context, id)) }
    var checkpoints by remember(id) { mutableStateOf<List<CatalogCheckpointFile>?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    var message by remember(id) { mutableStateOf<String?>(null) }
    var selectedCheckpoint by remember(id) { mutableStateOf<CatalogCheckpointFile?>(null) }
    var confirmRefreshAll by remember(id) { mutableStateOf(false) }
    BackupSettingsActionRow(Icons.Default.AccountCircle, "Portal · ${profile.displayName}",
        "All catalog actions below apply to this portal until you change it.", onClick = { chooseProfile = true })
    NikMenuSheet(chooseProfile, { chooseProfile = false }, title = "Choose catalog portal",
        initialFocus = portalEntry.takeIf { profiles.isNotEmpty() }) {
        profiles.forEach { entry -> key(CatalogScanPreferences.id(entry)) {
            val selected = CatalogScanPreferences.id(entry) == id
            NikDropdownMenuItem(text = { Text(entry.name) }, onClick = {
                selectedId = CatalogScanPreferences.id(entry)
                CatalogScanPreferences.selectedProfileId(context, selectedId!!)
                onProfileSelected(entry)
                chooseProfile = false
            }, selected = selected,
                trailingIcon = { if (selected) Icon(Icons.Default.Check, "Selected") },
                modifier = if (selected || profiles.none { CatalogScanPreferences.id(it) == id } && entry == profiles.first())
                    Modifier.focusRequester(portalEntry) else Modifier)
        } }
    }
    if (confirmRefreshAll) ProjectCardConfirmationDialog(
        title = "Refresh all ${profile.displayName} media?",
        message = "Refresh all starts again with Live TV and revisits every provider page for Live TV, Movies and Series. Existing records remain available while it runs. Use a media-type Resume action when you only want to continue saved progress.",
        confirmLabel = "Refresh all",
        close = { confirmRefreshAll = false },
        confirm = {
            confirmRefreshAll = false
            SearchMetadataSyncScheduler.fullScan(context, profile)
        }
    )
    if (page == SettingsPage.CATALOG_UPDATES) CatalogOperationPanel(CatalogOperations.scan(id), "Catalog scan", onStart = {
        SearchMetadataSyncScheduler.refresh(context, profile, resume = true)
    }, onRetry = { SearchMetadataSyncScheduler.retryQueued(context, profile) },
        onCheckUpdates = { SearchMetadataSyncScheduler.checkForUpdates(context, profile) },
        onFullScan = { confirmRefreshAll = true },
        onRestoredResume = if (restoredAt > 0L && restoredType != null) ({
            SearchMetadataSyncScheduler.resumeRestored(context, profile)
        }) else null,
        restoredResumeLabel = restoredType?.let { "Resume ${it.title}" } ?: "Resume backup") {
        SearchMetadataSyncScheduler.refresh(context, profile, resume = true)
    }
    if (page == SettingsPage.CATALOG_MEDIA_TYPES) CatalogTypeUpdatePanels(
        profile = profile,
        onCheck = { type -> SearchMetadataSyncScheduler.checkForUpdates(context, profile, type) },
        onResume = { type -> SearchMetadataSyncScheduler.resumeType(context, profile, type) },
        onRefresh = { type -> SearchMetadataSyncScheduler.refreshType(context, profile, type) },
        onAppend = { type -> SearchMetadataSyncScheduler.appendType(context, profile, type) }
    )
    if (page == SettingsPage.CATALOG_TOOLS) CatalogDatabasePanel(profile)
    if (page == SettingsPage.CATALOG_UPDATES) {
        SettingsPickerRow("Automatic catalog updates", listOf(0 to "Off", 6 to "6 hours", 12 to "12 hours", 24 to "Daily", 168 to "Weekly"),
            hours, { value ->
                hours = value
                CatalogScanPreferences.hours(context, id, value)
                SearchMetadataSyncScheduler.configureProfile(context, profile)
            }, "Append new pages and resume incomplete scans for this portal on this device. Android may delay background work.")
        val blocked = com.nikhil.niktv.data.ProfilePortalAccess.LocalBlockedTabs.current
        val types = listOf("Live TV", "Movies", "Series").filterNot { it in blocked }
        if (types.isNotEmpty()) SettingsLinkRow(SettingsPage.CATALOG_MEDIA_TYPES, types.joinToString())
        SettingsLinkRow(SettingsPage.CATALOG_TOOLS, "Checkpoints & saved database")
    }
    if (CatalogPreferences.CLOUD_BACKUP_AVAILABLE && page == SettingsPage.CATALOG_TOOLS) BackupSettingsActionRow(Icons.Default.CloudDownload, "Restore a catalog checkpoint",
        "Choose a dated GitHub backup for ${profile.displayName}. Merges Room listings without replacing favorites or history.",
        enabled = !busy, onClick = {
            busy = true; message = "Loading checkpoints…"
            scope.launch {
                try {
                    checkpoints = CatalogBackupManager(context).checkpoints(profile)
                    message = if (checkpoints!!.isEmpty()) "No dated checkpoints yet. Create one using Back up IPTV catalog now. Older backups remain available through Restore IPTV catalog." else null
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { message = "Could not list checkpoints. Check the saved GitHub settings and connection." }
                finally { busy = false }
            }
        })
    message?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall) }
    checkpoints?.takeIf { it.isNotEmpty() }?.let { entries ->
        NikMenuSheet(expanded = true, onDismissRequest = { checkpoints = null }, title = "Restore ${profile.displayName}") {
            entries.forEach { entry ->
                NikDropdownMenuItem(
                    text = { Text("${DateFormat.getDateTimeInstance().format(Date(entry.timestamp))} · device ${entry.device}") },
                    onClick = { selectedCheckpoint = entry; checkpoints = null })
            }
        }
    }
    selectedCheckpoint?.let { entry ->
        AlertDialog(onDismissRequest = { selectedCheckpoint = null }, title = { Text("Merge catalog checkpoint?") },
            text = { Text("Restore ${profile.displayName} from ${DateFormat.getDateTimeInstance().format(Date(entry.timestamp))}. Newer local records are retained. Reopen the portal afterward to reload the dashboard.") },
            confirmButton = { NikTvTextActionButton(onClick = {
                selectedCheckpoint = null; busy = true; message = "Restoring catalog…"
                scope.launch {
                    try {
                        CatalogBackupManager(context).restoreCheckpoint(profile, entry)
                        message = "Catalog restored. Search can use it now; reopen the portal to reload the dashboard."
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { message = "Restore failed. Check GitHub settings and the original password if this checkpoint was encrypted. See activity for the outcome." }
                    finally { busy = false }
                }
            }) { Text("Restore") } }, dismissButton = { NikTvTextActionButton(onClick = { selectedCheckpoint = null }) { Text("Cancel") } })
    }
}
