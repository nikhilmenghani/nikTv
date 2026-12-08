package com.nikhil.niktv.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.nikhil.niktv.data.*

/** Streaming and downloads deliberately share geometry, selection and nested sheet behavior. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompactAlternateSourceSheet(state: AlternateSourcePickerState, minimize: () -> Unit,
    search: (AlternateSourceTarget) -> Unit, commit: (String) -> Unit, prefer: (Boolean) -> Unit,
    pause: () -> Unit, downloadTorrents: (() -> Unit)?, select: (String) -> Unit, reopen: () -> Unit,
    pauseSearch: () -> Unit, cancelSearch: () -> Unit,
    reset: (() -> Unit)? = null, menuReturn: FocusRequester? = null) {
    val config = LocalConfiguration.current
    val tv = config.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    val phone = config.usesPhoneLayout(tv)
    val short = config.screenHeightDp < 480
    val autoplayControls = remember(state.request) { state.automaticPlay }
    val streams = if (state.downloadMode) state.streams.filter(::alternateStreamDownloadable) else state.streams
    val checks = state.serverChecks.map { row -> row.copy(streams = row.streams.filter { s -> streams.any { it.id == s.id } }) }
    val sections = sourceServerSections(sourceServerTiles(checks, streams,
        state.flixQuestProviders.takeIf { state.target.provider == AlternateSourceProvider.FLIXQUEST }.orEmpty()), true)
    // A late server must not reorder or replace a focused card.
    val order = remember(state.request, state.lookupTarget) { mutableMapOf<String, Int>() }
    sections.available.forEach { if (it.id !in order) order[it.id] = order.size }
    val servers = sections.available.sortedBy { order.getValue(it.id) }
    val defaultChoice = streams.maxByOrNull(::sourceStreamHeight)
    val chosenServer = servers.firstOrNull { server -> server.streams.any { it.id == (state.selectedId ?: defaultChoice?.id) } } ?: servers.firstOrNull()
    val chosen = chosenServer?.streams?.firstOrNull { it.id == state.selectedId } ?: chosenServer?.streams?.firstOrNull()
    var localChoice by remember(state.request, state.lookupTarget) { mutableStateOf<String?>(null) }
    val picked = streams.firstOrNull { it.id == localChoice } ?: chosen
    val pickedServer = servers.firstOrNull { it.streams.any { s -> s.id == picked?.id } }
    fun choose(id: String) { pause(); localChoice = id; select(id) }

    if (state.minimized) return

    var panel by remember(state.request) { mutableStateOf<String?>(null) }
    var exploring by remember(state.request, state.lookupTarget) { mutableStateOf(false) }
    var readyFocusApplied by remember(state.request, state.lookupTarget) { mutableStateOf(false) }
    val readyToPlay = picked != null && (successfulSourceServers(state).size >= 6 || streams.any { sourceStreamHeight(it) >= 1080 })
    val localMenuFocus = remember { FocusRequester() }
    val menuFocus = menuReturn ?: localMenuFocus
    val qualityFocus = remember { FocusRequester() }
    val minimizeFocus = remember { FocusRequester() }
    val pauseFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val cardFocus = remember(state.request, state.lookupTarget) { mutableMapOf<String, FocusRequester>() }
    val initial = remember(state.request) {
        when { readyToPlay -> playFocus
            state.automaticPlay -> pauseFocus
            chosenServer != null -> cardFocus.getOrPut(chosenServer.id) { FocusRequester() }
            else -> minimizeFocus }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(readyToPlay, panel, state.movieBoxCatalogue) {
        if (readyToPlay && !readyFocusApplied && panel == null && state.movieBoxCatalogue == null) {
            readyFocusApplied = true
            if (!exploring) playFocus.requestFocus()
        }
    }
    val checked = state.serverChecks.count { it.state == ServerCheck.FOUND || it.state == ServerCheck.FAILED }
    val status = when { state.searchPaused -> "Search paused · ${servers.size} servers ready"
        state.searchCancelled -> "Search cancelled · ${servers.size} servers ready"
        state.loading && servers.isEmpty() -> "Finding available sources…"
        state.loading -> "${servers.size} servers ready · Checking more"
        servers.isEmpty() -> "No sources found"
        else -> "${servers.size} servers ready · Saved for 1 hour" }
    TileOptionsSheet(minimize, maxHeightFraction = 1f, swipeToDismiss = false,
        sheetMaxWidth = if (phone) androidx.compose.ui.unit.Dp.Unspecified else 940.dp,
        scrollContent = false, contentPadding = PaddingValues(horizontal = if (phone) 12.dp else 16.dp, vertical = 8.dp),
        properties = DialogProperties(dismissOnClickOutside = panel == null),
        modifier = Modifier.initialFocusEntry(initial).onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.key in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)) exploring = true
            false
        }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (state.downloadMode) "Download for later" else "Playback sources", Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                SourcePickerButton("Source options", { panel = "options" }, Modifier.size(44.dp).focusRequester(menuFocus), icon = Icons.Default.MoreVert, iconOnly = true)
                SourcePickerButton("Close sources", minimize, Modifier.size(44.dp).focusRequester(minimizeFocus), icon = Icons.Default.Close, iconOnly = true)
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(state.target.title + if (!state.target.series) state.target.year?.let { " · $it" }.orEmpty() else "",
                    fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xFFB8C0CE))
                if (state.target.series) {
                    val episodeTitle = state.request.item.title.takeIf {
                        state.request.item.id != state.request.series?.id && !it.equals(state.target.title, ignoreCase = true)
                    }
                    Text("S${state.target.season}:E${state.target.episode}" + episodeTitle?.let { " · $it" }.orEmpty(),
                        fontSize = 12.sp, lineHeight = 16.sp, color = Color(0xFFB8C0CE))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(status, fontSize = 12.sp, lineHeight = 16.sp, color = Color(0xFFB8C0CE))
                    if (state.serverChecks.isNotEmpty()) Text("$checked / ${state.serverChecks.size} checked", fontSize = 11.sp, lineHeight = 14.sp, color = Color(0xFFB8C0CE))
                }
                if (!state.downloadMode && !state.searchOnly && autoplayControls) SourcePickerButton(
                    if (state.automaticPlay) "Pause autoplay" else "Autoplay paused", pause,
                    Modifier.size(40.dp).focusRequester(pauseFocus), icon = Icons.Default.PauseCircleOutline,
                    chosen = !state.automaticPlay, iconOnly = true)
                SourcePickerButton(if (state.searchPaused) "Resume search" else "Pause search", pauseSearch,
                    Modifier.size(40.dp), enabled = state.loading, iconOnly = true,
                    icon = if (state.searchPaused) Icons.Default.PlayArrow else Icons.Default.Pause, retainFocusWhenDisabled = true)
                SourcePickerButton("Cancel", { minimizeFocus.requestFocus(); cancelSearch() },
                    Modifier.size(40.dp).semantics { contentDescription = "Cancel search" },
                    enabled = state.loading, iconOnly = true, icon = Icons.Default.Close, retainFocusWhenDisabled = true)
            }
            if (state.loading && state.searchPaused) LinearProgressIndicator(progress = {
                if (state.serverChecks.isEmpty()) 0f else checked.toFloat() / state.serverChecks.size
            }, modifier = Modifier.fillMaxWidth().height(3.dp), color = NikColors.primary)
            else if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = NikColors.primary)
            LowStorageWarning()
            state.error?.let { Text(it, fontSize = 12.sp, color = Color(0xFFFFB9C0), maxLines = 3, overflow = TextOverflow.Ellipsis) }

            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scroll)) {
                val columns = (if (phone) 1 else (maxWidth / 220.dp).toInt().coerceIn(1, 3))
                    .coerceAtMost(servers.size.coerceAtLeast(1))
                val width = with(androidx.compose.ui.platform.LocalDensity.current) {
                    ((maxWidth.roundToPx() - 6.dp.roundToPx() * (columns - 1)) / columns).toDp()
                }
                FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    servers.forEach { server -> key(server.id) {
                        val selected = pickedServer?.id == server.id
                        var focused by remember { mutableStateOf(false) }
                        val shape = RoundedCornerShape(10.dp)
                        val entry = remember(cardFocus, server.id) { cardFocus.getOrPut(server.id) { FocusRequester() } }
                        Surface(onClick = { exploring = true; choose(server.streams.first().id) },
                            modifier = Modifier.width(width).height(if (short) 44.dp else 48.dp)
                                .focusRequester(entry).onFocusChanged { focused = it.isFocused }
                                .semantics { this.selected = selected; contentDescription = "${sourceServerDisplayName(server)}: ${server.streams.size} links, ${alternateQualityLabel(server.streams.first())}" },
                            shape = shape, color = if (selected) Color(0xFF3B2730) else Color(0xFF272D39),
                            border = BorderStroke(2.dp, when { focused -> Color.White; selected -> NikColors.primary; else -> Color(0xFF414B5D) })) {
                            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                                    Modifier.size(17.dp), tint = if (selected) NikColors.primary else Color(0xFF8D98AA))
                                Column(Modifier.weight(1f)) {
                                    Text(sourceServerDisplayName(server), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val download = observedSourceDownloadBadge(server.streams.map { it.url })
                                    Text(download?.label ?: "${server.streams.size} ${if (server.streams.size == 1) "link" else "links"} available", fontSize = 11.sp, lineHeight = 14.sp, color = Color(0xFFB8C0CE))
                                }
                                Text(alternateQualityLabel(server.streams.first()), fontSize = 11.sp, lineHeight = 14.sp, color = Color(0xFFB8C0CE), maxLines = 1)
                            }
                        }
                    } }
                    if (servers.isEmpty() && !state.loading) Text("Refresh to check again, or adjust the title in Source options.",
                        Modifier.padding(vertical = 8.dp), fontSize = 13.sp, color = Color(0xFFB8C0CE))
                }
            }
            HorizontalDivider(color = Color(0xFF343945))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(pickedServer?.let(::sourceServerDisplayName) ?: "Choose a server", fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (picked != null) Text(alternateQualityLabel(picked), fontSize = 11.sp, lineHeight = 14.sp, color = Color(0xFFB8C0CE))
                }
                SourcePickerButton("Quality", { exploring = true; panel = "quality" }, Modifier.focusRequester(qualityFocus), enabled = picked != null,
                    icon = Icons.Default.Tune, compact = true)
                SourcePickerButton(if (state.downloadMode) "Download" else "Play", { picked?.let { commit(it.id) } }, enabled = picked != null,
                    modifier = Modifier.focusRequester(playFocus),
                    chosen = true, icon = if (state.downloadMode) Icons.Default.Download else Icons.Default.PlayArrow, compact = true)
            }
        }
    }

    fun closePanel() { panel = null }
    if (panel == "quality" && pickedServer != null) {
        val entry = remember { FocusRequester() }
        NikMenuSheet(true, ::closePanel, title = "${sourceServerDisplayName(pickedServer)} · Quality", initialFocus = entry) {
            val labels = alternateQualityChoiceLabels(pickedServer.streams)
            pickedServer.streams.forEachIndexed { i, stream ->
                SourcePickerButton(labels[i], { choose(stream.id); closePanel() },
                    Modifier.fillMaxWidth().then(if (stream.id == picked?.id) Modifier.focusRequester(entry) else Modifier), chosen = stream.id == picked?.id)
            }
        }
    }
    if (panel == "options") NikMenuSheet(true, ::closePanel, title = "Source options") {
        reset?.let { action -> SourcePickerButton("Reset this tile", { closePanel(); action() }, Modifier.fillMaxWidth(), icon = Icons.Default.RestartAlt) }
        SourcePickerButton("Refresh server results", { closePanel(); search(state.target) }, Modifier.fillMaxWidth(), icon = Icons.Default.Refresh)
        if (!state.downloadMode) SourcePickerButton("Edit title or episode", { panel = "edit" }, Modifier.fillMaxWidth(), icon = Icons.Default.Edit)
        if (state.target.provider != AlternateSourceProvider.MOVIEBOX)
            SourcePickerButton("Choose sources", { panel = "providers" }, Modifier.fillMaxWidth(), icon = Icons.Default.Tune)
        SourcePickerButton("Server diagnostics", { panel = "diagnostics" }, Modifier.fillMaxWidth(), icon = Icons.Default.Info)
        if (state.target.series && !state.downloadMode) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(state.preferSeriesServer, prefer); Text("Prefer chosen server for this series", fontSize = 13.sp)
        }
        downloadTorrents?.let { SourcePickerButton("Download using torrent", { closePanel(); it() }, Modifier.fillMaxWidth(), icon = Icons.Default.Download) }
    }
    if (panel == "providers") NikMenuSheet(true, ::closePanel, title = "Choose sources") {
        nativeSourceProviders.forEach { provider ->
            SourcePickerButton(provider.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercaseChar), {
                closePanel(); search(state.target.copy(provider = provider, flixQuestProviderId = null))
            }, Modifier.fillMaxWidth(), enabled = !state.loading, chosen = state.target.provider == provider)
        }
        if (state.target.provider == AlternateSourceProvider.FLIXQUEST) state.flixQuestProviders.forEach { provider ->
            SourcePickerButton(provider.name, { closePanel(); search(state.target.copy(flixQuestProviderId = provider.id)) }, Modifier.fillMaxWidth(), enabled = !state.loading)
        }
    }
    if (panel == "diagnostics") NikMenuSheet(true, ::closePanel, title = "Server diagnostics") {
        val context = androidx.compose.ui.platform.LocalContext.current
        val owner = LocalViewingOwner.current
        Text("${servers.size} available · ${sections.unavailable.size} unavailable · ${sections.pending.size} pending", fontSize = 13.sp)
        (sections.available + sections.unavailable + sections.pending).forEach { server ->
            Text("${sourceServerDisplayName(server)} · ${server.state.name.lowercase()}", fontSize = 13.sp)
            val confidence = remember(server.id, owner) { SourceConfidenceStore.read(context, owner, server.id) }
            if (confidence.samples > 0) Text("${(confidence.score * 100).toInt()}% confidence · ${confidence.samples} checks",
                fontSize = 11.sp, color = Color(0xFFB8C0CE))
        }
    }
    if (panel == "edit") {
        var title by remember { mutableStateOf(state.target.title) }
        var season by remember { mutableStateOf((state.target.season ?: 1).toString()) }
        var episode by remember { mutableStateOf((state.target.episode ?: 1).toString()) }
        NikMenuSheet(true, ::closePanel, title = "Edit search") {
            AlternateSourceInput(title, { title = it }, "Title", !state.loading, Modifier.fillMaxWidth())
            if (state.target.series) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlternateSourceInput(season, { season = it.filter(Char::isDigit).take(3) }, "Season", !state.loading, Modifier.weight(1f), KeyboardType.Number)
                AlternateSourceInput(episode, { episode = it.filter(Char::isDigit).take(5) }, "Episode", !state.loading, Modifier.weight(1f), KeyboardType.Number)
            }
            SourcePickerButton("Find sources", {
                closePanel(); search(alternateEditedTarget(state.target, title).copy(
                    season = if (state.target.series) season.toIntOrNull() else null,
                    episode = if (state.target.series) episode.toIntOrNull() else null))
            }, Modifier.fillMaxWidth(), enabled = !state.loading && title.isNotBlank() && (!state.target.series ||
                (season.toIntOrNull()?.let { it >= 0 } == true && episode.toIntOrNull()?.let { it > 0 } == true)), icon = Icons.Default.Search)
        }
    }
}
