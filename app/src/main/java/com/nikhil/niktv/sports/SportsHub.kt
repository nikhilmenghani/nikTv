package com.nikhil.niktv.sports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.nikhil.niktv.discovery.PortalWideTab
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.ui.NikTvActionButton

@Composable
internal fun sportsNavigationTabs(): List<SportsTab> {
    val hub = LocalSportsHub.current
    return visibleSportsTabs(com.nikhil.niktv.data.ProfilePortalAccess.LocalBlockedTabs.current,
        hasCatalogue = hub?.unified != true || hub.available.isNotEmpty(),
        highlights = hub?.highlightsEnabled != false)
}

internal fun availableSportsSources(hidden: Set<String>) = SportsHubPreferences.allowed(hidden).toList()
internal data class SportsHubSelection(val available: List<SportsCatalogueSource>, val selected: SportsCatalogueSource,
    val select: (SportsCatalogueSource) -> Unit, val focus: Map<SportsCatalogueSource, FocusRequester>,
    val pendingFocus: Boolean = false, val focused: () -> Unit = {}, val showTabs: Boolean = false, val unified: Boolean = false, val highlightsEnabled: Boolean = true)
internal val LocalSportsHub = staticCompositionLocalOf<SportsHubSelection?> { null }

/** Null means no selector is mounted; never route focus to a hidden source row. */
internal fun SportsHubSelection?.selectedSourceTabFocus(): FocusRequester? =
    this?.takeIf { (!it.unified || it.showTabs) && it.available.size > 1 && it.selected in it.available }?.let { it.focus[it.selected] }

/** Catalogue/decoder models stay separate; source buttons keep fixed bounds. */
@Composable internal fun SportsSourceTabs(down: FocusRequester? = null, up: FocusRequester? = null) {
    val hub = LocalSportsHub.current ?: return
    if (hub.selectedSourceTabFocus() == null) return
    val focus = hub.focus
    val phone = sportsPhoneLayout()
    val row = if (phone) Modifier.widthIn(max = 530.dp).fillMaxWidth()
        else Modifier.horizontalScroll(rememberScrollState())
    Row(Modifier.padding(horizontal = if (phone) 16.dp else 24.dp, vertical = 6.dp).then(row),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        hub.available.forEachIndexed { index, source ->
            val chosen = source == hub.selected
            val label = source.label().removeSuffix(" Live")
            val select = { if (!chosen) hub.select(source) }
            val target = Modifier.focusRequester(focus.getValue(source)).onFocusChanged { if (it.isFocused && chosen) hub.focused() }.focusProperties {
                    if (index > 0) left = focus.getValue(hub.available[index - 1])
                    if (index < hub.available.lastIndex) right = focus.getValue(hub.available[index + 1])
                    down?.let { this.down = it }
                    up?.let { this.up = it }
                }.semantics { selected = chosen; contentDescription = "Sports source: ${source.label()}" }
            if (phone) NikTvActionButton(label, select, Modifier.weight(1f).height(40.dp).then(target), primary = chosen)
            else PortalWideTab(label, chosen, target, secondary = true, onClick = select)
        }
    }
}

internal fun SportsTab.hubTitle(source: SportsCatalogueSource) = if (this == SportsTab.HIGHLIGHTS) "Cricbuzz" else title
internal fun sportsMainTabs(source: SportsCatalogueSource) = sportsMainTabs
