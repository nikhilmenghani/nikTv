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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.data.LiveChannelVisibilityPreferences
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.launch

/** One content-sized trigger: availability, content, source and quality share a popup. */
@Composable
internal fun LiveChannelCollectionFilters(category: Category, sources: List<Category>, connection: String,
    types: Set<LiveChannelSubcategory>, selected: String?, select: (String?) -> Unit,
    configureCategories: () -> Unit, modifier: Modifier = Modifier,
    availability: IptvAvailabilityState? = null, onFocus: () -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var providerActions by remember { mutableStateOf(false) }
    val origin = remember { FocusRequester() }
    val visibility = rememberLiveChannelVisibility(connection)
    val hidden = visibility.excluded[LiveChannelSubcategories.scope(category)].orEmpty()
    val activeCount = (if (selected != null) 1 else 0) +
        (if (availability != null && availability.filter != IptvAvailabilityFilter.ALL) 1 else 0)
    fun close() { onFocus(); origin.requestFocus(); open = false }
    NikTvSecondaryActionButton({ onFocus(); origin.requestFocus(); open = true },
        modifier.height(40.dp).focusRequester(origin).onFocusChanged { if (it.isFocused) onFocus() }
            .semantics { contentDescription = "Filter channels" }, shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
        Icon(Icons.Default.Tune, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
        Text(if (activeCount == 0) "Filters" else "Filters · $activeCount", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(4.dp)); Icon(Icons.Default.ExpandMore, null, Modifier.size(16.dp))
    }
    val availableTypes = LiveChannelSubcategory.entries.filter { it in types && it.name !in hidden }
    val qualities = remember(sources) { sources.flatMap { CategoryOrganization.labels(it, CategoryBrowseMode.QUALITY) }.distinct().sorted() }
    val options = buildList {
        availability?.let { state -> IptvAvailabilityFilter.entries.forEach { value ->
            add(CollectionGridChoice("@availability:${value.name}", value.title, state.filter == value, "Availability") {
                state.select(value); close()
            })
        } }
        // A single type/quality cannot narrow this collection. Keep it out of the picker.
        if (availableTypes.size > 1 || selected != null || sources.size > 1 || qualities.size > 1 || availability == null) {
            add(CollectionGridChoice("all", "All enabled subcategories", selected == null, "Content") { select(null); close() })
            availableTypes.forEach { type -> add(CollectionGridChoice("@type:${type.name}", type.label,
                selected == "@type:${type.name}", "Content") { select("@type:${type.name}"); close() }) }
        }
        if (sources.size > 1) sources.forEach { source -> add(CollectionGridChoice(source.id, source.title,
            selected == source.id, "Provider categories") { select(source.id); close() }) }
        if (qualities.size > 1 || selected?.startsWith("@quality:") == true) qualities.forEach { quality -> add(CollectionGridChoice("@quality:$quality", quality,
            selected == "@quality:$quality", "Quality") { select("@quality:$quality"); close() }) }
    }
    val initial = selected ?: availability?.let { "@availability:${it.filter.name}" } ?: "all"
    if (open) CollectionGridDialog("Filter channels", category.title, Icons.Default.Tune, options, initial, ::close,
        listOf(CollectionGridAction("Manage visibility", click = { open = false; providerActions = true }),
            CollectionGridAction("Done", click = ::close)))
    if (providerActions) CollectionGridDialog("Manage visibility", "Saved for this viewing profile", Icons.Default.Tune,
        listOf(CollectionGridChoice("types", "Channel subcategories", false) { providerActions = false; editing = true },
            CollectionGridChoice("providers", "Provider categories", false) { providerActions = false; configureCategories() }),
        "types", { onFocus(); origin.requestFocus(); providerActions = false },
        listOf(CollectionGridAction("Done") { onFocus(); origin.requestFocus(); providerActions = false }))
    if (editing) LiveChannelSubcategoryDialog(connection, listOf(category), category,
        close = { onFocus(); origin.requestFocus(); editing = false }) { select(null) }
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
        groups.forEach { candidate ->
            val current = LiveChannelSubcategories.scope(candidate)
            item("group:$current") {
                CollectionChoice(candidate.title, selectedScope == current, { group = candidate },
                    modifier = if (current == LiveChannelSubcategories.scope(initial ?: groups.first())) Modifier.focusRequester(entry) else Modifier)
            }
            if (selectedScope == current) {
                val excluded = choices[current].orEmpty()
                item("all:$current") {
                    CollectionChoice("All ${candidate.title} subcategories", excluded.isEmpty(), multiple = true, onClick = {
                        if (visibility.ready) draft = choices + (current to if (excluded.isEmpty()) LiveChannelSubcategory.entries.map { it.name }.toSet() else emptySet())
                    })
                }
                items(LiveChannelSubcategory.entries, key = { "type:$current:${it.name}" }) { type ->
                    CollectionChoice(type.label, type.name !in excluded, { choose(type) }, multiple = true,
                        modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}
