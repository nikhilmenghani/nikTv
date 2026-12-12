package com.nikhil.niktv.ui

import com.nikhil.niktv.sports.openSports
import com.nikhil.niktv.torrent.openTorrents

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SportsCricket
import androidx.compose.material.icons.filled.Download
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.nikhil.niktv.model.PortalProfile
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Switching is explicit; opening or dismissing this modal leaves the active session intact. */
@Composable
internal fun ModernProfileSwitchDialog(profiles: List<PortalProfile>, current: PortalProfile?,
    close: () -> Unit, select: (PortalProfile) -> Unit, openChooser: () -> Unit = {},
    openOffline: () -> Unit = {}) {
    val context = LocalContext.current
    val owner = LocalViewingOwner.current
    val hidden by remember(owner) { com.nikhil.niktv.data.ProfilePortalAccess.observe(context, owner) }
        .collectAsStateWithLifecycle(setOf(com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS))
    val scope = rememberCoroutineScope()
    val entry = remember { FocusRequester() }
    val selected = profiles.indexOfFirst { it.cacheKey() == current?.cacheKey() }.coerceAtLeast(0)
    NikMenuSheet(true, close, title = "Portals", initialFocus = entry.takeIf { profiles.isNotEmpty() }) {
        profiles.forEachIndexed { index, profile -> key(profile.cacheKey()) {
            val active = profile.cacheKey() == current?.cacheKey()
            NikDropdownMenuItem(text = { Text(profile.displayName) }, onClick = {
                close()
                if (!active) select(profile)
            }, selected = active,
                modifier = if (index == selected) Modifier.focusRequester(entry) else Modifier,
                leadingIcon = { Icon(if (profile.portalType == com.nikhil.niktv.model.PortalType.STALKER) Icons.Default.Tv else Icons.Default.Key, null) },
                trailingIcon = { if (active) Text("Current") })
        } }
        if (com.nikhil.niktv.data.ProfilePortalAccess.sportsAllowed(hidden)) NikDropdownMenuItem(
            text = { Text("Sports") }, leadingIcon = { Icon(Icons.Default.SportsCricket, null) }, onClick = {
                scope.launch {
                    owner?.let { captured -> com.nikhil.niktv.data.UserSyncStore.get(context).rememberDestination(captured,
                        com.nikhil.niktv.data.ViewerDestination(com.nikhil.niktv.data.ViewerDestinationKind.SPORTS)) }
                    close()
                    context.openSports()
                }
            })
        if (com.nikhil.niktv.data.ProfilePortalAccess.TORRENTS !in hidden) NikDropdownMenuItem(
            text = { Text("Torrents") }, leadingIcon = { Icon(Icons.Default.Download, null) }, onClick = {
                scope.launch {
                    owner?.let { captured -> com.nikhil.niktv.data.UserSyncStore.get(context).rememberDestination(captured,
                        com.nikhil.niktv.data.ViewerDestination(com.nikhil.niktv.data.ViewerDestinationKind.TORRENTS)) }
                    close()
                    context.openTorrents()
                }
            })
        NikDropdownMenuItem(text = { Text("Who's watching?") }, leadingIcon = { Icon(Icons.Default.People, null) }, onClick = openChooser)
    }
}
