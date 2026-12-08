package com.nikhil.niktv.torrent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.launch

/** Shares the compact playback chooser's selection/action pattern; cards never start playback. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun TorrentTitleSourcesSheet(state: TorrentPortalState, close: () -> Unit, refresh: () -> Unit,
    choose: (TorrentSource) -> Unit, select: (TorrentSource) -> Unit, stop: () -> Unit,
    options: (TorrentSource) -> Unit, sourceModifier: (TorrentSource) -> Modifier = { Modifier }) {
    val title = state.title ?: return
    val sources = state.sources ?: return
    val config = LocalConfiguration.current
    val short = config.screenHeightDp < 480
    val session = "${title.key}:${state.episode?.seasonNumber}:${state.episode?.episodeNumber}"
    val closeFocus = remember(session) { FocusRequester() }
    val menuFocus = remember(session) { FocusRequester() }
    val qualityFocus = remember(session) { FocusRequester() }
    val providersFocus = remember(session) { FocusRequester() }
    val sortFocus = remember(session) { FocusRequester() }
    val optionsEntry = remember(session) { FocusRequester() }
    val playFocus = remember(session) { FocusRequester() }
    val sourceFocus = remember(session) { mutableMapOf<String, FocusRequester>() }
    fun sourceRequester(key: String) = sourceFocus.getOrPut(key) { FocusRequester() }
    var playReturnKey by remember(session) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var returnOption by remember(session) { mutableStateOf("refresh") }
    var panel by remember(session) { mutableStateOf<String?>(null) }
    var providersFromOptions by remember(session) { mutableStateOf(false) }
    var provider by remember(session) { mutableStateOf<String?>(null) }
    var quality by remember(session) { mutableStateOf<String?>(null) }
    var sort by remember(session) { mutableStateOf(TorrentSourceSort.RECOMMENDED) }
    val filtered = sources.filteredByProvider(provider).filter { quality == null || it.quality == quality }
    val ranked = rankedTorrentPlaybackSources(filtered)
    val best = recommendedTorrentPlaybackSource(filtered)
    val picked = filtered.firstOrNull { it.key == state.selectedSource?.key } ?: best
    // Append late arrivals without moving the control currently under the user's finger/focus.
    val order = remember(session, sort) { mutableMapOf<String, Int>() }
    ranked.forEach { if (it.key !in order) order[it.key] = order.size }
    val rows = if (sort == TorrentSourceSort.RECOMMENDED) ranked.sortedBy { order.getValue(it.key) }
        else sortedTorrentPlaybackSources(filtered, sort)
    val sourceCount = "${rows.size} ${if (rows.size == 1) "source" else "sources"}"
    val searching = !state.sourceSearchStopped && state.loading != null
    val total = sources.providerChoices().size
    val checked = (total - sources.pending.size).coerceAtLeast(0)
    val grid = rememberLazyGridState()
    fun closePanel() {
        when {
            panel == "quality" -> qualityFocus
            panel == "sort" -> sortFocus
            panel == "providers" && !providersFromOptions -> providersFocus
            else -> menuFocus
        }.requestFocus()
        panel = null
    }
    fun backPanel() {
        if ((panel == "providers" && providersFromOptions) || panel == "diagnostics") panel = "options" else closePanel()
    }
    TileOptionsSheet({ if (panel != null) backPanel() else close() }, maxHeightFraction = 1f,
        sheetMaxWidth = if (config.screenWidthDp < 600) androidx.compose.ui.unit.Dp.Unspecified else 940.dp,
        swipeToDismiss = false, scrollContent = false,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        properties = DialogProperties(dismissOnClickOutside = panel == null),
        modifier = Modifier.initialFocusEntry(closeFocus)) {
        Column(Modifier.fillMaxWidth().heightIn(max = (config.screenHeightDp * .86f).dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (state.transferPurpose == TorrentTransferPurpose.DOWNLOAD) "Download sources" else "Torrent playback sources",
                    Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                SourcePickerButton("Torrent source options", { returnOption = "refresh"; panel = "options" }, Modifier.size(44.dp).focusRequester(menuFocus),
                    icon = Icons.Default.MoreVert, iconOnly = true)
                SourcePickerButton("Close torrent sources", close, Modifier.size(44.dp).focusRequester(closeFocus),
                    icon = Icons.Default.Close, iconOnly = true)
            }
            Text(title.title + state.episode?.let { " · S${it.seasonNumber}:E${it.episodeNumber}" }.orEmpty(),
                fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color(0xFFB8C0CE))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(when { state.error != null -> "Search failed · Results remain available"
                        state.sourceSearchStopped -> "Search stopped · ${rows.size} results kept"
                        searching -> "Finding sources · ${rows.size} results"
                        rows.isEmpty() -> "No matching sources"
                        else -> "$sourceCount · Search finished" }, fontSize = 12.sp, color = Color(0xFFB8C0CE))
                    if (total > 0) Text("$checked / $total providers checked" +
                        listOfNotNull(provider, quality).takeIf { it.isNotEmpty() }?.joinToString(prefix = " · ", separator = " · ").orEmpty(),
                        fontSize = 11.sp, color = Color(0xFFB8C0CE))
                }
                SourcePickerButton("Stop torrent search", stop, Modifier.size(40.dp), enabled = searching,
                    icon = Icons.Default.Stop, iconOnly = true, retainFocusWhenDisabled = true)
            }
            if (searching) {
                if (total == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { checked.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            }
            val columns = if (config.screenWidthDp >= 600) 2 else 1
            LazyVerticalGrid(columns = GridCells.Fixed(columns),
                state = grid, modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp)) {
                itemsIndexed(rows, key = { _, source -> source.key }) { index, source ->
                    TorrentSourceChoice(source, selected = source.key == picked?.key, recommended = source.key == best?.key,
                        modifier = sourceModifier(source).focusRequester(sourceRequester(source.key))
                            .onPreviewKeyEvent { event ->
                                val rowEnd = index % columns == columns - 1 || index == rows.lastIndex
                                if (rowEnd && event.key == Key.DirectionRight) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        playReturnKey = picked?.key ?: source.key
                                        playFocus.requestFocus()
                                    }
                                    true
                                } else false
                            }, select = { select(source) }, options = { select(source); options(source) })
                }
                if (rows.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(if (searching) "Results appear as each provider responds." else "Try another filter or refresh in Source options.",
                        Modifier.padding(vertical = 12.dp), fontSize = 13.sp, color = Color(0xFFB8C0CE))
                }
            }
            HorizontalDivider(color = Color(0xFF343945))
            Column(Modifier.fillMaxWidth()) {
                Text(picked?.title ?: "Choose a source", fontSize = 12.sp, lineHeight = 16.sp, softWrap = true)
                picked?.let { Text("${it.quality ?: "Auto"} · ${it.availabilityLabel}",
                    fontSize = 11.sp, lineHeight = 14.sp, color = Color(0xFFB8C0CE)) }
            }
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourcePickerButton("Providers", { providersFromOptions = false; panel = "providers" }, Modifier.weight(1f).focusRequester(providersFocus),
                    icon = Icons.Default.FilterList, compact = true, chosen = provider != null, fitLabel = true)
                SourcePickerButton("Quality", { panel = "quality" }, Modifier.weight(1f).focusRequester(qualityFocus),
                    icon = Icons.Default.Tune, compact = true, fitLabel = true)
                SourcePickerButton("Sort", { panel = "sort" }, Modifier.weight(1f).focusRequester(sortFocus),
                    icon = Icons.Default.Sort, compact = true, chosen = sort != TorrentSourceSort.RECOMMENDED, fitLabel = true)
                SourcePickerButton(if (state.transferPurpose == TorrentTransferPurpose.DOWNLOAD) "Download" else "Play", { picked?.let(choose) },
                    enabled = picked?.playable == true, chosen = true, compact = true,
                    icon = if (state.transferPurpose == TorrentTransferPurpose.DOWNLOAD) Icons.Default.Download else Icons.Default.PlayArrow,
                    modifier = Modifier.weight(1f).focusRequester(playFocus).onPreviewKeyEvent { event ->
                        val target = playReturnKey
                        if (event.key == Key.DirectionLeft && target != null) {
                            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                val index = rows.indexOfFirst { it.key == target }
                                if (index >= 0) scope.launch {
                                    if (grid.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                                        grid.scrollToItem(index)
                                        withFrameNanos { }
                                    }
                                    sourceRequester(target).requestFocus()
                                    playReturnKey = null
                                } else { playReturnKey = null; sortFocus.requestFocus() }
                            }
                            true
                        } else false
                    }, retainFocusWhenDisabled = true, fitLabel = true)
            }
        }
    }
    if (panel == "sort") {
        val entry = remember { FocusRequester() }
        NikMenuSheet(true, ::closePanel, title = "Sort torrent sources", initialFocus = entry) {
            TorrentSourceSort.entries.forEach { value ->
                SourcePickerButton(value.label, { closePanel(); sort = value },
                    Modifier.fillMaxWidth().then(if (sort == value) Modifier.focusRequester(entry) else Modifier), chosen = sort == value)
            }
        }
    }
    if (panel == "options") NikMenuSheet(true, ::closePanel, title = "Torrent source options", initialFocus = optionsEntry) {
        SourcePickerButton("Refresh torrent results", { closePanel(); refresh() },
            Modifier.fillMaxWidth().then(if (returnOption == "refresh") Modifier.focusRequester(optionsEntry) else Modifier), icon = Icons.Default.Refresh)
        SourcePickerButton("Providers", { returnOption = "providers"; providersFromOptions = true; panel = "providers" },
            Modifier.fillMaxWidth().then(if (returnOption == "providers") Modifier.focusRequester(optionsEntry) else Modifier), icon = Icons.Default.FilterList)
        SourcePickerButton("Search diagnostics", { returnOption = "diagnostics"; panel = "diagnostics" },
            Modifier.fillMaxWidth().then(if (returnOption == "diagnostics") Modifier.focusRequester(optionsEntry) else Modifier), icon = Icons.Default.Info)
        picked?.let { source -> SourcePickerButton("Selected source actions", { closePanel(); options(source) }, Modifier.fillMaxWidth(), icon = Icons.Default.MoreHoriz) }
        Text("Recommendation uses seed counts, episode specificity and quality. Peers and buffering are verified after Play.",
            fontSize = 12.sp, color = Color(0xFFB8C0CE))
    }
    if (panel == "providers") {
        val entry = remember { FocusRequester() }
        val active = provider?.takeIf { it in sources.providerChoices() }
        NikMenuSheet(true, ::backPanel, title = "Torrent providers", initialFocus = entry) {
        SourcePickerButton("All providers (${sources.results.size})", { provider = null; closePanel() },
            Modifier.fillMaxWidth().then(if (active == null) Modifier.focusRequester(entry) else Modifier), chosen = provider == null)
        sources.providerChoices().forEach { name ->
            SourcePickerButton("$name (${sources.results.count { it.offeredBy(name) }})", { provider = name; closePanel() },
                Modifier.fillMaxWidth().then(if (active == name) Modifier.focusRequester(entry) else Modifier), chosen = provider == name)
        }
        }
    }
    if (panel == "quality") {
        val entry = remember { FocusRequester() }
        val choices = sources.results.mapNotNull { it.quality }.distinct().sortedByDescending { it.removeSuffix("p").toIntOrNull() ?: 0 }
        val active = quality?.takeIf { it in choices }
        NikMenuSheet(true, ::closePanel, title = "Torrent quality", initialFocus = entry) {
        SourcePickerButton("All qualities", { quality = null; closePanel() },
            Modifier.fillMaxWidth().then(if (active == null) Modifier.focusRequester(entry) else Modifier), chosen = quality == null)
        choices.forEach { value ->
            SourcePickerButton(value, { quality = value; closePanel() },
                Modifier.fillMaxWidth().then(if (active == value) Modifier.focusRequester(entry) else Modifier), chosen = quality == value)
        }
        }
    }
    if (panel == "diagnostics") NikMenuSheet(true, ::backPanel, title = "Torrent search diagnostics") {
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        sources.providerChoices().forEach { name ->
            Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(if (state.sourceSearchStopped && name in sources.pending) "Not completed · Search stopped" else sources.providerStatus(name),
                fontSize = 12.sp, color = Color(0xFFB8C0CE))
        }
    }
}

@Composable
private fun TorrentSourceChoice(source: TorrentSource, selected: Boolean, recommended: Boolean,
    modifier: Modifier, select: () -> Unit, options: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val directionalInput = playerUsesDirectionalInput()
    val showFocus = focused && directionalInput
    val shape = RoundedCornerShape(12.dp)
    Surface(modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
        .remoteCombinedClickable(onClick = select, onLongClick = options,
            interactionSource = remember { MutableInteractionSource() }, showIndication = false)
        .semantics { this.selected = selected; contentDescription = "${source.title}, ${source.quality ?: "Auto"}, ${source.availabilityLabel}" },
        shape = shape, color = if (selected) Color(0xFF3B2730) else Color(0xFF272D39),
        border = BorderStroke(2.dp, when { showFocus -> Color.White; selected -> NikColors.primary; else -> Color(0xFF414B5D) })) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                Modifier.size(18.dp), tint = if (selected) NikColors.primary else Color(0xFF8D98AA))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(source.title, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${source.quality ?: "Auto"} · ${source.sizeLabel} · ${source.availabilityLabel}",
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color(0xFFB8C0CE))
                Text((if (recommended) "Recommended · " else "") + source.provider,
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (recommended) Color(0xFFAAE8D8) else Color(0xFFB8C0CE))
            }
        }
    }
}
