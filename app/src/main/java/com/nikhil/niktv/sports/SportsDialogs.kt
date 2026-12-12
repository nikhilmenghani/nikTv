package com.nikhil.niktv.sports

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.ui.*

@Composable internal fun SportsBrowseChoiceDialog(title: String, selected: String, choices: List<String>,
    choose: (String) -> Unit, close: () -> Unit) {
    val entry = remember { FocusRequester() }
    val selectedIndex = choices.indexOf(selected).coerceAtLeast(0)
    // The filter's origin owns the return. A leftover portal-switch request can
    // otherwise move focus to the profile avatar as the parent window resumes.
    val portalReturn = com.nikhil.niktv.discovery.LocalPortalFocusReturn.current
    NikMenuSheet(true, { portalReturn.cancel(); close() }, title = title, initialFocus = entry.takeIf { choices.isNotEmpty() }) {
        choices.forEachIndexed { index, value -> key(value) {
            NikDropdownMenuItem(text = { Text(value) }, onClick = { portalReturn.cancel(); choose(value) },
                selected = value == selected,
                trailingIcon = { if (value == selected) Icon(Icons.Default.Check, "Selected") },
                modifier = if (index == selectedIndex) Modifier.focusRequester(entry) else Modifier)
        } }
    }
}

@Composable internal fun SportsResolverModeDialog(selected: SportsResolverMode, choose: (SportsResolverMode) -> Unit, close: () -> Unit) {
    val first = remember { FocusRequester() }
    NikMenuSheet(true, close, title = "Stream compatibility", initialFocus = first) {
        Text("Applies to Sports web-player sources. Reopen the same source after switching to compare. Your current stream stays unchanged.", color = SportsMuted)
        SportsResolverMode.entries.forEach { mode -> key(mode) {
            NikDropdownMenuItem(text = { Text(mode.title) }, onClick = { choose(mode) }, selected = mode == selected,
                trailingIcon = { if (mode == selected) Icon(Icons.Default.Check, "Selected") },
                modifier = if (mode == selected) Modifier.focusRequester(first) else Modifier)
        } }
        Text(if (selected == SportsResolverMode.TOKEN_AWARE) "Renews supported Edge playlist tokens during playback using ExoPlayer or Flow. Other web players use the token-aware handoff."
            else "Uses the previous early URL extraction behavior.", color = SportsMuted)
    }
}

@Composable internal fun SportsItemDialog(channel: SportsChannel, favourite: Boolean, toggle: () -> Unit, close: () -> Unit,
    flag: SportsChannelFlag? = null, toggleFlag: () -> Unit = {}) {
    val first = remember { FocusRequester() }
    NikMenuSheet(true, close, title = channel.title, initialFocus = first) {
        if (flag != null) Text(sportsFlagDescription(flag), color = SportsMuted)
        NikDropdownMenuItem(text = { Text(if (favourite) "Remove from Favourites" else "Add to Favourites") },
            onClick = toggle, modifier = Modifier.focusRequester(first),
            leadingIcon = { Icon(if (favourite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null) })
        NikDropdownMenuItem(text = { Text(if (flag == null) "Flag as unavailable" else "Remove flag") },
            onClick = toggleFlag,
            leadingIcon = { Icon(if (flag == null) Icons.Default.Flag else Icons.Default.Clear, null, tint = SportsWarning) })
    }
}

@Composable internal fun SportsAvailabilityFilterDialog(selected: SportsAvailabilityFilter, choose: (SportsAvailabilityFilter) -> Unit, close: () -> Unit) {
    val first = remember { FocusRequester() }
    NikMenuSheet(true, close, title = "Channel availability", initialFocus = first) {
        Text("Flags remember a previous playback failure or your own report. Unflagged channels have not necessarily been tested.", color = SportsMuted)
        SportsAvailabilityFilter.entries.forEach { filter -> key(filter) {
            NikDropdownMenuItem(text = { Text(filter.title) }, onClick = { choose(filter) }, selected = filter == selected,
                trailingIcon = { if (filter == selected) Icon(Icons.Default.Check, "Selected") },
                modifier = if (filter == selected) Modifier.focusRequester(first) else Modifier)
        } }
    }
}

@Composable internal fun SportsGroupDialog(groups: List<String>, selected: String, choose: (String) -> Unit, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val first = remember { FocusRequester() }
    val rows = remember(groups, query) { groups.filter { it.contains(query.trim(), true) } }
    NikMenuSheet(true, close, title = "Playlist groups", initialFocus = first.takeIf { rows.isNotEmpty() }) {
        OutlinedTextField(query, { query = it }, label = { Text("Find a group") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        rows.forEachIndexed { index, group -> key(group) {
            NikDropdownMenuItem(text = { Text(group) }, onClick = { choose(group) }, selected = group == selected,
                trailingIcon = { if (group == selected) Icon(Icons.Default.Check, "Selected") },
                modifier = if (index == 0) Modifier.focusRequester(first) else Modifier)
        } }
    }
}

@Composable internal fun SportsAddPlaylistDialog(error: String?, importing: Boolean, add: (String, String) -> Unit, file: (String) -> Unit, close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }; var url by rememberSaveable { mutableStateOf("") }
    val first = remember { FocusRequester() }
    NikChoiceSheet(onDismissRequest = { if (!importing) close() },
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = !importing, dismissOnClickOutside = !importing),
        modifier = Modifier.initialFocusEntry(first),
        title = { Text("Add playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Playlist name") }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(first), enabled = !importing)
                OutlinedTextField(url, { url = it }, label = { Text("Playlist URL") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !importing)
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                if (importing) SportsLoading("Importing playlist")
                NikTvSecondaryActionButton({ file(name) }, Modifier.fillMaxWidth(), enabled = !importing) { Icon(Icons.Default.FolderOpen, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Select file") }
            }
        },
        confirmButton = { NikTvPrimaryActionButton({ add(name, url) }, Modifier.fillMaxWidth(), enabled = !importing && url.isNotBlank()) { Text("Add playlist") } },
        dismissButton = { NikTvSecondaryActionButton(close, Modifier.fillMaxWidth(), enabled = !importing) { Text("Cancel") } })
}

@Composable internal fun SportsRemovePlaylistDialog(category: SportsCategory, remove: () -> Unit, close: () -> Unit) {
    val first = remember { FocusRequester() }
    AlertDialog(onDismissRequest = close, containerColor = SportsSurface, shape = SportsShape, modifier = Modifier.initialFocusEntry(first),
        title = { Text(category.title) }, text = { Text("Remove this playlist from your Sports library?") },
        confirmButton = { NikTvPrimaryActionButton(remove, Modifier.fillMaxWidth()) { Text("Remove playlist") } },
        dismissButton = { NikTvSecondaryActionButton(close, Modifier.fillMaxWidth().focusRequester(first)) { Text("Cancel") } })
}

/** Shared fillMaxSize buttons must not be placed unconstrained inside AlertDialog actions. */
@Composable internal fun SportsPlaybackErrorDialog(message: String, exhausted: Boolean, retry: () -> Unit, choose: () -> Unit, close: () -> Unit) {
    val first = remember { FocusRequester() }
    AlertDialog(onDismissRequest = if (exhausted) choose else close, containerColor = SportsSurface, shape = SportsShape,
        modifier = Modifier.widthIn(max = 560.dp).initialFocusEntry(first),
        title = { Text(if (exhausted) "Channel unavailable" else "Unable to switch stream") },
        text = { Text(message, color = SportsMuted) },
        confirmButton = { NikTvPrimaryActionButton(retry, Modifier.fillMaxWidth().focusRequester(first)) { Text("Refresh and retry") } },
        dismissButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvSecondaryActionButton(choose, Modifier.fillMaxWidth()) { Text("Choose another source") }
                if (!exhausted) NikTvSecondaryActionButton(close, Modifier.fillMaxWidth()) { Text("Keep current stream") }
            }
        })
}
