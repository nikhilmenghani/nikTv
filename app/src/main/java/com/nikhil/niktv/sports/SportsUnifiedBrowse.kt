package com.nikhil.niktv.sports

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.ui.*

internal data class SportsChannelEntry(val category: SportsCategory? = null, val channel: SportsChannel? = null) {
    val key get() = category?.id ?: requireNotNull(channel).key
}
internal fun sportsChannelShelf(title: String): String {
    val text = title.lowercase()
    return when {
        listOf("cricket", "sports", "sport", "football", "soccer").any { it in text } -> "Sports channels"
        listOf("movie", "cinema", "entertainment", "series", "drama").any { it in text } -> "Movies & entertainment"
        listOf("news", "business").any { it in text } -> "News"
        listOf("kids", "cartoon", "children", "animation").any { it in text } -> "Kids"
        listOf("discovery", "documentary", "nature", "science").any { it in text } -> "Discovery & learning"
        listOf("devotional", "religion", "spiritual").any { it in text } -> "Devotional"
        else -> "More channels"
    }
}
internal fun sportsChannelSections(categories: List<SportsCategory>, favourites: List<SportsChannel>): List<SportsRowSection<SportsChannelEntry>> = buildList {
    if (favourites.isNotEmpty()) add(SportsRowSection("Pinned channels", favourites.map { SportsChannelEntry(channel = it) }))
    val grouped = categories.groupBy { sportsChannelShelf(it.title) }
    for (title in listOf("Sports channels", "Movies & entertainment", "News", "Kids", "Discovery & learning", "Devotional", "More channels")) {
        grouped[title]?.let { add(SportsRowSection(title, it.map { SportsChannelEntry(category = it) })) }
    }
}

@Composable
internal fun SportsSourceFilter(state: SportsState, close: () -> Unit, select: (Set<SportsCatalogueSource>) -> Unit) {
    val initial = remember { FocusRequester() }
    val selectedSource = state.selectedSources.singleOrNull()?.takeIf { it in state.allowedSources }
    NikContentSheet(onDismissRequest = close, sheetMaxWidth = 720.dp) {
        NikPopupSurface(Modifier.fillMaxWidth().initialFocusEntry(initial)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sources", style = MaterialTheme.typography.titleMedium)
                Text("Only sources enabled for this profile appear here.", style = MaterialTheme.typography.bodySmall)
                NikTvSecondaryActionButton({ close(); select(emptySet()) }, Modifier.fillMaxWidth().height(44.dp).then(if (selectedSource == null) Modifier.focusRequester(initial) else Modifier)) {
                    Text(if (state.selectedSources.isEmpty()) "✓ All enabled sources" else "All enabled sources")
                }
                state.allowedSources.forEach { source ->
                    NikTvSecondaryActionButton({ close(); select(setOf(source)) }, Modifier.fillMaxWidth().height(44.dp).then(if (selectedSource == source) Modifier.focusRequester(initial) else Modifier)) {
                        Text(if (state.selectedSources == setOf(source)) "✓ ${source.label()}" else source.label())
                    }
                }
                NikTvSecondaryActionButton(close, Modifier.fillMaxWidth().height(40.dp)) { Text("Close") }
            }
        }
    }
}
