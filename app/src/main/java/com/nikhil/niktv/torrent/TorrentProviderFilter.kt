package com.nikhil.niktv.torrent

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.ui.EpisodeSortMenuGroup
import com.nikhil.niktv.ui.EpisodeSortMenuItem
import com.nikhil.niktv.ui.NikTvSecondaryActionButton
import com.nikhil.niktv.ui.initialFocusEntry

/** A local result filter: changing it never searches a provider again. */
@Composable
internal fun TorrentProviderFilter(snapshot: TorrentSearchSnapshot, provider: String?, change: (String?) -> Unit,
    modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val trigger = remember { FocusRequester() }
    // Each popup opening owns a fresh entry policy; a completed policy from the
    // last popup must not suppress focus on the currently selected provider.
    val selectedOption = remember(expanded, provider) { FocusRequester() }
    fun close() {
        // The trigger survives both the popup and the filtered list replacement.
        runCatching { trigger.requestFocus() }
        expanded = false
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (provider == null) "${snapshot.results.size} results" else
                "${snapshot.filteredByProvider(provider).size} of ${snapshot.results.size} results",
                Modifier.weight(1f), color = Color.White.copy(alpha = .65f), fontSize = 11.sp)
            Box {
                NikTvSecondaryActionButton({ expanded = true },
                    Modifier.width(190.dp).height(40.dp).focusRequester(trigger)
                        .semantics { contentDescription = "Filter torrent providers: ${provider ?: "All providers"}" },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Icon(Icons.Default.FilterList, null, Modifier.size(17.dp))
                    Text(provider ?: "All providers", Modifier.weight(1f).padding(horizontal = 7.dp),
                        color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Default.ExpandMore, null, Modifier.size(17.dp))
                }
                DropdownMenu(expanded, ::close, Modifier.width(250.dp).initialFocusEntry(selectedOption),
                    containerColor = Color.Transparent, tonalElevation = 0.dp, shadowElevation = 0.dp) {
                    EpisodeSortMenuGroup {
                        val choices = listOf<String?>(null) + snapshot.providerChoices()
                        choices.forEach { choice ->
                            val chosen = provider == choice
                            val label = when {
                                choice == null -> "All providers · ${snapshot.results.size}"
                                choice in snapshot.pending -> "$choice · searching"
                                choice in snapshot.errors -> "$choice · unavailable"
                                else -> "$choice · ${snapshot.filteredByProvider(choice).size}"
                            }
                            EpisodeSortMenuItem(label, if (chosen) Icons.Default.Check else Icons.Default.FilterList,
                                selected = chosen,
                                modifier = (if (chosen) Modifier.focusRequester(selectedOption) else Modifier)
                                    .semantics { contentDescription = "Provider: ${choice ?: "All providers"}"; selected = chosen }) {
                                close()
                                change(choice)
                            }
                        }
                    }
                }
            }
        }
        if (provider != null) Text(torrentProviderMessage(provider, snapshot.providerStatus(provider)),
            Modifier.fillMaxWidth(), color = if (provider in snapshot.errors) Color(0xFFFFB4AB) else Color.White.copy(alpha = .7f),
            fontSize = 12.sp, lineHeight = 16.sp)
    }
}
