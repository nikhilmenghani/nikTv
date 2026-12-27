package com.nikhil.niktv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

@Composable
internal fun ProfileSetupEditor(profile: UserProfile?, onDismiss: () -> Unit,
    onSave: suspend (ProfileSetupDraft) -> Unit, onDelete: (() -> Unit)?,
    requirePortal: Boolean = false, openAfterSave: Boolean = false,
    load: suspend () -> ProfileSetupDraft = { error("A setup loader is required") }) {
    val administrator = rememberProfileAdministration()
    if (!profileConfigurationAllowed(administrator, profile?.id)) { AdminManagedProfileNotice(onDismiss); return }
    val context = LocalContext.current
    val users = remember(context) { UserSyncStore.get(context) }
    var initial by remember(profile?.id) { mutableStateOf<ProfileSetupDraft?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(profile?.id, attempt) {
        try { initial = load(); failed = false }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val ready = initial
    if (ready != null) ProfileSetupForm(ready, onDismiss, { draft ->
        val account = users.selectedAccount.value
        check(account != null && account == ready.accountId && draft.accountId == account) { "The account changed. Reopen profile settings." }
        check(profileConfigurationSaveAllowed(ProfileAdministration.allowed(account), profile?.id, draft,
            users.profiles.first().mapTo(mutableSetOf()) { it.id })) { "Admin access is required to create a profile." }
        onSave(draft)
    }, onDelete?.takeIf { administrator }?.let { remove -> {
        if (ProfileAdministration.allowed(users.selectedAccount.value)) remove()
    } }, requirePortal, openAfterSave)
    else {
        BackHandler(onBack = onDismiss)
        Surface(Modifier.fillMaxSize(), color = NikColors.background, contentColor = Color.White) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (failed) {
                    Text("Could not load profile setup.")
                    NikTvPrimaryActionButton({ failed = false; attempt++ }) { Text("Retry") }
                    NikTvTextActionButton(onDismiss) { Text("Cancel") }
                } else { CircularProgressIndicator(); Text("Loading profile options…") }
            }
        }
    }
}

@Composable
internal fun ProfileSetupForm(initial: ProfileSetupDraft, onDismiss: () -> Unit,
    onSave: suspend (ProfileSetupDraft) -> Unit, onDelete: (() -> Unit)? = null,
    requirePortal: Boolean = false, openAfterSave: Boolean = false) {
    key(initial.profile.id) {
        ProfileSetupFormContent(initial, onDismiss, onSave, onDelete, requirePortal, openAfterSave)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileSetupFormContent(initial: ProfileSetupDraft, onDismiss: () -> Unit,
    onSave: suspend (ProfileSetupDraft) -> Unit, onDelete: (() -> Unit)?,
    requirePortal: Boolean, openAfterSave: Boolean) {
    val admin = !initial.existing || rememberProfileAdministration()
    val managing = admin && initial.existing
    val alwaysOpen = !initial.existing || requirePortal
    var draft by remember {
        val unavailable = initial.portals.filterNot { it.ready }.map { it.key }.toSet()
        val profile = if (admin && initial.profile.enforceUpdates == null)
            initial.profile.copy(enforceUpdates = com.nikhil.niktv.update.AppUpdates.updateEnforcementEnabled.value)
        else initial.profile
        mutableStateOf(initial.copy(profile = profile, editingLimits = admin, enabled = alwaysOpen || initial.enabled, selected = initial.selected - unavailable))
    }
    var step by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var addingPortal by remember { mutableStateOf(false) }
    var settingPassword by remember { mutableStateOf(false) }
    var pendingSafety by remember { mutableStateOf<ProfileParentalPolicy?>(null) }
    var pin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val remote = context.usesRemoteNavigation(config) || LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val nameFocus = remember { FocusRequester() }
    val portalFocus = remember { FocusRequester() }
    val addPortalFocus = remember { FocusRequester() }
    var entryPortal by remember { mutableStateOf<String?>(null) }
    var pendingStepFocus by remember { mutableStateOf(false) }
    fun visible(key: String) = admin || key !in draft.adminLimits
    val readyPortals = draft.portals.filter { it.ready && visible(it.key) }
    val showIptv = admin || readyPortals.isNotEmpty()
    val showContent = admin || readyPortals.any { it.portal.portalType == PortalType.XTREAM }
    val sections = if (showContent) listOf("Content", "Playback", "Safety") else listOf("Playback", "Safety")
    var options by remember(showContent) { mutableIntStateOf(0) }
    val sportsKeys = ProfilePortalAccess.sportsSources.filter(::visible)
    val sportsDefaults = sportsKeys.filter { it == ProfilePortalAccess.SPORTS || it == ProfilePortalAccess.CRICBUZZ }
        .ifEmpty { sportsKeys.take(1) }
    val opensDashboard = alwaysOpen || (openAfterSave && draft.enabled)
    val hasPortal = readyPortals.any { it.key in draft.selected } ||
        draft.selected.any { it in ProfilePortalAccess.sportsSources } || ProfilePortalAccess.TORRENTS in draft.selected
    val canSave = !saving && (!opensDashboard || hasPortal)
    fun change(value: ProfileSetupDraft) {
        if (saving) return
        draft = if (admin && !managing && value.selected != draft.selected) {
            val removed = if (draft.selected.any { it in ProfilePortalAccess.sportsSources } &&
                value.selected.none { it in ProfilePortalAccess.sportsSources }) ProfilePortalAccess.sportsSources else emptySet()
            value.copy(adminLimits = (value.adminLimits + removed + (draft.selected - value.selected)) - (value.selected - draft.selected))
        } else value
        error = null
    }
    var tabEditor by remember { mutableStateOf<String?>(null) }
    @Composable fun tabs(portal: String) {
        val access = ProfilePortalAccess
        val current = if (admin) draft.adminLimits else draft.viewerTabs
        val labels = access.tabs(portal).filter { visible(access.tab(portal, it)) }
        Column(Modifier.padding(start = 16.dp)) {
            SettingsControlRow(if (tabEditor == portal) "Hide tab options" else "Choose tabs",
                description = labels.filter { access.tab(portal, it) !in current }.joinToString(" · "),
                onClick = { tabEditor = if (tabEditor == portal) null else portal })
            if (tabEditor == portal) labels.forEach { label ->
                val key = access.tab(portal, label)
                SettingsControlRow(label, checked = key !in current, onToggle = { enabled ->
                    val next = if (enabled) current - key else current + key
                    if (labels.none { access.tab(portal, it) !in next }) error = "Keep at least one tab or turn off this portal."
                    else change(if (admin) draft.copy(adminLimits = next) else draft.copy(viewerTabs = next))
                })
            }
        }
    }
    fun leave() { if (!saving) onDismiss() }
    fun previous() { if (!saving) { keyboard?.hide(); if (step > 0) { pendingStepFocus = remote; step = 0 } else onDismiss() } }
    fun save(captured: ProfileSetupDraft = draft) {
        if (!canSave) return
        if (!initial.existing && captured.profile.pinVerifier == null) {
            settingPassword = true
            return
        }
        saving = true
        error = null
        keyboard?.hide()
        scope.launch {
            try { onSave(captured) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Could not save profile. Your choices are kept here. Please try again." }
            finally { saving = false }
        }
    }
    BackHandler(enabled = !WindowInsets.isImeVisible && !addingPortal && !settingPassword && pendingSafety == null) { previous() }
    CompositionLocalProvider(LocalCompactSettingsRows provides true) {
    ProfileSetupFocusScope {
    val target = if (managing || step == 0) nameFocus else if (entryPortal == null) addPortalFocus else portalFocus
    val pageWidth = if (managing) 720.dp else 1000.dp
    Surface(Modifier.fillMaxSize(), color = NikColors.background, contentColor = Color.White) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp, vertical = 10.dp)
            .initialFocusEntry(target, remote), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = pageWidth).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (initial.existing) "Manage profile" else "Add profile", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (managing || step == 0 || config.screenWidthDp >= 500) Text(
                        if (managing) draft.profile.name.ifBlank { initial.profile.name }
                        else if (step == 0) "1 of 2 · Profile details" else "2 of 2 · Portals & preferences",
                        color = SettingsMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (!managing && step > 0) AdminPanelAction("Previous", ::previous, Modifier.width(104.dp))
                Spacer(Modifier.width(8.dp))
                AdminPanelAction("Cancel", ::leave, Modifier.width(104.dp))
            }
            if (!managing && step > 0 && config.screenWidthDp < 500) {
                Text("2 of 2 · Portals & preferences", Modifier.fillMaxWidth(),
                    color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
            }
            if (managing) Box(Modifier.widthIn(max = pageWidth).fillMaxWidth().padding(top = 10.dp)) {
                ProfileSectionPicker(listOf("Profile", "Portals & tabs", "Preferences"), step) {
                    keyboard?.hide()
                    step = it
                }
            }
            key(step) {
                Column(Modifier.widthIn(max = if (step == 0) 720.dp else pageWidth).fillMaxWidth().weight(1f)
                    .onGloballyPositioned {
                        // Hand off in the placement that attaches the new step, before a
                        // changed footer or header can be painted as an interim target.
                        if (pendingStepFocus && runCatching { target.requestFocus() }.getOrDefault(false)) pendingStepFocus = false
                    }
                    .verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (step == 0) {
                        BoxWithConstraints {
                        val wide = maxWidth >= 560.dp
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(48.dp).background(Color(draft.profile.color), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Text(draft.profile.avatar.ifBlank { draft.profile.name.take(1).uppercase().ifBlank { "N" } }, fontSize = 24.sp)
                            }
                            ProfileSetupTextField("Display name", draft.profile.name,
                                { change(draft.copy(profile = draft.profile.copy(name = it.take(60)))) }, nameFocus, Modifier.weight(1f))
                            if (wide) ProfileSetupTextField("Initials or emoji", draft.profile.avatar,
                                { change(draft.copy(profile = draft.profile.copy(avatar = it.take(8)))) }, remember { FocusRequester() }, Modifier.width(180.dp))
                        }
                        if (!wide) ProfileSetupTextField("Initials or emoji", draft.profile.avatar,
                            { change(draft.copy(profile = draft.profile.copy(avatar = it.take(8)))) }, remember { FocusRequester() })
                        }
                        }
                        if (managing && !alwaysOpen) Surface(shape = RoundedCornerShape(14.dp), color = NikColors.surface) {
                            SettingsControlRow("Show on this device", checked = draft.enabled,
                                description = "Hide from Who’s watching when off. The profile stays available in Settings.",
                                onToggle = { change(draft.copy(enabled = it)) })
                        }
                        if (admin) Surface(shape = RoundedCornerShape(14.dp), color = NikColors.surface) {
                            SettingsControlRow("Enforce updates", checked = draft.profile.enforceUpdates == true,
                                description = "When this profile is enabled, everyone on the device must update.",
                                onToggle = { change(draft.copy(profile = draft.profile.copy(enforceUpdates = it))) })
                        }
                        if (managing) Text("Profile color", style = MaterialTheme.typography.labelLarge, color = SettingsMuted)
                        ProfileColorChoices(draft.profile.color) { color -> change(draft.copy(profile = draft.profile.copy(color = color))) }
                        if (!initial.existing) SettingsPickerRow("Profile type", listOf(UserProfileType.GENERAL to "General", UserProfileType.KIDS to "Kids"),
                            draft.profile.type, { type -> change(draft.copy(profile = draft.profile.copy(type = type),
                                content = if (type == UserProfileType.KIDS) XtreamContentPolicy.kids() else XtreamContentPolicy())) })
                        else SettingsControlRow("Profile type", if (draft.profile.type == UserProfileType.KIDS) "Kids profile" else "General profile")
                        SettingsPickerRow("App layout", ViewerLayout.entries.map { it to it.label }, draft.layout,
                            { change(draft.copy(layout = it)) }, "Easy simplifies IPTV and Torrents. Standard includes discovery features.")
                        if (!managing && !alwaysOpen) SettingsControlRow(
                            if (BuildConfig.DEBUG) "Show on this device" else "Show and sync on this device",
                            checked = draft.enabled,
                            description = if (BuildConfig.DEBUG) "Show this profile on Who’s watching."
                                else "Show this profile on Who’s watching and sync its viewing data here.",
                            onToggle = { change(draft.copy(enabled = it)) })
                    } else if (managing && step == 1) {
                        ManagedPortalSection(draft, { addingPortal = true }, ::change)
                    } else {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val portalColumn: @Composable () -> Unit = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Portals for ${draft.profile.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(if (readyPortals.isEmpty()) "Add an IPTV portal or select an available service below."
                                        else "Select the portals this profile can use.", color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                                    if (admin) NikTvSecondaryActionButton({ addingPortal = true }, Modifier.fillMaxWidth().focusRequester(addPortalFocus)) {
                                        Text("Add portal")
                                    }
                                    if (admin) Text("Turning off a portal or tab hides it from this profile’s settings.", color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                                    readyPortals.forEach { choice ->
                                        key(choice.key) {
                                            SettingsControlRow(choice.portal.setupName,
                                                description = choice.portal.displayName.takeUnless { it == choice.portal.setupName },
                                                modifier = if (choice.key == entryPortal) Modifier.focusRequester(portalFocus) else Modifier,
                                                checked = choice.key in draft.selected,
                                                onToggle = { change(draft.copy(selected = if (it) draft.selected + choice.key else draft.selected - choice.key)) })
                                            if (choice.key in draft.selected) tabs(choice.key)
                                        }
                                    }
                                    val sportsEnabled = draft.selected.any { it in ProfilePortalAccess.sportsSources }
                                    if (sportsKeys.isNotEmpty()) SettingsControlRow("Sports", checked = sportsEnabled,
                                        modifier = if (!admin && entryPortal == null) Modifier.focusRequester(addPortalFocus) else Modifier,
                                        description = "Events, channels and highlights in one portal.",
                                        onToggle = { enabled -> change(draft.copy(selected = if (enabled) draft.selected + sportsDefaults else draft.selected - ProfilePortalAccess.sportsSources)) })
                                    if (sportsEnabled) Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Sources", color = SettingsMuted, style = MaterialTheme.typography.labelMedium)
                                        listOf(ProfilePortalAccess.SPORTS to "Cricfy", ProfilePortalAccess.PLAYFY to "Playfy",
                                            ProfilePortalAccess.CRICBUZZ to "Cricbuzz highlights", ProfilePortalAccess.FLIXQUEST_LIVE to "FlixQuest Live").filter { visible(it.first) }.forEach { (key, title) ->
                                            SettingsControlRow(title, checked = key in draft.selected,
                                                onToggle = { change(draft.copy(selected = if (it) draft.selected + key else draft.selected - key)) })
                                        }
                                    }
                                    if (sportsEnabled) tabs(ProfilePortalAccess.HUB)
                                    if (visible(ProfilePortalAccess.TORRENTS)) SettingsControlRow("Torrents",
                                        modifier = if (!admin && entryPortal == null && sportsKeys.isEmpty()) Modifier.focusRequester(addPortalFocus) else Modifier, checked = ProfilePortalAccess.TORRENTS in draft.selected,
                                        description = "Search sources and stream directly on this device.",
                                        onToggle = { change(draft.copy(selected = if (it) draft.selected + ProfilePortalAccess.TORRENTS else draft.selected - ProfilePortalAccess.TORRENTS)) })
                                    if (ProfilePortalAccess.TORRENTS in draft.selected) tabs(ProfilePortalAccess.TORRENTS)
                                    val starts = readyPortals.filter { it.key in draft.selected }.map { it.key to it.portal.setupName } +
                                        listOfNotNull(
                                            (ProfilePortalAccess.SPORTS to "Sports").takeIf { sportsEnabled },
                                            (ProfilePortalAccess.TORRENTS to "Torrents").takeIf { ProfilePortalAccess.TORRENTS in draft.selected })
                                    if (starts.size > 1) SettingsPickerRow("Open first", starts, draft.start ?: starts.first().first, { change(draft.copy(startingPortal = it)) })
                                    else Text(starts.firstOrNull()?.let { "Opens ${it.second}" }
                                        ?: if (opensDashboard) "Select at least one portal to continue." else "No portals selected.",
                                        color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            val preferences: @Composable () -> Unit = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ProfileSectionPicker(sections, options) { options = it }
                                    when (sections[options]) {
                                        "Content" -> ProfileSetupContentOptions(draft.content) { change(draft.copy(content = it)) }
                                        "Playback" -> {
                                            if (ProfilePortalAccess.TORRENTS in draft.selected) SettingsControlRow("Prefetch next torrent episode", checked = draft.torrentPrefetchNext,
                                                description = "Prepare the next episode in the background while protecting current playback.",
                                                onToggle = { change(draft.copy(torrentPrefetchNext = it)) })
                                            SettingsControlRow("Pinch to zoom", checked = draft.pinchToZoom,
                                                description = "Allow two-finger zoom in the player. Off by default.", onToggle = { change(draft.copy(pinchToZoom = it)) })
                                            PlayerSwipeSettings(draft.swipeControls) { gesture, enabled ->
                                                change(draft.copy(swipeControls = draft.swipeControls.with(gesture, enabled)))
                                            }
                                            if (showIptv) SettingsPickerRow("Preferred IPTV quality", listOf(0 to "Best available", 2160 to "Up to 4K", 1080 to "Up to 1080p", 720 to "Up to 720p", 480 to "Up to 480p"),
                                                draft.quality, { change(draft.copy(quality = it)) }, "Used when the provider offers multiple playback qualities.")
                                        }
                                        else -> {
                                            fun authorize(next: ProfileParentalPolicy) { pendingSafety = next; pin = ""; pinError = null }
                                            SettingsControlRow("Protect sensitive content", checked = draft.parental.protectionEnabled,
                                                onToggle = { authorize(draft.parental.copy(protectionEnabled = it)) })
                                            if (showIptv) SettingsControlRow("Show sensitive IPTV categories", checked = draft.parental.showSensitiveIptv,
                                                onToggle = { authorize(draft.parental.copy(showSensitiveIptv = it)) })
                                            SettingsPickerRow("Lock again after", ParentalControls.relockOptions, draft.parental.relockMinutes,
                                                { authorize(draft.parental.copy(relockMinutes = it)) })
                                            Text("Changes require the device’s parental PIN.", color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                            if (managing) preferences()
                            else if (maxWidth >= 760.dp) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                Box(Modifier.weight(1f)) { portalColumn() }; Box(Modifier.weight(1.25f)) { preferences() }
                            } else Column(verticalArrangement = Arrangement.spacedBy(20.dp)) { portalColumn(); preferences() }
                        }
                    }
                }
            }
            Column(Modifier.widthIn(max = pageWidth).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (step == 0) onDelete?.let { AdminPanelAction("Delete profile", it, Modifier.width(132.dp), enabled = !saving) }
                    if (!managing && step == 0) {
                        Spacer(Modifier.weight(1f))
                        AdminPanelAction("Next", {
                            keyboard?.hide()
                            entryPortal = readyPortals.firstOrNull { it.key in draft.selected }?.key ?: readyPortals.firstOrNull()?.key
                            pendingStepFocus = remote
                            step = 1
                        },
                            Modifier.width(132.dp), primary = true, enabled = draft.profile.name.isNotBlank())
                    } else {
                        Spacer(Modifier.weight(1f))
                        AdminPanelAction(when {
                                saving -> "Saving…"
                                !initial.existing -> "Create & open"
                                opensDashboard -> "Save & open"
                                else -> "Save changes"
                            }, { save() }, Modifier.width(132.dp), primary = true, enabled = canSave && draft.profile.name.isNotBlank())
                    }
                }
            }
        }
    }
    if (pendingSafety != null) ParentalPinDialog("Confirm parental PIN", pin, { pin = it; pinError = null }, pinError,
        dismiss = { pendingSafety = null }, confirm = {
            if (ParentalControls.accepts(context, pin)) { change(draft.copy(parental = pendingSafety!!)); pendingSafety = null }
            else pinError = "Incorrect PIN"
        })
    if (addingPortal) Dialog(
        onDismissRequest = { addingPortal = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PortalConnectionEditor(null, false, connect = { portal ->
            val choice = ProfilePortalChoice(portal, false)
            val choices = draft.portals.toMutableList()
            val index = choices.indexOfFirst { it.key == choice.key }
            if (index == -1) choices.add(choice) else choices[index] = choice
            change(draft.copy(portals = choices, selected = draft.selected + choice.key,
                adminLimits = draft.adminLimits - choice.key))
            addingPortal = false
        }, cancelEditor = { addingPortal = false }, importBackup = {}, confirmLabel = "Use portal", showImport = false,
            focusFormOnEntry = true)
    }
    if (settingPassword) SetProfilePinPrompt(draft.profile, dismiss = { settingPassword = false }, save = { verifier, pinValue ->
        val securedDraft = draft.copy(profile = draft.profile.copy(pinVerifier = verifier, adminPinValue = pinValue))
        change(securedDraft)
        save(securedDraft)
    })
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileColorChoices(selectedColor: Long, choose: (Long) -> Unit) {
    val colors = listOf("Red" to 0xFFE50914L, "Blue" to 0xFF1565C0L, "Green" to 0xFF2E7D32L,
        "Purple" to 0xFF7B1FA2L, "Teal" to 0xFF00897BL, "Orange" to 0xFFEF6C00L,
        "Pink" to 0xFFC2185BL, "Indigo" to 0xFF3949ABL, "Cyan" to 0xFF00838FL,
        "Gold" to 0xFFF9A825L, "Coral" to 0xFFE64A5DL, "Slate" to 0xFF546E7AL)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.forEach { (name, value) ->
            var focused by remember { mutableStateOf(false) }
            val directional = playerUsesDirectionalInput()
            val chosen = value == selectedColor
            val showFocus = focused && directional
            val shape = RoundedCornerShape(10.dp)
            Surface(color = Color(value), shape = shape,
                border = BorderStroke(if (showFocus || chosen) 2.dp else 1.dp,
                    if (showFocus) Color.White else if (chosen) Color.White.copy(alpha = .65f) else Color.White.copy(alpha = .16f)),
                modifier = Modifier.size(44.dp).onFocusChanged { focused = it.isFocused }
                    .clip(shape).selectable(chosen, role = Role.RadioButton, onClick = { choose(value) })
                    .semantics {
                        contentDescription = "$name profile color"
                        stateDescription = if (chosen) "Selected" else "Not selected"
                    }) {
                Box(contentAlignment = Alignment.Center) {
                    if (chosen) Text("✓", fontSize = 20.sp,
                        color = if (Color(value).luminance() > .45f) Color.Black else Color.White)
                }
            }
        }
    }
}

internal val PortalProfile.setupName: String get() = name.ifBlank { displayName }

@Composable
private fun ProfileSetupFocusScope(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettingsRailFocus provides null, LocalSettingsFocusEntries provides null,
        LocalSettingsTv provides LocalContext.current.isTvLikeDevice(LocalConfiguration.current), content = content)
}

@Composable
private fun ProfileSetupContentOptions(policy: XtreamContentPolicy, change: (XtreamContentPolicy) -> Unit) {
    var moreLanguages by remember { mutableStateOf(false) }
    Text("Xtream content preferences", style = MaterialTheme.typography.titleMedium)
    SettingsControlRow("Filter Xtream content", checked = policy.enabled, onToggle = { change(policy.copy(enabled = it)) })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("General" to XtreamContentPolicy(enabled = true), "Parents" to XtreamContentPolicy.parents(), "Kids" to XtreamContentPolicy.kids()).forEach { (title, preset) ->
            NikTvSecondaryActionButton({ change(preset.copy(knownCategories = policy.knownCategories,
                categoryOverrides = policy.categoryOverrides, itemOverrides = policy.itemOverrides)) }, Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text(title) }
        }
    }
    if (policy.enabled) {
        Text("Languages", style = MaterialTheme.typography.labelLarge)
        ContentFilterChoices(if (moreLanguages) contentLanguageOptions else contentLanguageOptions.take(8), policy.languages) { change(policy.copy(languages = it)) }
        NikTvTextActionButton({ moreLanguages = !moreLanguages }) { Text(if (moreLanguages) "Fewer languages" else "More languages") }
        Text("Interests", style = MaterialTheme.typography.labelLarge)
        ContentFilterChoices(contentInterestOptions, policy.interests) { change(policy.copy(interests = it)) }
        Text("Sports", style = MaterialTheme.typography.labelLarge)
        ContentFilterChoices(contentSportOptions, policy.sports) { change(policy.copy(sports = it)) }
        Text("Devotional content", style = MaterialTheme.typography.labelLarge)
        ContentFilterChoices(listOf("hindu" to "Hindu / Jain", "islamic" to "Islamic", "christian" to "Christian"), policy.devotional) { change(policy.copy(devotional = it)) }
        SettingsControlRow("Include dubbed content", checked = policy.includeDubbed, onToggle = { change(policy.copy(includeDubbed = it)) })
        SettingsControlRow("Include replays and highlights", checked = policy.includeReplays, onToggle = { change(policy.copy(includeReplays = it)) })
        SettingsControlRow("Reviewed kids sources only", checked = policy.reviewedKidsOnly, onToggle = { change(policy.copy(reviewedKidsOnly = it)) })
        SettingsPickerRow("Unclassified content", UnclassifiedContent.entries.map { it to when (it) {
            UnclassifiedContent.REVIEW -> "Keep out until reviewed"; UnclassifiedContent.SHOW -> "Show"; UnclassifiedContent.HIDE -> "Hide"
        } }, policy.unclassified, { change(policy.copy(unclassified = it)) })
        SettingsControlRow("Review new categories", checked = policy.reviewNewCategories, onToggle = { change(policy.copy(reviewNewCategories = it)) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileSetupTextField(label: String, value: String, change: (String) -> Unit, focus: FocusRequester,
    modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (editor.text != value) editor = TextFieldValue(value, TextRange(value.length)) }
    LaunchedEffect(editing) {
        if (editing) {
            withFrameNanos { }
            keyboard?.show()
        }
    }
    LaunchedEffect(imeVisible) {
        if (!imeVisible && imeWasVisible) editing = false
        imeWasVisible = imeVisible
    }
    fun stopEditing() { editing = false; keyboard?.hide() }
    fun activate() { focus.requestFocus(); editing = true }
    // Android can deliver Back before the IME has attached, including from a remote.
    BackHandler(enabled = editing && !imeVisible, onBack = ::stopEditing)
    OutlinedTextField(editor, { editor = it; if (it.text != value) change(it.text) }, readOnly = !editing,
        label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, showKeyboardOnFocus = false),
        keyboardActions = KeyboardActions(onDone = { stopEditing() }),
        modifier = modifier.fillMaxWidth().focusRequester(focus)
            .onFocusChanged { if (!it.isFocused && editing) stopEditing() }
            .onPreInterceptKeyBeforeSoftKeyboard { event ->
                if (editing && event.key == Key.Back) {
                    if (event.type == KeyEventType.KeyUp) stopEditing()
                    true
                } else false
            }
            .onPreviewKeyEvent { event ->
                if (!editing && event.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                    if (event.type == KeyEventType.KeyUp) activate()
                    true
                } else if (event.key == Key.DirectionUp || event.key == Key.DirectionDown ||
                    (!editing && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight))) {
                    if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(when (event.key) {
                        Key.DirectionUp -> FocusDirection.Up; Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionLeft -> FocusDirection.Left; else -> FocusDirection.Right
                    })
                    true
                } else false
            }.pointerInput(Unit) {
                awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); activate() }
            })
}
