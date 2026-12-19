package com.nikhil.niktv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.data.ProfilePortalAccess
import com.nikhil.niktv.data.ProfileSetupDraft
import com.nikhil.niktv.model.PortalType

/** Only Blocked is an admin restriction. Optional leaves the user free to enable it later. */
internal enum class PortalAvailability(val label: String, val explanation: String) {
    ENABLED("Enabled", "On now. The viewer can turn it off in Settings."),
    OPTIONAL("Optional", "Off now. The viewer can turn it on in Settings."),
    BLOCKED("Blocked", "Hidden from Settings and unavailable to this profile.")
}

internal fun ProfileSetupDraft.availability(key: String) = when (key) {
    in adminLimits -> PortalAvailability.BLOCKED
    in selected -> PortalAvailability.ENABLED
    else -> PortalAvailability.OPTIONAL
}

internal fun ProfileSetupDraft.withAvailability(key: String, mode: PortalAvailability) = copy(
    selected = if (mode == PortalAvailability.ENABLED) selected + key else selected - key,
    adminLimits = if (mode == PortalAvailability.BLOCKED) adminLimits + key else adminLimits - key
)

@Composable
internal fun ProfileSectionPicker(labels: List<String>, current: Int, select: (Int) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        labels.forEachIndexed { index, label ->
            val selected = index == current
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp)
                .remoteFocusFrame(shape).clip(shape)
                .background(if (selected) NikColors.primary.copy(alpha = .32f) else Color.White.copy(alpha = .06f))
                .selectable(selected, role = Role.Tab, onClick = { select(index) })
                .padding(horizontal = 4.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = if (selected) Color.White else SettingsMuted, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun ManagedPortalSection(draft: ProfileSetupDraft, add: () -> Unit, change: (ProfileSetupDraft) -> Unit) {
    val access = ProfilePortalAccess
    val connections = draft.portals.filter { it.ready }
    val sports = listOf(access.SPORTS to "Cricfy", access.PLAYFY to "Playfy",
        access.CRICBUZZ to "Cricbuzz highlights", access.FLIXQUEST_LIVE to "FlixQuest Live")
    val starts = connections.filter { it.key in draft.selected }.map { it.key to it.portal.setupName } +
        listOfNotNull((access.SPORTS to "Sports").takeIf { draft.selected.any(access.sportsSources::contains) },
            (access.TORRENTS to "Torrents").takeIf { access.TORRENTS in draft.selected })
    // Expanding a later card must not collapse another above it and move the pressed row.
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    Text("Select a portal to manage access and tabs across devices.",
        style = MaterialTheme.typography.bodySmall, color = SettingsMuted)
    val portals = connections.map { it.key to it.portal.setupName } +
        listOf(access.TORRENTS to "Torrents", access.HUB to "Sports")
    portals.forEach { (portal, title) -> key(portal) {
        val hub = portal == access.HUB
        val open = expanded[portal] == true
        val mode = draft.availability(portal)
        val allowed = if (hub) sports.count { it.first !in draft.adminLimits } else 0
        val blocked = if (hub) allowed == 0 else mode == PortalAvailability.BLOCKED
        val tabs = access.tabs(portal)
        val count = tabs.size - access.blocked(draft.adminLimits, portal).size
        val type = connections.firstOrNull { it.key == portal }?.portal?.portalType?.let {
            if (it == PortalType.XTREAM) "Xtream" else "Stalker"
        }
        val summary = listOfNotNull(type?.takeUnless { it.equals(title, true) },
            if (hub) "${sports.count { it.first in draft.selected }} on · $allowed allowed" else mode.label,
            if (!blocked) "$count of ${tabs.size} tabs" else null).joinToString(" · ")
        Surface(shape = RoundedCornerShape(14.dp), color = NikColors.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(5.dp)) {
                val shape = NikDesign.settingsRowShape
                Row(Modifier.fillMaxWidth().remoteFocusFrame(shape).clip(shape)
                    .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                    .clickable { expanded[portal] = !open }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(when (portal) {
                        access.HUB -> Icons.Default.SportsCricket
                        access.TORRENTS -> Icons.Default.Movie
                        else -> Icons.Default.LiveTv
                    }, null, tint = when {
                        blocked -> SettingsMuted
                        hub && sports.any { it.first in draft.selected } || !hub && mode == PortalAvailability.ENABLED -> Color(0xFF71DCC1)
                        else -> Color(0xFF99BBFF)
                    })
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White)
                        Text(summary, style = MaterialTheme.typography.bodySmall, color = SettingsMuted)
                    }
                    Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = SettingsMuted)
                }
                if (open) {
                    HorizontalDivider(color = SettingsOutline)
                    if (hub) {
                        SectionHint("Sports sources", "Choose which sources the viewer can use.")
                        sports.forEach { (key, label) ->
                            SettingsPickerRow(label, PortalAvailability.entries.map { it to it.label }, draft.availability(key),
                                { change(draft.withAvailability(key, it)) },
                                "Enabled is on now. Optional can be turned on in Settings. Blocked is hidden.")
                        }
                    } else {
                        SectionHint("Portal access", mode.explanation)
                        ProfileSectionPicker(PortalAvailability.entries.map { it.label }, mode.ordinal) {
                            change(draft.withAvailability(portal, PortalAvailability.entries[it]))
                        }
                    }
                    if (!blocked) {
                        SectionHint("Allowed tabs", "Turn a tab off to hide it in the portal and Settings.")
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val columns = if (maxWidth >= 520.dp) 2 else 1
                            Column {
                                tabs.chunked(columns).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        row.forEach { label ->
                                            val key = access.tab(portal, label)
                                            val permitted = key !in draft.adminLimits
                                            val last = permitted && count == 1
                                            SettingsControlRow(label, modifier = Modifier.weight(1f),
                                                description = when {
                                                    last -> "Keep at least one tab"
                                                    permitted && key in draft.viewerTabs -> "Hidden by viewer"
                                                    else -> null
                                                }, checked = permitted, enabled = !last, onToggle = { on ->
                                                    if (on || count > 1) change(draft.copy(adminLimits =
                                                        if (on) draft.adminLimits - key else draft.adminLimits + key))
                                                })
                                        }
                                        if (row.size < columns) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } }
    SettingsControlRow("Add IPTV portal", onClick = add, leadingIcon = Icons.Default.Add)
    if (starts.size > 1) SettingsPickerRow("Open first", starts, draft.start ?: starts.first().first,
        { change(draft.copy(startingPortal = it)) })
    else Text(starts.firstOrNull()?.let { "Opens ${it.second}" } ?: "No portals enabled. Optional portals can be enabled in Settings.",
        color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SectionHint(title: String, text: String) {
    Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = Color.White)
        Text(text, style = MaterialTheme.typography.bodySmall, color = SettingsMuted)
    }
}
