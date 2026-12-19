package com.nikhil.niktv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Device-local administration grants never enter profile documents or backups. */
internal object ProfileAdministration {
    private val grant = MutableStateFlow<String?>(null)
    val session = grant.asStateFlow()
    fun allowed(account: String?) = adminProfileAllowed(account, grant.value)
    fun unlock(account: String?, pin: String, verifier: String? = null): Boolean {
        if (account == null || !(if (verifier == null) BuildConfig.DEBUG && pin == "2564" else ProfilePin.matchesStored(verifier, pin))) return false
        grant.value = account
        return true
    }
    fun lock() { grant.value = null }
}

internal fun adminProfileAllowed(account: String?, grant: String?) =
    account != null && account == grant

/** Ordinary account users can configure existing people; Admin owns the profile lifecycle. */
internal fun profileConfigurationAllowed(administrator: Boolean, profileId: String?) = administrator || profileId != null

internal fun profileConfigurationSaveAllowed(administrator: Boolean, profileId: String?, draft: ProfileSetupDraft,
    registeredProfiles: Set<String>): Boolean = administrator || (profileId != null && draft.existing &&
        draft.profile.id == profileId && profileId in registeredProfiles)

/** Visibility is device configuration, never an implicit privilege of a release build. */
internal fun profileChooserIds(profiles: List<UserProfile>, enabled: Set<String>): Set<String> =
    profiles.asSequence().map { it.id }.filter { it in enabled }.toSet()

@Composable
internal fun rememberProfileAdministration(): Boolean {
    val context = LocalContext.current
    val users = remember(context) { UserSyncStore.get(context) }
    val account by users.selectedAccount.collectAsStateWithLifecycle()
    val grant by ProfileAdministration.session.collectAsStateWithLifecycle()
    return adminProfileAllowed(account, grant)
}

@Composable
internal fun AdminManagedProfileNotice(done: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Admin access required", style = MaterialTheme.typography.titleMedium)
        Text("Only Admin can add or delete viewing profiles. Existing profile and portal settings are available in Settings.", style = MaterialTheme.typography.bodyMedium)
        done?.let { NikTvSecondaryActionButton(it) { Text("Done") } }
    }
}

@Composable
internal fun AdminProfilesScreen(close: () -> Unit) {
    val context = LocalContext.current
    val allowed = rememberProfileAdministration()
    if (!allowed) { AdminManagedProfileNotice(close); return }
    val users = remember(context) { UserSyncStore.get(context) }
    val manager = remember(context) { AccountSyncManager.get(context) }
    val profiles by users.profiles.collectAsStateWithLifecycle(emptyList())
    val account by users.selectedAccount.collectAsStateWithLifecycle()
    val sync by manager.state.collectAsStateWithLifecycle()
    val pullOnly by manager.manualPullOnly.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<UserProfile?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<UserProfile?>(null) }
    var pinProfile by remember { mutableStateOf<UserProfile?>(null) }
    var pinStatus by remember { mutableStateOf<UserProfile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val entry = remember { FocusRequester() }
    // The editor replaces this page. Keep its viewport and entry target outside
    // that branch so returning does not rebuild the list at Add profile.
    val list = rememberLazyListState()
    val rowFocus = remember { mutableMapOf<String, List<FocusRequester>>() }
    fun actions(id: String) = rowFocus.getOrPut(id) { List(3) { FocusRequester() } }
    var editorOrigin by remember { mutableStateOf<String?>(null) }
    var originPlaced by remember { mutableStateOf(false) }
    BackHandler { if (editorOpen) editorOpen = false else close() }
    if (editorOpen) ProfileSetupEditor(editing, { editorOpen = false }, onSave = { draft ->
        check(ProfileAdministration.allowed(account))
        ProfileSetupStore.save(context, draft)
        account?.let(manager::requestAdminConfigurationSync)
        editorOpen = false
    }, onDelete = editing?.let { profile -> { deleting = profile } },
        load = { ProfileSetupStore.load(context, editing) })
    else Surface(Modifier.fillMaxSize(), color = NikColors.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
        val wide = maxWidth >= 560.dp
        val actionWidth = 112.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val returnId = editorOrigin?.takeIf { id -> profiles.any { it.id == id } }
        val returnTarget = remember(returnId) {
            returnId?.let { actions(it).first() } ?: entry
        }
        LaunchedEffect(returnId) {
            if (returnId != null) {
                val index = profiles.indexOfFirst { it.id == returnId }
                // Rename may move the row outside its old viewport. Retain the
                // viewport for ordinary Back, reveal the moved UUID when needed.
                if (list.layoutInfo.visibleItemsInfo.none { it.key == returnId && it.index == index })
                    list.scrollToItem(index)
            }
        }
        Column(Modifier.fillMaxSize().initialFocusEntry(returnTarget,
            targetReady = returnId == null || originPlaced), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.AdminPanelSettings, null)
                Column(Modifier.weight(1f)) {
                    Text("Admin profiles", fontSize = 18.sp)
                    Text("Profile changes sync to GitHub", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = if (wide) 0.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminPanelAction("Add profile", { editorOrigin = null; editing = null; editorOpen = true },
                    (if (wide) Modifier.width(actionWidth) else Modifier.weight(1f)).focusRequester(entry), primary = true)
                AdminPanelAction(if (sync.syncing) "Syncing…" else if (sync.error != null) "Retry sync" else "Sync now", { scope.launch {
                    account?.let(manager::requestAdminConfigurationSync)
                } }, if (wide) Modifier.width(actionWidth) else Modifier.weight(1f), enabled = !sync.syncing)
                AdminPanelAction("Done", close, if (wide) Modifier.width(actionWidth) else Modifier.weight(1f))
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            sync.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            sync.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(profiles, key = { _, profile -> profile.id }) { index, profile ->
                    fun actionModifier(column: Int) = Modifier.focusRequester(actions(profile.id)[column])
                        .onPreviewKeyEvent { event ->
                            val direction = when (event.key) {
                                Key.DirectionDown -> 1
                                Key.DirectionUp -> -1
                                else -> return@onPreviewKeyEvent false
                            }
                            val next = profiles.getOrNull(index + direction) ?: return@onPreviewKeyEvent false
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val target = actions(next.id)[column]
                            // A prefetched action can accept focus before its row is visible.
                            // Place the whole row first so rapid key presses cannot outrun scrolling.
                            val info = list.layoutInfo
                            val visible = info.visibleItemsInfo.firstOrNull { it.key == next.id }
                            if (visible != null && visible.offset >= info.viewportStartOffset &&
                                visible.offset + visible.size <= info.viewportEndOffset) {
                                target.requestFocus()
                            } else scope.launch {
                                val rowHeight = visible?.size ?: info.visibleItemsInfo.firstOrNull { it.key == profile.id }?.size
                                    ?: info.visibleItemsInfo.lastOrNull()?.size ?: 0
                                val offset = if (direction < 0) 0 else (rowHeight - info.viewportSize.height).coerceAtMost(0)
                                list.scrollToItem(index + direction, offset)
                                if (list.layoutInfo.visibleItemsInfo.any { it.key == next.id }) runCatching { target.requestFocus() }
                            }
                            true
                        }
                    Surface(color = NikColors.surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) {
                        AdminProfileCard(profile, wide, actionWidth,
                            manage = { editorOrigin = profile.id; originPlaced = false; editing = profile; editorOpen = true },
                            actionModifier = { column ->
                                val modifier = actionModifier(column)
                                if (column == 0) modifier.onGloballyPositioned { if (profile.id == returnId) originPlaced = true }
                                else modifier
                            },
                            password = { pinStatus = profile }, delete = { deleting = profile })
                    }
                }
            }
        }
        }
    }
    pinStatus?.let { profile ->
        val readable by produceState<String?>(null, profile.pinVerifier, profile.adminPinValue) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                profile.adminPinValue?.takeIf { ProfilePin.matchesStored(profile.pinVerifier, it) }
            }
        }
        AlertDialog(onDismissRequest = { pinStatus = null },
            title = { Text("Password for ${profile.name}") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(when {
                        profile.pinVerifier == null -> "This profile has no password. Set a four-digit PIN to protect it."
                        readable != null -> "PIN: $readable"
                        else -> "This older password has only a one-way verifier. Reset it once to enable Admin viewing."
                    })
                    Text("New PINs are saved in your private GitHub profile data for Admin viewing. Anyone with repository read access can read them.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }, confirmButton = { NikTvPrimaryActionButton({ pinStatus = null; pinProfile = profile }) { Text(if (profile.pinVerifier == null) "Set PIN" else "Reset PIN") } },
            dismissButton = { NikTvSecondaryActionButton({ pinStatus = null }) { Text("Done") } })
    }
    pinProfile?.let { profile -> SetProfilePinPrompt(profile, { pinProfile = null }) { verifier, pinValue ->
        check(ProfileAdministration.allowed(account))
        users.setProfilePin(profile.id, verifier, adminPinValue = pinValue)
        account?.let(manager::requestAdminConfigurationSync)
    } }
    deleting?.let { profile -> AlertDialog(onDismissRequest = { deleting = null },
        title = { Text("Delete ${profile.name}?") }, text = { Text("This removes the profile and its viewing data across devices after sync. Downloaded files remain on each device.") },
        confirmButton = { NikTvPrimaryActionButton({ scope.launch {
            try {
                check(ProfileAdministration.allowed(account))
                users.deleteProfile(profile.id)
                account?.let(manager::requestAdminConfigurationSync)
                deleting = null; editorOrigin = null; editorOpen = false
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Could not delete the profile. Try again."; deleting = null }
        } }) { Text("Delete profile") } },
        dismissButton = { NikTvSecondaryActionButton({ deleting = null }) { Text("Cancel") } }) }
}

@Composable
internal fun AdminPanelAction(label: String, click: () -> Unit, modifier: Modifier = Modifier,
    primary: Boolean = false, enabled: Boolean = true) {
    val size = 44.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    val content: @Composable RowScope.() -> Unit = {
        Text(label, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    if (primary) NikTvPrimaryActionButton(click, modifier.height(size), enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), content = content)
    else NikTvSecondaryActionButton(click, modifier.height(size), enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), content = content)
}

@Composable
internal fun AdminProfileCard(profile: UserProfile, wide: Boolean, actionWidth: androidx.compose.ui.unit.Dp,
    manage: () -> Unit, password: () -> Unit, delete: () -> Unit, actionModifier: (Int) -> Modifier) {
    val identity: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(profile.name, fontSize = 16.sp, maxLines = 2)
            Text(if (profile.pinVerifier == null) "Password not set" else "Password set", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val actions: @Composable RowScope.() -> Unit = {
        val cell = if (wide) Modifier.width(actionWidth) else Modifier.weight(1f)
        AdminPanelAction("Manage", manage, cell.then(actionModifier(0)).semantics { contentDescription = "Manage ${profile.name}" })
        AdminPanelAction("Password", password, cell.then(actionModifier(1)).semantics { contentDescription = "Password for ${profile.name}" })
        AdminPanelAction("Delete", delete, cell.then(actionModifier(2)).semantics { contentDescription = "Delete ${profile.name}" })
    }
    if (wide) Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { identity() }
        actions()
    } else Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        identity()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}
