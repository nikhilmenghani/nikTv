package com.nikhil.niktv.discovery

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import kotlinx.serialization.json.Json
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.*

internal val TmdbBrowseOptionsSaver = Saver<TmdbBrowseOptions, String>(
    save = { Json.encodeToString(TmdbBrowseOptions.serializer(), it) },
    restore = { Json.decodeFromString(TmdbBrowseOptions.serializer(), it) })

/** Stable toolbar target; changing draft choices makes no network requests. */
@Composable
internal fun CollectionBrowseControls(options: TmdbBrowseOptions, apply: (TmdbBrowseOptions) -> Unit,
    modifier: Modifier = Modifier, localOnly: Boolean = false, more: Boolean = false,
    fixedLanguage: String? = null, mixed: Boolean = false, activated: () -> Unit = {}, compact: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val origin = remember { FocusRequester() }
    fun dismiss() { runCatching { origin.requestFocus() }; open = false }
    Row(modifier.then(if (compact) Modifier else Modifier.fillMaxWidth()).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!compact) Column(Modifier.weight(1f)) {
            Text(buildList {
                add(options.sort.label)
                if (options.filterCount > 0) add("${options.filterCount} ${if (options.filterCount == 1) "filter" else "filters"}")
            }.joinToString(" · "), color = Color.LightGray, style = MaterialTheme.typography.labelMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (localOnly && more) Text(if (options.active) "Applies to loaded titles · Load more to include more matches"
                else "TMDB collection · More titles load as you scroll",
                color = SettingsMuted, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        NikTvSecondaryActionButton(onClick = { activated(); open = true },
            modifier = Modifier.size(48.dp).focusRequester(origin)
                .onFocusChanged { if (it.isFocused) activated() }
                .semantics {
                    contentDescription = "Sort & filter"
                    stateDescription = "${options.sort.label}, ${options.filterCount} filters"
                }, contentPadding = PaddingValues(12.dp)) {
            Icon(Icons.Default.Tune, null, Modifier.size(18.dp))
        }
    }
    if (open) {
        var draft by remember(options) { mutableStateOf(options) }
        val entry = remember { FocusRequester() }
        NikChoiceSheet(onDismissRequest = ::dismiss, modifier = Modifier.initialFocusEntry(entry),
            title = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Sort & filter", Modifier.weight(1f))
                    TileSheetCloseButton(::dismiss, label = "Close filters")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (localOnly && more) "This collection keeps its TMDB membership. These choices apply to loaded titles; Load more extends them."
                        else if (localOnly) "These choices apply to all titles in this list."
                        else "These choices apply to the whole collection, including later pages.",
                        style = MaterialTheme.typography.bodySmall, color = SettingsMuted)
                    SettingsPickerRow("Sort titles", TmdbBrowseSort.entries.map { it to it.label }, draft.sort,
                        { draft = draft.copy(sort = it) }, modifier = Modifier.focusRequester(entry))
                    SettingsPickerRow("Release year", TmdbBrowsePeriod.entries.map { it to it.label }, draft.period,
                        { draft = draft.copy(period = it) })
                    SettingsPickerRow("Minimum rating", listOf(0 to "Any rating", 5 to "5+", 6 to "6+", 7 to "7+", 8 to "8+", 9 to "9+"),
                        draft.minimumRating, { draft = draft.copy(minimumRating = it) })
                    if (fixedLanguage == null) SettingsPickerRow("Original language", listOf(
                        null to "Any language", "en" to "English", "hi" to "Hindi", "ur" to "Urdu", "ta" to "Tamil",
                        "te" to "Telugu", "ml" to "Malayalam", "pa" to "Punjabi"), draft.language,
                        { draft = draft.copy(language = it) })
                    else SettingsControlRow("Original language", if (fixedLanguage == "hi") "Hindi · This collection" else "English · This collection")
                    if (mixed) SettingsPickerRow("Media type", TmdbBrowseType.entries.map { it to it.label }, draft.type,
                        { draft = draft.copy(type = it) })
                }
            },
            confirmButton = { NikTvPrimaryActionButton(onClick = { apply(draft); dismiss() }) { Text("Apply") } },
            dismissButton = { NikTvSecondaryActionButton(onClick = { draft = TmdbBrowseOptions() }) { Text("Reset") } })
    }
}
