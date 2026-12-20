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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.window.DialogProperties
import com.nikhil.niktv.data.OfflineDownloadStatus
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val owner = LocalViewingOwner.current
    val entries = remember(state.downloads, title.key, state.episode) {
        state.downloads.filter { it.requestId.startsWith(TorrentOfflineDownloads.PREFIX) &&
            (!title.series || state.episode != null) && torrentOfflineMatches(it, title, state.episode) }
    }
    val legacy by produceState(emptyMap<String, String>(), entries, owner) {
        value = if (owner == null) emptyMap() else entries.filter { it.torrentVariant == null }.mapNotNull { entry ->
            TorrentOfflineLibrary.legacyVariant(context, owner, entry)?.let { entry.requestId to it }
        }.toMap()
    }
    val transfers = remember(entries, state.downloadInfo, legacy) {
        entries.mapNotNull { entry ->
            val variant = entry.torrentVariant ?: legacy[entry.requestId] ?: return@mapNotNull null
            val info = state.downloadInfo[entry.key] ?: return@mapNotNull null
            val label = info.preparation ?: when (info.status) {
                OfflineDownloadStatus.COMPLETE -> "Downloaded"
                OfflineDownloadStatus.DOWNLOADING -> "Downloading"
                OfflineDownloadStatus.QUEUED -> "Queued"
                OfflineDownloadStatus.PAUSED -> "Paused"
                OfflineDownloadStatus.FAILED -> "Interrupted"
                else -> return@mapNotNull null
            }
            variant to (label + if (info.status == OfflineDownloadStatus.COMPLETE) "" else info.percent?.let { " · ${it.toInt()}%" }.orEmpty())
        }.groupBy { it.first.substringBefore(':') }
    }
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
    val grid = rememberLazyGridState()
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
    // Keep the chosen release in view after filtering. Late arrivals alone
    // must never move the viewport or reclaim focus from the footer.
    LaunchedEffect(session, provider, quality, sort) {
        playReturnKey = null
        val index = rows.indexOfFirst { it.key == state.selectedSource?.key }
        grid.scrollToItem(if (index > 0) index + (if (short) 1 else 0) else 0)
    }
    val sourceCount = "${rows.size} ${if (rows.size == 1) "source" else "sources"}"
    val searching = !state.sourceSearchStopped && state.loading != null
    val total = sources.providerChoices().size
    val checked = (total - sources.pending.size).coerceAtLeast(0)
    val density = LocalDensity.current
    val television = rememberPlayerTvDevice()
    val mobile = !television && config.smallestScreenWidthDp < 600
    val portraitPhone = mobile && config.screenWidthDp < config.screenHeightDp
    val directional = playerUsesDirectionalInput()
    val rowHeight = (if (television) 108.dp else 100.dp) * density.fontScale.coerceAtLeast(1f)
    val gap = with(density) { 8.dp.roundToPx() }
    val rowHeightPx = with(density) { rowHeight.roundToPx() }
    val textMeasurer = rememberTextMeasurer()
    val titleLabel = title.title + state.episode?.let { " · S${it.seasonNumber}:E${it.episodeNumber}" }.orEmpty()
    val selectedLabel = picked?.let { "${it.title} · ${it.releaseDetails}" }
    val titleStyle = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 17.sp)
    val selectedStyle = LocalTextStyle.current.copy(fontSize = 12.sp, lineHeight = 16.sp)
    val emptyLabel = if (searching) "Results appear as each provider responds." else "Try another filter or refresh in Source options."
    fun columnsAt(width: Int) = sheetActionColumns(with(density) { width.toDp().value }, density.fontScale, portraitPhone)
        .coerceAtMost(if (television) rows.size.coerceIn(1, 2) else rows.size.coerceAtLeast(1))
    fun textHeight(text: String, width: Int, style: androidx.compose.ui.text.TextStyle) =
        textMeasurer.measure(text, style = style, constraints = Constraints(maxWidth = width)).size.height
    fun bodyHeight(width: Int): Int {
        val prefix = if (short) textHeight(titleLabel, width, titleStyle) +
            (selectedLabel?.let { with(density) { 2.dp.roundToPx() } + textHeight(it, width, selectedStyle) } ?: 0) else 0
        val rowCount = (rows.size + columnsAt(width) - 1) / columnsAt(width)
        val resultsHeight = if (rowCount == 0) textHeight(emptyLabel, width, titleStyle) + with(density) { 24.dp.roundToPx() }
            else rowCount * rowHeightPx + (rowCount - 1) * gap
        return prefix + (if (short) gap else 0) + resultsHeight
    }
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
    ProgressiveOptionsSheet({ if (panel != null) backPanel() else close() },
        properties = DialogProperties(dismissOnClickOutside = panel == null),
        bodyHeightAtWidth = ::bodyHeight,
        preferFullWidth = television,
        maxHeightFraction = if (television || mobile) .92f else .75f,
        modifier = Modifier.initialFocusEntry(closeFocus, enabled = playerUsesDirectionalInput()), header = {
            Column(Modifier.fillMaxWidth(),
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
                if (!short) Text(title.title + state.episode?.let { " · S${it.seasonNumber}:E${it.episodeNumber}" }.orEmpty(),
                    fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xFFB8C0CE))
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
            }
        }, footer = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 8.dp)) {
                HorizontalDivider(color = Color(0xFF343945))
                if (!short) Column(Modifier.fillMaxWidth()) {
                    Text(picked?.title ?: "Choose a source", fontSize = 12.sp, lineHeight = 16.sp, softWrap = true)
                    picked?.let { Text(it.releaseDetails,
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
                                        val gridIndex = index + if (short) 1 else 0
                                        if (grid.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                                            grid.scrollToItem(gridIndex)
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
        }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = with(density) { maxWidth.roundToPx() }
            val columns = columnsAt(width)
            // The sheet already bounds the grid between the header and footer.
            // Let it measure wrapped filenames instead of capping a single result at one fixed row.
            LazyVerticalGrid(columns = GridCells.Fixed(columns), state = grid,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (short) item(key = "torrent-source-prefix:$session", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(titleLabel, style = titleStyle, color = Color(0xFFB8C0CE))
                        selectedLabel?.let { Text(it, style = selectedStyle, color = Color(0xFFB8C0CE)) }
                    }
                }
                itemsIndexed(rows, key = { _, source -> source.key }) { index, source ->
                    val variants = transfers[source.infoHash.lowercase()]
                    val indexInPack = source.addon?.fileIndex
                    val offline = variants?.singleOrNull { indexInPack == null || it.first.endsWith(":$indexInPack") }?.second
                    TorrentSourceChoice(source, offline, television, mobile, selected = source.key == picked?.key, recommended = source.key == best?.key,
                        modifier = sourceModifier(source)
                            .then(if (mobile) Modifier.heightIn(min = rowHeight) else Modifier.height(rowHeight))
                            .focusRequester(sourceRequester(source.key))
                            .onPreviewKeyEvent { event ->
                                val rowEnd = index % columns == columns - 1 || index == rows.lastIndex
                                if (rowEnd && event.key == Key.DirectionRight) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        playReturnKey = picked?.key ?: source.key
                                        playFocus.requestFocus()
                                    }
                                    true
                                } else false
                            }, select = {
                                select(source)
                                if (directional && source.playable) {
                                    playReturnKey = source.key
                                    playFocus.requestFocus()
                                }
                            }, options = { select(source); options(source) })
                }
                if (rows.isEmpty()) item(key = "torrent-source-empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(emptyLabel, Modifier.padding(vertical = 12.dp), style = titleStyle, color = Color(0xFFB8C0CE))
                }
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
        state.error?.let { com.nikhil.niktv.ui.CopyErrorDiagnostics(it, "Torrent search") }
        sources.providerChoices().forEach { name ->
            Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(if (state.sourceSearchStopped && name in sources.pending) "Not completed · Search stopped" else sources.providerStatus(name),
                fontSize = 12.sp, color = Color(0xFFB8C0CE))
        }
    }
}

@Composable
private fun TorrentSourceChoice(source: TorrentSource, offline: String?, television: Boolean, mobile: Boolean, selected: Boolean, recommended: Boolean,
    modifier: Modifier, select: () -> Unit, options: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val directionalInput = playerUsesDirectionalInput()
    val showFocus = focused && directionalInput
    val shape = RoundedCornerShape(12.dp)
    val download = observedSourceDownloadBadge(listOf(source.key))
    Surface(modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
        .remoteCombinedClickable(onClick = select, onLongClick = options,
            interactionSource = remember { MutableInteractionSource() }, showIndication = false)
        .semantics { this.selected = selected; contentDescription = "${source.title}, ${source.quality ?: "Auto"}, ${source.sizeLabel}, ${source.availabilityLabel}" },
        shape = shape, color = if (selected) Color(0xFF3B2730) else Color(0xFF272D39),
        border = BorderStroke(2.dp, when { showFocus -> Color.White; selected -> NikColors.primary; else -> Color(0xFF414B5D) })) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = if (television) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                Modifier.size(18.dp), tint = if (selected) NikColors.primary else Color(0xFF8D98AA))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(source.title, fontSize = if (television) 12.sp else 13.sp,
                    lineHeight = if (television) 15.sp else 16.sp, fontWeight = FontWeight.Medium,
                    minLines = 2, maxLines = when { mobile -> Int.MAX_VALUE; television -> 3; else -> 2 },
                    overflow = TextOverflow.Ellipsis)
                Text(source.releaseDetails,
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color(0xFFB8C0CE))
                Text(offline ?: download?.label ?: (if (recommended) "Recommended · " else "") + source.provider,
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (recommended || offline != null || download != null) Color(0xFFAAE8D8) else Color(0xFFB8C0CE))
            }
        }
    }
}
