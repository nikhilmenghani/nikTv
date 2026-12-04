package com.nikhil.niktv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
    BackHandler { if (editorOpen) editorOpen = false else close() }
    if (editorOpen) ProfileSetupEditor(editing, { editorOpen = false }, onSave = { draft ->
        check(ProfileAdministration.allowed(account))
        ProfileSetupStore.save(context, draft)
        account?.let(manager::requestAdminConfigurationSync)
        editorOpen = false
    }, onDelete = editing?.let { profile -> { deleting = profile } },
        load = { ProfileSetupStore.load(context, editing) })
    else Surface(Modifier.fillMaxSize(), color = NikColors.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).initialFocusEntry(entry), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.AdminPanelSettings, null)
                Column(Modifier.weight(1f)) {
                    Text("Admin profiles", style = MaterialTheme.typography.titleLarge)
                    Text("Admin changes sync to GitHub independently of viewing history.",
                        style = MaterialTheme.typography.bodySmall)
                }
                NikTvSecondaryActionButton(close) { Text("Done") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvPrimaryActionButton({ editing = null; editorOpen = true }, Modifier.weight(1f).focusRequester(entry)) {
                    Icon(Icons.Default.PersonAdd, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add profile")
                }
                NikTvSecondaryActionButton({ scope.launch {
                    account?.let(manager::requestAdminConfigurationSync)
                } }, Modifier.weight(1f), enabled = !sync.syncing) {
                    Text(if (sync.syncing) "Syncing..." else if (sync.error != null) "Retry sync" else "Sync now")
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            sync.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            sync.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(profiles, key = { it.id }) { profile ->
                    Surface(color = NikColors.surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium)
                            Text(if (profile.pinVerifier == null) "Password not set" else "Password set", style = MaterialTheme.typography.labelMedium)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NikTvSecondaryActionButton({ editing = profile; editorOpen = true }, Modifier.weight(1f).semantics { contentDescription = "Manage ${profile.name}" }) { Text("Manage") }
                                NikTvSecondaryActionButton({ pinStatus = profile }, Modifier.weight(1f).semantics { contentDescription = "Password for ${profile.name}" }) { Text("Password") }
                                NikTvSecondaryActionButton({ deleting = profile }, Modifier.weight(1f).semantics { contentDescription = "Delete ${profile.name}" }) { Text("Delete") }
                            }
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
                deleting = null; editorOpen = false
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Could not delete the profile. Try again."; deleting = null }
        } }) { Text("Delete profile") } },
        dismissButton = { NikTvSecondaryActionButton({ deleting = null }) { Text("Cancel") } }) }
}
