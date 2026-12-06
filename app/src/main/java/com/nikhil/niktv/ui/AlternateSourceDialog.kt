package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nikhil.niktv.data.AlternateSourceTarget
import com.nikhil.niktv.data.AlternateStream
import com.nikhil.niktv.data.AlternateSourceProvider
import com.nikhil.niktv.data.providerSeriesTmdbTitle
import com.nikhil.niktv.data.providerTmdbTitle
import com.nikhil.niktv.data.nativeSourceProviders
import com.nikhil.niktv.model.CatalogType
import java.security.MessageDigest

/** Signed source URLs live only in this session, not in favorites or IPTV mappings. */
data class AlternateSourcePickerState(
    val request: AlternateSourceRequest,
    val target: AlternateSourceTarget,
    val profileKey: String,
    val loading: Boolean = false,
    val streams: List<AlternateStream> = emptyList(),
    val error: String? = null,
    val resumePositionMillis: Long? = null,
    val playWhenReady: Boolean = true,
    val selectedId: String? = null,
    val flixQuestProviders: List<com.nikhil.niktv.data.FlixQuestProvider> = emptyList(),
    internal val serverChecks: List<SourceServerStatus> = emptyList(),
    val preferSeriesServer: Boolean = true,
    val automaticPlay: Boolean = false,
    val downloadMode: Boolean = false
)

internal fun alternateTargetFor(request: AlternateSourceRequest): AlternateSourceTarget {
    val source = request.series ?: request.item
    val series = request.type == CatalogType.SERIES
    // The alternate source requires the title itself, rather than the provider's
    // language/quality decoration. Only complete metadata tags at the edges are
    // removed: language words within real titles remain searchable as written.
    val language = "english|eng|en|hindi|hin|hi|tamil|tam|ta|telugu|tel|te|kannada|kan|kn|malayalam|mal|ml|marathi|mar|mr|bengali|bangla|ben|bn|gujarati|guj|gu|punjabi|pan|pa|urdu|urd|ur|french|fra|fre|fr|spanish|spa|es|german|ger|deu|de|italian|ita|it|portuguese|por|pt|russian|rus|ru|arabic|ara|ar|japanese|jpn|ja|korean|kor|ko|chinese|mandarin|cantonese|zho|chi|zh|turkish|tur|tr|dutch|nld|dut|nl|polish|pol|pl|thai|tha|th|indonesian|ind|id|ukrainian|ukr|uk"
    val quality = "4k|8k|uhd|fhd|hd|sd|2160p|1080p|720p|480p|360p|hdr10\\+?|hdr|dolby\\s+vision|hevc|h[ .-]?26[45]|x26[45]|blu[ -]?ray|web[ -]?dl|web[ -]?rip|hdtv|dual[ -]?audio|multi[ -]?(?:audio|language)|multi|dubbed|subbed|e[ -]?subs?|aac|ddp?[ .]?[257]\\.1"
    val atom = "(?:$language|$quality|(?:19|20)\\d{2})"
    val metadata = Regex("^$atom(?:[\\s,|/+&-]+$atom)*$", RegexOption.IGNORE_CASE)
    val leadingGroup = Regex("^\\s*(?:\\[([^\\]]+)\\]|\\(([^)]+)\\))\\s*")
    val trailingGroup = Regex("\\s*(?:\\[([^\\]]+)\\]|\\(([^)]+)\\))\\s*$")
    val leadingLabel = Regex("^$atom(?:[\\s,/+&-]+$atom)*\\s*(?:\\|\\s*|\\s+[-–—]\\s+)", RegexOption.IGNORE_CASE)
    val trailingLabel = Regex("(?:\\s*\\|\\s*|\\s+[-–—]\\s+)$atom(?:[\\s,/+&-]+$atom)*$", RegexOption.IGNORE_CASE)
    var title = source.title.trim()
    for (pass in 0 until 8) {
        val normalized = if (series) providerSeriesTmdbTitle(title) else providerTmdbTitle(title)
        var next = normalized
        leadingGroup.find(next)?.takeIf { match ->
            match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.let { metadata.matches(it.trim()) } == true
        }?.let { next = next.removeRange(it.range).trimStart(' ', '|', ':', '-', '–', '—') }
        trailingGroup.find(next)?.takeIf { match ->
            match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.let { metadata.matches(it.trim()) } == true
        }?.let { next = next.removeRange(it.range).trimEnd(' ', '|', ':', '-', '–', '—') }
        next = next.replace(leadingLabel, "").replace(trailingLabel, "").trim()
        // A name consisting of a metadata word is still a name, not an empty query.
        if (next.isBlank() || next == title) break
        title = next
    }
    return AlternateSourceTarget(title = title, series = series,
        tmdbId = source.externalTmdbId?.takeIf { it > 0 }
            ?: source.id.removePrefix(if (series) "tmdb-series:" else "tmdb-movie:")
                .takeIf { source.id.startsWith(if (series) "tmdb-series:" else "tmdb-movie:") }
                ?.toIntOrNull()?.takeIf { it > 0 },
        year = if (series) null else request.releaseYear ?: Regex("[\\[(]((?:19|20)\\d{2})[)\\]]").find(source.title)?.groupValues?.get(1)?.toIntOrNull(),
        season = if (series) (request.season ?: request.item.seasonNumber ?: 1).coerceAtLeast(0) else null,
        episode = if (series) (request.episode ?: request.item.episodeNumber ?: 1).coerceAtLeast(1) else null)
}

/** An edited title is a new identity; retain only explicitly entered release-year hints. */
internal fun alternateEditedTarget(target: AlternateSourceTarget, enteredTitle: String): AlternateSourceTarget {
    if (enteredTitle.trim() == target.title) return target
    val request = AlternateSourceRequest(com.nikhil.niktv.model.MediaItem("alternate-query", enteredTitle.trim(), null, null),
        if (target.series) CatalogType.SERIES else CatalogType.MOVIES, season = target.season, episode = target.episode)
    return alternateTargetFor(request).copy(provider = target.provider, flixQuestProviderId = target.flixQuestProviderId)
}

/** Stable across expiring URLs and quality changes, and isolated from provider progress. */
internal fun alternateProgressKey(profile: String, target: AlternateSourceTarget): String {
    val identity = target.tmdbId?.let { "tmdb:$it" } ?: "${target.title.trim().lowercase(java.util.Locale.ROOT)}:${target.year ?: 0}"
    val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
    return "$profile:alternate:${if (target.series) "tv" else "movie"}:$digest:${target.season ?: 0}:${target.episode ?: 0}"
}

internal fun alternateRetryStream(source: com.nikhil.niktv.model.AlternatePlaybackSource,
    streams: List<AlternateStream>): AlternateStream? {
    val previous = source.streams.firstOrNull { it.id == source.selectedId }
    val height = previous?.height
    return streams.firstOrNull { it.id == source.selectedId && it.route == previous?.route &&
            (height == null || it.height == height) }
        ?: previous?.height?.let { wanted -> streams.firstOrNull { it.height == wanted && it.route == previous.route } }
        ?: streams.firstOrNull { it.route == previous?.route } ?: streams.firstOrNull()
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AlternateSourceDialog(state: AlternateSourcePickerState, close: () -> Unit,
    search: (AlternateSourceTarget) -> Unit, play: (String) -> Unit, prefer: (Boolean) -> Unit = {},
    chooseManually: () -> Unit = {}, downloadTorrents: (() -> Unit)? = null) {
    val configuration = LocalConfiguration.current
    val television = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    val phone = configuration.usesPhoneLayout(television)
    val sourceColumns = (configuration.screenWidthDp / 130).coerceIn(3, 8)
    var title by remember(state.request) { mutableStateOf(state.target.title) }
    var season by remember(state.request) { mutableStateOf((state.target.season ?: 1).toString()) }
    var episode by remember(state.request) { mutableStateOf((state.target.episode ?: 1).toString()) }
    val validInput = title.isNotBlank() && (!state.target.series ||
        (season.toIntOrNull()?.let { it >= 0 } == true && episode.toIntOrNull()?.let { it > 0 } == true))
    fun editedTarget(provider: AlternateSourceProvider = state.target.provider) =
        alternateEditedTarget(state.target, title).copy(provider = provider,
            season = if (state.target.series) season.toIntOrNull() else null,
            episode = if (state.target.series) episode.toIntOrNull() else null)
    val showAutomaticControls = remember(state.request) { state.automaticPlay }
    var showDetails by remember(state.request) { mutableStateOf(!state.automaticPlay) }
    var showSourceOptions by remember(state.request) { mutableStateOf(false) }
    var showUnavailable by remember(state.request) { mutableStateOf(false) }
    var showNotChecked by remember(state.request) { mutableStateOf(false) }
    val pauseEntry = remember(state.request) { FocusRequester() }
    val optionsEntry = remember { FocusRequester() }
    val entry = remember { FocusRequester() }
    val titleEntry = remember { FocusRequester() }
    val seasonEntry = remember { FocusRequester() }
    val episodeEntry = remember { FocusRequester() }
    val footerEntry = remember { FocusRequester() }
    val downloadEntry = remember { FocusRequester() }
    fun nextAfterFields() = optionsEntry.requestFocus()
    @Composable
    fun IdentityEditors(titleModifier: Modifier) {
        if (state.downloadMode) {
            Column(titleModifier) {
                Text(state.target.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (state.target.series) Text("S${state.target.season}:E${state.target.episode}", color = Color.LightGray)
            }
            return
        }
                    AlternateSourceInput(title, { title = it }, "Title", !state.loading, titleModifier, prominent = true,
                        entryFocus = titleEntry, navigate = { key -> if (key == Key.DirectionDown) {
                            if (state.target.series) seasonEntry.requestFocus() else nextAfterFields()
                        } else false })
                    if (state.target.series) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AlternateSourceInput(season, { season = it.filter(Char::isDigit).take(3) }, "Season", !state.loading, Modifier.width(80.dp), KeyboardType.Number,
                            entryFocus = seasonEntry, navigate = { key -> when (key) {
                                Key.DirectionUp, Key.DirectionLeft -> titleEntry.requestFocus()
                                Key.DirectionRight -> episodeEntry.requestFocus()
                                Key.DirectionDown -> nextAfterFields()
                                else -> false
                            } })
                        AlternateSourceInput(episode, { episode = it.filter(Char::isDigit).take(5) }, "Episode", !state.loading, Modifier.width(86.dp), KeyboardType.Number,
                            entryFocus = episodeEntry, navigate = { key -> when (key) {
                                Key.DirectionUp -> titleEntry.requestFocus()
                                Key.DirectionLeft -> seasonEntry.requestFocus()
                                Key.DirectionDown -> nextAfterFields()
                                else -> false
                            } })
                    }
    }
    TileOptionsSheet(close, maxHeightFraction = .92f,
        sheetMaxWidth = if (showAutomaticControls && !showDetails) 520.dp else androidx.compose.ui.unit.Dp.Unspecified) {
        if (showAutomaticControls) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).initialFocusEntry(pauseEntry),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SourcePickerButton(if (state.automaticPlay) "Pause autoplay" else "Autoplay paused",
                { chooseManually() }, Modifier.weight(1.5f).focusRequester(pauseEntry))
            SourcePickerButton(if (showDetails) "Simple view" else "Details", { showDetails = !showDetails }, Modifier.weight(1f))
            SourcePickerButton("Cancel", close, Modifier.weight(1f))
        }
        Surface(color = Color(0xFF151820), contentColor = Color.White,
            border = BorderStroke(1.dp, Color(0xFF343945)), shape = RoundedCornerShape(16.dp)) {
            if (showAutomaticControls && !showDetails) {
                Column {
                    if (!state.automaticPlay) Text("Autoplay paused · Open Details to choose a source",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = Color.White)
                    CompactSourceProgress(state)
                }
                return@Surface
            }
            Column(Modifier.fillMaxWidth().height((configuration.screenHeightDp * .85f).dp).padding(if (phone) 16.dp else 12.dp)
                .then(if (state.downloadMode) Modifier.initialFocusEntry(downloadEntry) else Modifier),
                verticalArrangement = Arrangement.spacedBy(if (phone) 14.dp else 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = RoundedCornerShape(10.dp), color = Color(0x33E50925)) {
                        Icon(if (state.downloadMode) Icons.Default.Download else Icons.Default.PlayArrow, null, Modifier.padding(10.dp).size(22.dp), tint = Color(0xFFFF6778))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(if (state.downloadMode) "Download for later" else "Playback sources", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        if (phone) Text(if (state.downloadMode) "Choose a server and download quality" else "Choose a source and quality", fontSize = 12.sp, color = Color(0xFFADB5C5))
                    }
                    SourcePickerButton("Close", close, Modifier.size(if (phone) 48.dp else 40.dp)
                        .then(if (state.downloadMode) Modifier.focusRequester(downloadEntry) else Modifier), icon = Icons.Default.Close)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(if (phone) 14.dp else 8.dp)) {
                if (phone) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    IdentityEditors(Modifier.fillMaxWidth())
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    IdentityEditors(Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Servers", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFADB5C5))
                    SourcePickerButton("Choose sources", { showSourceOptions = !showSourceOptions },
                        Modifier.size(40.dp).focusRequester(optionsEntry), chosen = showSourceOptions,
                        icon = Icons.Default.Tune, iconOnly = true)
                }
                if (showSourceOptions) {
                nativeSourceProviders.chunked(sourceColumns).forEach { providers ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    providers.forEach { provider ->
                        SourcePickerButton(
                            when (provider) { AlternateSourceProvider.AUTO -> "Auto"; AlternateSourceProvider.MOVY -> "Movy"; AlternateSourceProvider.FLIXQUEST -> "FlixQuest";
                                AlternateSourceProvider.STREAMING_UNITY -> "Unity"; AlternateSourceProvider.ATLANTIC_ATHENA -> "Athena";
                                AlternateSourceProvider.RIVE_PRIMEVIDS -> "Primevids"; AlternateSourceProvider.RIVE_CITADEL -> "Citadel";
                                AlternateSourceProvider.ONLYFLIX -> "OnlyFlix";
                                AlternateSourceProvider.SEVEN_MOVIES -> "7Movies";
                                AlternateSourceProvider.ABIBLI -> "Abibli";
                                AlternateSourceProvider.HDHUB4U -> "HDHub4u";
                                AlternateSourceProvider.MOVIEBOX -> "MovieBox";
                                else -> error("Browser sources are not selectable") },
                            { optionsEntry.requestFocus(); showSourceOptions = false; if (provider != state.target.provider) search(editedTarget(provider)) }, Modifier.weight(1f),
                            enabled = validInput, chosen = provider == state.target.provider)
                    }
                    repeat(sourceColumns - providers.size) { Spacer(Modifier.weight(1f)) }
                }
                }
                    if (state.target.provider == AlternateSourceProvider.FLIXQUEST) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val choices = listOf(SourceServerStatus("all", "All servers")) + state.flixQuestProviders.map { SourceServerStatus(it.id, it.name) }
                            choices.forEach { server ->
                                ServerStatusChip(server, state.target.flixQuestProviderId == server.id || server.id == "all" && state.target.flixQuestProviderId == null, validInput) {
                                    optionsEntry.requestFocus(); showSourceOptions = false
                                    search(editedTarget(AlternateSourceProvider.FLIXQUEST).copy(flixQuestProviderId = server.id.takeUnless { it == "all" }))
                                }
                            }
                        }
                    }
                }
                if (showAutomaticControls) Row(Modifier.fillMaxWidth().height(40.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (state.automaticPlay) "Finding a ready HD source…" else "Choose a server and quality below",
                        Modifier.weight(1f), fontSize = 13.sp, color = Color(0xFFADB5C5))
                    // Keep this target mounted after opting out or finishing a
                    // lookup; removing a focused button would drop the cursor.
                    SourcePickerButton(if (state.automaticPlay) "Choose manually" else "Manual mode", chooseManually,
                        Modifier.width(144.dp).height(40.dp))
                }
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { Text(it, color = Color(0xFFFFB9C0), fontSize = 13.sp) }
                val downloadStreams = if (state.downloadMode) state.streams.filter { com.nikhil.niktv.data.alternateStreamDownloadable(it) } else state.streams
                val downloadChecks = if (state.downloadMode) state.serverChecks.map { it.copy(streams = it.streams.filter { stream -> com.nikhil.niktv.data.alternateStreamDownloadable(stream) }) } else state.serverChecks
                val tiles = sourceServerTiles(downloadChecks, downloadStreams,
                    state.flixQuestProviders.takeIf { state.target.provider == AlternateSourceProvider.FLIXQUEST }.orEmpty())
                val sections = sourceServerSections(tiles, state.loading)
                val firstQuality = sections.available.firstOrNull()?.streams?.firstOrNull()?.id
                if (sections.available.isNotEmpty()) Text("Available (${sections.available.size})", fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, color = Color(0xFF93DAB3))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val columns = (maxWidth / 320.dp).toInt().coerceIn(1, 4)
                    val cardWidth = with(androidx.compose.ui.platform.LocalDensity.current) {
                        ((maxWidth.roundToPx() - 8.dp.roundToPx() * (columns - 1)) / columns).toDp()
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        sections.available.forEach { server -> key(server.id) {
                            ServerPlaybackTile(server, state.selectedId, firstQuality, entry, cardWidth, play, state.downloadMode)
                        } }
                    }
                }
                if (state.loading && sections.pending.isNotEmpty()) {
                    Text("Checking servers · ${tiles.size - sections.pending.size}/${tiles.size} checked", fontSize = 12.sp,
                        color = Color(0xFFADB5C5))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        (sections.pending + sections.unavailable).forEach { server -> key(server.id) {
                            ServerStatusChip(server, false, false) {}
                        } }
                    }
                } else if (!state.loading) {
                    if (sections.unavailable.isNotEmpty()) {
                        SourcePickerButton("Unavailable (${sections.unavailable.size})", { showUnavailable = !showUnavailable },
                            Modifier.widthIn(max = 260.dp), icon = if (showUnavailable) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            compact = true)
                        if (showUnavailable) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sections.unavailable.forEach { server -> ServerStatusChip(server.copy(state = ServerCheck.FAILED), false, false) {} }
                        }
                    }
                    if (sections.pending.isNotEmpty()) {
                        SourcePickerButton("Not checked (${sections.pending.size})", { showNotChecked = !showNotChecked },
                            Modifier.widthIn(max = 260.dp), icon = if (showNotChecked) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            compact = true)
                        if (showNotChecked) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sections.pending.forEach { server -> ServerStatusChip(server, false, false) {} }
                        }
                    }
                }
                if (!state.downloadMode && state.target.series && state.target.provider in listOf(AlternateSourceProvider.AUTO, AlternateSourceProvider.FLIXQUEST))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(state.preferSeriesServer, prefer)
                        Text("Prefer chosen server for this series", fontSize = 12.sp)
                    }

                }
                HorizontalDivider(color = Color(0xFF303644))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!state.downloadMode) SourcePickerButton("Close", close, Modifier.weight(.8f))
                if (state.downloadMode && downloadTorrents != null) SourcePickerButton("Torrent", downloadTorrents,
                    Modifier.weight(1f).semantics { contentDescription = "Download using torrent" }, icon = Icons.Default.Download)
                SourcePickerButton(if (state.streams.isEmpty()) "Find sources" else "Refresh", {
                    optionsEntry.requestFocus()
                    search(editedTarget())
                }, Modifier.weight(1.2f).focusRequester(footerEntry).then(if (state.streams.isEmpty()) Modifier.focusRequester(entry) else Modifier),
                    enabled = !state.loading && validInput, icon = Icons.Default.Refresh)
                }
            }
        }
    }
}

@Composable
private fun CompactSourceProgress(state: AlternateSourcePickerState) {
    val good = successfulSourceServers(state).size
    val checked = state.serverChecks.count { it.state in listOf(ServerCheck.FOUND, ServerCheck.FAILED) }
    Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(Icons.Default.PlayArrow, null, Modifier.size(28.dp), tint = NikColors.primary)
        Text(if (state.error != null) "Video not ready yet" else "Getting your video ready", style = MaterialTheme.typography.titleLarge)
        Text(state.request.series?.title ?: state.target.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium)
        if (checked == 0) LinearProgressIndicator(Modifier.fillMaxWidth().height(5.dp))
        else LinearProgressIndicator(progress = { (good / 3f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(5.dp))
        Text(when {
            state.error != null -> "We couldn't find a playable video. Open Details to adjust the search."
            good >= 3 -> "Preparing the best available quality..."
            good > 0 -> "Checking video quality..."
            else -> "Finding available streams..."
        }, color = Color(0xFFB8C0CE), style = MaterialTheme.typography.bodyMedium)
        Text("Starts as soon as a suitable video is ready.", color = Color(0xFF8F9AAB), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ServerPlaybackTile(server: SourceServerStatus, selectedId: String?, firstQuality: String?,
    entry: FocusRequester, cardWidth: androidx.compose.ui.unit.Dp, play: (String) -> Unit, download: Boolean = false) {
    var expanded by remember(server.id) { mutableStateOf(false) }
    val expandEntry = remember { FocusRequester() }
    val best = server.streams.firstOrNull() ?: return
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val style = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium)
    val name = sourceServerDisplayName(server)
    val confidenceContext = androidx.compose.ui.platform.LocalContext.current
    val confidenceOwner = LocalViewingOwner.current
    val confidence = remember(server.id) { com.nikhil.niktv.data.SourceConfidenceStore.read(confidenceContext, confidenceOwner,
        if (server.id.startsWith("flixquest:")) server.id else server.id) }
    val labels = alternateQualityChoiceLabels(server.streams)
    val qualityWidths = labels.map { label ->
        with(density) { measure.measure(androidx.compose.ui.text.AnnotatedString(label), style).size.width.toDp() + 12.dp }.coerceIn(48.dp, 160.dp)
    }
    val bestHeight = sourceStreamHeight(best)
    androidx.activity.compose.BackHandler(enabled = expanded) {
        expandEntry.requestFocus()
        expanded = false
    }
    Surface(color = Color(0xFF222936), shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFF3C4657)), modifier = Modifier.width(cardWidth)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun Identity(modifier: Modifier) {
                Row(modifier, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("\u2713", fontSize = 15.sp, color = Color(0xFF72D5A0))
                    Text(name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (bestHeight > 0) "${bestHeight}p" else "Auto",
                        fontSize = 11.sp, color = Color(0xFFADB5C5))
                }
            }
            @Composable fun RowScope.Actions() {
                SourcePickerButton(if (download) "Download best" else "Play best", { play(best.id) },
                    Modifier.weight(1.1f).semantics { contentDescription = "$name: ${if (download) "download" else "play"} best, ${labels.first()}" }
                        .then(if (best.id == firstQuality) Modifier.focusRequester(entry) else Modifier),
                    chosen = best.id == selectedId, icon = if (download) Icons.Default.Download else Icons.Default.PlayArrow, compact = true)
                SourcePickerButton("${server.streams.size} ${if (server.streams.size == 1) "link" else "links"}",
                    { expanded = !expanded }, Modifier.weight(1f).focusRequester(expandEntry)
                        .semantics { contentDescription = "$name: ${if (expanded) "hide" else "show"} available links" },
                    chosen = expanded, icon = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, compact = true)
            }
            Identity(Modifier.fillMaxWidth())
            if (confidence.samples > 0) Text("${(confidence.score * 100).toInt()}% confidence · ${confidence.samples} checks",
                fontSize = 11.sp, color = Color(0xFFADB5C5))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Actions() }
            if (expanded) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                server.streams.forEachIndexed { index, stream -> key(stream.id) {
                    SourcePickerButton(labels[index], { play(stream.id) },
                        Modifier.width(qualityWidths[index]).semantics { contentDescription = "$name: ${labels[index]}" },
                        chosen = stream.id == selectedId, compact = true)
                } }
            }
        }
    }
}

@Composable
private fun ServerStatusChip(server: SourceServerStatus, chosen: Boolean, enabled: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(onClick = click, enabled = enabled, shape = shape,
        modifier = Modifier.widthIn(max = 190.dp).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = "${server.name}: ${server.state.name.lowercase()}"; selected = chosen },
        color = when { focused -> Color(0xFF354052); chosen -> Color(0xFF55202D); else -> Color(0xFF272D39) },
        border = BorderStroke(2.dp, when { focused -> Color.White; chosen -> Color(0xFFED536A); else -> Color.Transparent })) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (server.state == ServerCheck.CHECKING) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color(0xFFFF8C9E))
            else Text(when (server.state) { ServerCheck.FOUND -> "\u2713"; ServerCheck.FAILED -> "\u2715"; else -> "\u00b7" },
                fontSize = 13.sp, color = when (server.state) { ServerCheck.FOUND -> Color(0xFF72D5A0); ServerCheck.FAILED -> Color(0xFFFF8C9E); else -> Color(0xFFADB5C5) })
            Text(sourceServerDisplayName(server), fontSize = 12.sp, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SourcePickerButton(label: String, click: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, chosen: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, compact: Boolean = false, iconOnly: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val config = LocalConfiguration.current
    val dense = config.smallestScreenWidthDp >= 600 || config.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (dense) 40.dp else 48.dp) {
    Surface(onClick = click, enabled = enabled,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.semantics { selected = chosen },
        shape = RoundedCornerShape(10.dp), contentColor = if (enabled) Color.White else Color(0xFF7E8797),
        color = when { focused -> Color(0xFF354052); chosen -> Color(0xFF55202D); else -> Color(0xFF272D39) },
        border = BorderStroke(if (focused) 2.dp else 1.dp,
            when { focused -> Color.White; chosen -> Color(0xFFED536A); else -> Color(0xFF414B5D) })) {
        Row(Modifier.heightIn(min = if (dense) 40.dp else if (compact) 44.dp else 48.dp).padding(horizontal = if (iconOnly || icon == Icons.Default.Close) 0.dp else if (compact) 4.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) Icon(icon, if (iconOnly || icon == Icons.Default.Close) label else null, Modifier.size(18.dp))
            if (!iconOnly && icon != Icons.Default.Close) {
                if (icon != null) Spacer(Modifier.width(6.dp))
                Text(label, fontSize = if (compact) 12.sp else 13.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1, softWrap = false)
            }
        }
    }
    }
}

internal data class AlternateServerRow(val title: String, val streams: List<AlternateStream>)
internal fun alternateServerRows(streams: List<AlternateStream>): List<AlternateServerRow> =
    streams.filter { it.route == com.nikhil.niktv.data.AlternatePlaybackRoute.NATIVE }
        .groupBy { if (it.route == com.nikhil.niktv.data.AlternatePlaybackRoute.NATIVE) it.label.substringAfter(" · ", it.label)
            else it.label.substringBefore(" · ") }
        .map { (title, choices) -> AlternateServerRow(title, choices) }

internal fun alternateQualityLabel(stream: AlternateStream): String = when {
    stream.route == com.nikhil.niktv.data.AlternatePlaybackRoute.CNO_WEB -> "Web player"
    stream.route != com.nikhil.niktv.data.AlternatePlaybackRoute.NATIVE -> "Play"
    stream.height != null -> "${stream.height}p"
    else -> stream.label.substringBefore(" · ").takeIf { it == "Auto" || it.startsWith("Quality ") } ?: "Auto"
}

/** Preserve distinct mirrors, but never present indistinguishable quality choices. */
internal fun alternateQualityChoiceLabels(streams: List<AlternateStream>): List<String> {
    val bases = streams.map { stream ->
        alternateQualityLabel(stream) + (stream.sourceVariant?.takeUnless { stream.label.substringAfter(" · ").endsWith(it, ignoreCase = true) }?.let { " · ${it.replaceFirstChar(Char::uppercaseChar)}" } ?: "")
    }
    val counts = bases.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return bases.map { base ->
        if (counts.getValue(base) == 1) base else {
            val number = (seen[base] ?: 0) + 1
            seen[base] = number
            "$base $number"
        }
    }
}

/** Remote focus is navigation; only a completed Select/touch gesture starts editing. */
@Composable
private fun AlternateSourceInput(value: String, change: (String) -> Unit, label: String, enabled: Boolean,
    modifier: Modifier, type: KeyboardType = KeyboardType.Text,
    entryFocus: FocusRequester? = null, navigate: (Key) -> Boolean = { false }, prominent: Boolean = false) {
    var editing by remember { mutableStateOf(false) }
    val localFocus = remember { FocusRequester() }
    val focus = entryFocus ?: localFocus
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    fun activate() {
        if (!enabled) return
        editing = true
        scope.launch { withFrameNanos { }; focus.requestFocus(); keyboard?.show() }
    }
    OutlinedTextField(value, change, label = { Text(label, fontSize = 12.sp) }, singleLine = true, enabled = enabled,
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = if (prominent) 18.sp else 14.sp,
            fontWeight = if (prominent) FontWeight.SemiBold else FontWeight.Normal), shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = Color(0xFFED536A), unfocusedBorderColor = Color(0xFF465064),
            focusedLabelColor = Color(0xFFFF8C9E), unfocusedLabelColor = Color(0xFFADB5C5),
            cursorColor = Color(0xFFFF6778)),
        readOnly = !editing, keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { editing = false; keyboard?.hide() }),
        modifier = modifier.focusRequester(focus).onFocusChanged {
            if (!it.isFocused) { editing = false; keyboard?.hide() }
        }.onPreviewKeyEvent {
            val direction = when (it.key) {
                Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
                Key.DirectionRight -> androidx.compose.ui.focus.FocusDirection.Right
                else -> null
            }
            if (!editing && direction != null) {
                if (it.type == KeyEventType.KeyDown && !navigate(it.key)) focusManager.moveFocus(direction)
                true
            } else if (!editing && it.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                if (it.type == KeyEventType.KeyUp) activate()
                true
            } else false
        }.pointerInput(enabled) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (waitForUpOrCancellation(pass = PointerEventPass.Initial) != null) activate()
            }
        })
}

internal fun alternateHistoryProvider(selected: AlternateSourceProvider, label: String): AlternateSourceProvider {
    if (selected != AlternateSourceProvider.AUTO) return selected
    return when {
        label.contains("MovieBox", true) -> AlternateSourceProvider.MOVIEBOX
        label.contains("HDHub4u", true) -> AlternateSourceProvider.HDHUB4U
        label.contains("Abibli", true) -> AlternateSourceProvider.ABIBLI
        label.contains("7Movies", true) -> AlternateSourceProvider.SEVEN_MOVIES
        label.contains("OnlyFlix", true) -> AlternateSourceProvider.ONLYFLIX
        label.contains("FlixQuest", true) -> AlternateSourceProvider.FLIXQUEST
        label.contains("Movy", true) -> AlternateSourceProvider.MOVY
        label.contains("Unity", true) -> AlternateSourceProvider.STREAMING_UNITY
        label.contains("Athena", true) -> AlternateSourceProvider.ATLANTIC_ATHENA
        label.contains("Primevid", true) -> AlternateSourceProvider.RIVE_PRIMEVIDS
        label.contains("Citadel", true) -> AlternateSourceProvider.RIVE_CITADEL
        else -> selected
    }
}

internal fun alternateResumeStream(streams: List<AlternateStream>, preferredHeight: Int?): AlternateStream? =
    streams.filter { preferredHeight != null && sourceStreamHeight(it) == preferredHeight }
        .maxByOrNull(::sourceStreamHeight) ?: streams.maxByOrNull(::sourceStreamHeight)

/** Start on the first resolved HD source; later results never replace playback. */
internal fun alternateEarlyStream(streams: List<AlternateStream>): AlternateStream? =
    streams.firstOrNull { sourceStreamHeight(it) >= 1080 }
