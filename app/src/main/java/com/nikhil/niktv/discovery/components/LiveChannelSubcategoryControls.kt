package com.nikhil.niktv.discovery.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.data.LiveChannelVisibilityPreferences
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.launch

/** Reuses the existing collection filter; visibility is a separate saved choice. */
@Composable
internal fun LiveChannelCollectionFilters(category: Category, sources: List<Category>, connection: String,
    types: Set<LiveChannelSubcategory>, selected: String?, select: (String?) -> Unit,
    configureCategories: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val origin = remember { FocusRequester() }
    val visibility = rememberLiveChannelVisibility(connection)
    val hidden = visibility.excluded[LiveChannelSubcategories.scope(category)].orEmpty()
    val label = when {
        selected?.startsWith("@type:") == true -> LiveChannelSubcategory.entries.firstOrNull { it.name == selected.substringAfter(':') }?.label ?: "All subcategories"
        selected?.startsWith("@quality:") == true -> "${selected.substringAfter(':')} channels"
        selected != null -> sources.firstOrNull { it.id == selected }?.title ?: "All subcategories"
        hidden.isNotEmpty() -> "${LiveChannelSubcategory.entries.count { it.name !in hidden }} subcategories enabled"
        else -> "All subcategories"
    }
    fun close() { origin.requestFocus(); open = false }
    NikTvSecondaryActionButton({ open = true }, Modifier.fillMaxWidth().focusRequester(origin),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Icon(Icons.Default.Tune, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.Default.ExpandMore, "Filter subcategories", Modifier.size(20.dp))
    }
    val first = remember { FocusRequester() }
    val availableTypes = LiveChannelSubcategory.entries.filter { it in types && it.name !in hidden }
    val qualities = remember(sources) { sources.flatMap { CategoryOrganization.labels(it, CategoryBrowseMode.QUALITY) }.distinct().sorted() }
    val typeIndex = availableTypes.indexOfFirst { "@type:${it.name}" == selected }
    val sourceIndex = sources.indexOfFirst { it.id == selected }.takeIf { sources.size > 1 } ?: -1
    val qualityIndex = qualities.indexOfFirst { "@quality:$it" == selected }
    val useAllEntry = selected == null || (typeIndex < 0 && sourceIndex < 0 && qualityIndex < 0)
    val entryIndex = when {
        useAllEntry -> 0
        typeIndex >= 0 -> 2 + typeIndex
        sourceIndex >= 0 -> 3 + availableTypes.size + sourceIndex
        else -> 3 + availableTypes.size + (if (sources.size > 1) sources.size + 1 else 0) + qualityIndex
    }
    val list = key(open) { rememberLazyListState(initialFirstVisibleItemIndex = entryIndex) }
    if (open) CollectionDialog("Filter ${category.title}", "Choose a subcategory to show, or configure what this profile keeps.",
        Icons.Default.Tune, ::close, listState = list, entry = first, actions = {
            NikTvSecondaryActionButton(::close, Modifier.fillMaxWidth()) { Text("Close") }
        }) {
        item("all") { CollectionChoice("All enabled subcategories", selected == null, { select(null); close() }, modifier = if (useAllEntry) Modifier.focusRequester(first) else Modifier) }
        items(availableTypes, key = { "type:${it.name}" }) { type ->
            CollectionChoice(type.label, selected == "@type:${type.name}", { select("@type:${type.name}"); close() },
                modifier = if (selected == "@type:${type.name}") Modifier.focusRequester(first) else Modifier)
        }
        if (sources.size > 1) {
            item("providers-heading") { Text("Provider categories", style = MaterialTheme.typography.labelMedium, color = SettingsMuted) }
            items(sources, key = { "source:${it.id}" }) { source ->
                CollectionChoice(source.title, selected == source.id, { select(source.id); close() },
                    modifier = if (selected == source.id) Modifier.focusRequester(first) else Modifier)
            }
        }
        if (qualities.isNotEmpty()) {
            item("quality-heading") { Text("Quality", style = MaterialTheme.typography.labelMedium, color = SettingsMuted) }
            items(qualities, key = { "quality:$it" }) { quality ->
                CollectionChoice(quality, selected == "@quality:$quality", { select("@quality:$quality"); close() },
                    modifier = if (selected == "@quality:$quality") Modifier.focusRequester(first) else Modifier)
            }
        }
        item("visibility") {
            NikTvSecondaryActionButton({ close(); editing = true }, Modifier.fillMaxWidth()) { Text("Choose subcategories to keep") }
        }
        item("categories") {
            NikTvSecondaryActionButton({ close(); configureCategories() }, Modifier.fillMaxWidth()) { Text("Choose provider categories to keep") }
        }
    }
    if (editing) LiveChannelSubcategoryDialog(connection, listOf(category), category,
        close = { origin.requestFocus(); editing = false }) { select(null) }
}

/** Profile-owned language -> programme-type choices, also reachable from settings. */
@Composable
internal fun LiveChannelSubcategoryDialog(connection: String, groups: List<Category>, initial: Category?,
    close: () -> Unit, saved: () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val visibility = rememberLiveChannelVisibility(connection)
    val scope = rememberCoroutineScope()
    var draft by remember(visibility.owner, connection) { mutableStateOf<Map<String, Set<String>>?>(null) }
    var group by remember { mutableStateOf(initial ?: groups.firstOrNull()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val choices = draft ?: visibility.excluded
    val entry = remember { FocusRequester() }
    val selectedScope = group?.let(LiveChannelSubcategories::scope)
    val initialIndex = groups.indexOfFirst { LiveChannelSubcategories.scope(it) == selectedScope }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex + 1)
    fun choose(type: LiveChannelSubcategory) {
        if (!visibility.ready) return
        val key = selectedScope ?: return
        val current = choices[key].orEmpty()
        draft = choices + (key to if (type.name in current) current - type.name else current + type.name)
    }
    CollectionDialog("Visible channel subcategories", "Saved for this viewing profile. Unclassified channels stay enabled unless you turn them off.",
        Icons.Default.Tune, { if (!busy) close() }, listState = list, entry = entry.takeIf { groups.isNotEmpty() }, actions = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvSecondaryActionButton({ if (!busy) close() }, Modifier.weight(1f), enabled = !busy) { Text("Cancel") }
                NikTvPrimaryActionButton({
                    busy = true; error = null
                    val changes = draft.orEmpty().filter { (key, value) -> value != visibility.excluded[key].orEmpty() }
                    scope.launch {
                        try {
                            LiveChannelVisibilityPreferences.save(context, visibility.owner, connection, changes)
                            saved(); close()
                        } catch (failure: kotlinx.coroutines.CancellationException) { throw failure }
                        catch (_: Exception) { error = "Could not save. Your previous choices are unchanged."; busy = false }
                    }
                }, Modifier.weight(1f), enabled = !busy && visibility.ready) { Text(if (busy) "Saving…" else "Save") }
            }
        }) {
        if (!visibility.ready) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (groups.isEmpty()) item("empty") { Text("Load IPTV categories to configure their subcategories.", color = SettingsMuted) }
        error?.let { item("error") { Text(it, color = MaterialTheme.colorScheme.error) } }
        items(groups, key = { "group:${LiveChannelSubcategories.scope(it)}" }) { candidate ->
            val current = LiveChannelSubcategories.scope(candidate)
            CollectionChoice(candidate.title, selectedScope == current, { group = candidate },
                modifier = if (current == LiveChannelSubcategories.scope(initial ?: groups.first())) Modifier.focusRequester(entry) else Modifier)
            if (selectedScope == current) {
                val excluded = choices[current].orEmpty()
                CollectionChoice("All ${candidate.title} subcategories", excluded.isEmpty(), multiple = true, onClick = {
                    if (visibility.ready) draft = choices + (current to if (excluded.isEmpty()) LiveChannelSubcategory.entries.map { it.name }.toSet() else emptySet())
                })
                LiveChannelSubcategory.entries.forEach { type ->
                    CollectionChoice(type.label, type.name !in excluded, { choose(type) }, multiple = true,
                        modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}
