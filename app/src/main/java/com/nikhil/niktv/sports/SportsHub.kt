package com.nikhil.niktv.sports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.data.ProfilePortalAccess
import com.nikhil.niktv.ui.NikTvSecondaryActionButton

internal fun availableSportsSources(hidden: Set<String>) = SportsCatalogueSource.entries.filter {
    it != SportsCatalogueSource.FLIXQUEST_LIVE && (if (it == SportsCatalogueSource.CRICFY) ProfilePortalAccess.SPORTS else ProfilePortalAccess.PLAYFY) !in hidden
}
internal data class SportsHubSelection(val available: List<SportsCatalogueSource>, val selected: SportsCatalogueSource,
    val select: (SportsCatalogueSource) -> Unit, val focus: Map<SportsCatalogueSource, FocusRequester>,
    val pendingFocus: Boolean = false, val focused: () -> Unit = {})
internal val LocalSportsHub = staticCompositionLocalOf<SportsHubSelection?> { null }

/** Null means no selector is mounted; never route focus to a hidden source row. */
internal fun SportsHubSelection?.selectedSourceTabFocus(): FocusRequester? =
    this?.takeIf { it.available.size > 1 && it.selected in it.available }?.let { it.focus[it.selected] }

/** Catalogue/decoder models stay separate; source buttons keep fixed bounds. */
@Composable internal fun SportsSourceTabs(down: FocusRequester? = null, up: FocusRequester? = null) {
    val hub = LocalSportsHub.current ?: return
    if (hub.available.size < 2) return
    val focus = hub.focus
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
        .horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        hub.available.forEachIndexed { index, source ->
            val chosen = source == hub.selected
            NikTvSecondaryActionButton({ if (!chosen) hub.select(source) },
                Modifier.width(120.dp).height(40.dp).focusRequester(focus.getValue(source)).onFocusChanged { if (it.isFocused && chosen) hub.focused() }.focusProperties {
                    if (index > 0) left = focus.getValue(hub.available[index - 1])
                    if (index < hub.available.lastIndex) right = focus.getValue(hub.available[index + 1])
                    down?.let { this.down = it }
                    up?.let { this.up = it }
                }.semantics { selected = chosen; contentDescription = "Sports source: ${source.name.lowercase().replaceFirstChar { it.uppercase() }}" },
                shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                Text(if (chosen) "\u2713 ${source.name.lowercase().replaceFirstChar { it.uppercase() }}" else source.name.lowercase().replaceFirstChar { it.uppercase() })
            }
        }
    }
}

internal fun SportsTab.hubTitle(source: SportsCatalogueSource) =
    when {
        source == SportsCatalogueSource.FLIXQUEST_LIVE && this == SportsTab.CHANNELS -> "Channels"
        source == SportsCatalogueSource.FLIXQUEST_LIVE && this == SportsTab.CATEGORIES -> "Sources"
        this == SportsTab.HIGHLIGHTS && source == SportsCatalogueSource.CRICFY -> "Cricbuzz highlights"
        else -> title
    }

internal fun sportsMainTabs(source: SportsCatalogueSource) = if (source == SportsCatalogueSource.FLIXQUEST_LIVE)
    listOf(SportsTab.CHANNELS, SportsTab.CATEGORIES, SportsTab.EVENTS) else sportsMainTabs
