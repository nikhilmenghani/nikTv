package com.nikhil.niktv.torrent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nikhil.niktv.data.OfflineDownloadInfo
import com.nikhil.niktv.data.OfflineDownloadStatus.*
import com.nikhil.niktv.discovery.DiscoveryAction
import com.nikhil.niktv.model.OfflineMediaDownload
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.*

internal data class TransferTags(val quality: String?, val detail: String)

private val releaseSeparator = Regex("[^a-z0-9]+")
private val releaseFormats = listOf("HDTS", "HDTC", "HDCAM", "CAM", "REMUX", "WEB-DL", "WEBRip", "BluRay", "BRRip", "BDRip", "HDTV")
private val releaseLanguages = listOf("English", "Hindi", "Urdu", "Tamil", "Telugu", "Malayalam", "Kannada",
    "Marathi", "Punjabi", "Bengali", "Gujarati", "Korean", "Japanese", "French", "Spanish", "German")
private val releaseCodecs = listOf("x264", "x265", "HEVC", "AV1", "H264", "H265")

internal fun transferTags(name: String): TransferTags {
    if (name.isBlank()) return TransferTags(null, "")
    val normalized = name.lowercase().replace(releaseSeparator, " ")
        .replace("web dl", "webdl").replace("web rip", "webrip").replace("blu ray", "bluray")
        .replace("h 264", "h264").replace("h 265", "h265")
    val tokens = normalized.split(' ').toSet()
    val format = releaseFormats.firstOrNull { it.lowercase().replace("-", "") in tokens }
    val language = releaseLanguages.firstOrNull { it.lowercase() in tokens }
    val codec = releaseCodecs.firstOrNull { it.lowercase() in tokens }
    return TransferTags(torrentQuality(normalized), listOfNotNull(format, language ?: codec).joinToString(" · "))
}

internal enum class TransferFilter(val label: String) {
    ALL("All"), ACTIVE("Active"), PAUSED_ONLY("Paused"), READY("Ready");
    fun matches(info: OfflineDownloadInfo?) = when (this) {
        ALL -> true
        ACTIVE -> info?.status == DOWNLOADING || info?.status == QUEUED
        PAUSED_ONLY -> info?.status == PAUSED
        READY -> info?.status == COMPLETE
    }
}

internal data class TransferRow(val key: String, val label: String, val info: OfflineDownloadInfo? = null,
    val media: OfflineMediaDownload? = null, val file: TorrentDownloadJob? = null, val group: String? = null)

internal fun transferRows(state: TorrentPortalState): List<TransferRow> =
    state.downloads.map { TransferRow(it.key, it.media.title, state.downloadInfo[it.key], media = it) } +
        state.fileDownloads.filterNot { file -> file.setup != null && state.downloads.any {
            it.requestId == TorrentOfflineDownloads.PREFIX + file.id
        } }.map { file ->
            val status = when (file.state) {
                "complete" -> COMPLETE
                "downloading", "publishing" -> DOWNLOADING
                "paused" -> PAUSED
                "failed", "cancelled", "stopped" -> FAILED
                else -> QUEUED
            }
            TransferRow("file:${file.id}", file.title, if (file.setup != null) file.preparationInfo(status) else OfflineDownloadInfo(status,
                (file.bytes * 100f / file.sizeBytes.coerceAtLeast(1)).coerceIn(0f, 100f), file.bytes,
                file.sizeBytes, file.seeders, file.leechers, file.bytesPerSecond), file = file)
        }

internal fun groupedTransfers(rows: List<TransferRow>, expanded: List<String>): List<TransferRow> = buildList {
    val groups = rows.groupBy { it.media?.series?.id }
    val seen = mutableSetOf<String>()
    for (row in rows) {
        val series = row.media?.series
        if (series == null) { add(row); continue }
        val id = "show:${series.id}"
        if (!seen.add(id)) continue
        val episodes = groups.getValue(series.id)
        add(TransferRow(id, "${series.title} · ${episodes.size}", group = id))
        if (id !in expanded) continue
        for ((season, items) in episodes.groupBy { it.media?.media?.seasonNumber ?: -1 }.toSortedMap()) {
            val key = "$id:season:$season"
            val name = if (season < 0) "Episodes" else "Season $season"
            add(TransferRow(key, "$name · ${items.size}", group = key))
            if (key in expanded) addAll(items.sortedBy { it.media?.media?.episodeNumber })
        }
    }
}

@Composable internal fun ColumnScope.TransferList(state: TorrentPortalState, model: TorrentPortalViewModel,
    scroll: LazyListState, padding: PaddingValues, entry: (String) -> Modifier, play: (OfflineMediaDownload) -> Unit) {
    var filter by rememberSaveable { mutableStateOf(TransferFilter.ALL) }
    var expanded by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val all = remember(state.downloads, state.downloadInfo, state.fileDownloads) { transferRows(state) }
    val visible = remember(all, filter, expanded) { groupedTransfers(all.filter { filter.matches(it.info) }, expanded) }
    val filters = remember { TransferFilter.entries.associateWith { FocusRequester() } }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    fun restore() { filters.getValue(filter).requestFocus() }
    LaunchedEffect(visible, state.returnFocus) {
        val origin = state.returnFocus?.removePrefix("download:")
        if (origin != null && visible.none { it.key == origin }) {
            val target = all.firstOrNull { it.key == origin }
            if (target != null) {
                if (!filter.matches(target.info)) filter = TransferFilter.ALL
                target.media?.series?.let { series ->
                    val id = "show:${series.id}"
                    expanded = ArrayList((expanded + id + "${id}:season:${target.media.media.seasonNumber ?: -1}").distinct())
                }
                return@LaunchedEffect
            }
        }
        val index = visible.indexOfFirst { it.key == origin }
        if (index >= 0 && scroll.layoutInfo.visibleItemsInfo.none { it.key == origin }) scroll.scrollToItem(index)
        if (origin == null && focusedKey != null && visible.none { it.key == focusedKey }) {
            focusedKey = null
            restore()
        }
    }
    val filterShape = RoundedCornerShape(10.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tabWidth = ((maxWidth - 18.dp) / 4).coerceIn(74.dp, 132.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TransferFilter.entries.forEach { item ->
                val selected = filter == item
                Surface(onClick = {
                    if (!selected) { filter = item; scroll.requestScrollToItem(0) }
                }, modifier = Modifier.focusRequester(filters.getValue(item))
                    .then(if (item == TransferFilter.ALL) entry("downloads-back") else Modifier)
                    .onFocusChanged { if (it.hasFocus) focusedKey = null }
                    .semantics { this.selected = selected }.heightIn(min = 44.dp)
                    .widthIn(min = tabWidth).remoteFocusFrame(filterShape),
                    shape = filterShape, color = if (selected) NikColors.primary.copy(alpha = .18f) else Color(0xFF191D26),
                    border = BorderStroke(1.dp, if (selected) NikColors.primary else Color.White.copy(alpha = .11f))) {
                    Box(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                        Text("${item.label} ${all.count { item.matches(it.info) }}", maxLines = 1,
                            color = if (selected) Color.White else Color(0xFFBFC5D0), fontWeight = FontWeight.Medium, fontSize = 12.sp)
                    }
                }
            }
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = padding) {
        if (visible.isEmpty()) item {
            Text(if (all.isEmpty()) "Touch and hold a source to download it for later." else "No ${filter.label.lowercase()} downloads.",
                color = Color.LightGray, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
        }
        items(visible, key = { it.key }) { row ->
            val group = row.group
            val focus = Modifier.onFocusChanged { if (it.hasFocus) focusedKey = row.key }.focusGroup()
            if (group != null) {
                val open = group in expanded
                Surface(onClick = {
                    expanded = ArrayList(if (open) expanded - group else expanded + group)
                }, modifier = Modifier.fillMaxWidth().then(focus).remoteFocusFrame(RoundedCornerShape(14.dp)),
                    shape = RoundedCornerShape(14.dp), color = Color(0xFF20232E)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.label, Modifier.weight(1f), color = Color.White)
                        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (open) "Collapse" else "Expand")
                    }
                }
            } else TransferCard(row, model, focus, entry("download:${row.key}"), play, ::restore)
        }
        item(key = "device-storage") { TransferStorage() }
    }
}

@Composable private fun TransferStorage() {
    val dir = LocalContext.current.filesDir
    val space by produceState<Pair<Long, Long>?>(null, dir) {
        while (isActive) {
            value = withContext(Dispatchers.IO) { dir.usableSpace to dir.totalSpace }
            delay(15000)
        }
    }
    val (free, total) = space ?: return
    if (total <= 0) return
    val low = free < 1024L * 1024 * 1024
    val tint = if (low) Color(0xFFFFBC70) else Color.LightGray
    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Storage, null, Modifier.size(18.dp), tint = tint)
            Text(if (low) "Low storage" else "Device storage", Modifier.weight(1f).padding(start = 8.dp), fontSize = 13.sp, color = tint)
            Text("${torrentSize(free)} free", fontSize = 13.sp, color = tint)
        }
        TransferBar(1f - free.toFloat() / total, if (low) tint else Color(0xFF818EA6))
    }
}

@Composable private fun TransferBar(progress: Float, tint: Color) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = .16f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(tint))
    }
}

@Composable private fun TransferCard(row: TransferRow, model: TorrentPortalViewModel, modifier: Modifier,
    entry: Modifier, play: (OfflineMediaDownload) -> Unit, restore: () -> Unit) {
    val info = row.info
    val file = row.file
    val media = row.media
    val done = info?.status == COMPLETE
    val resume = info?.status == PAUSED || info?.status == FAILED
    val request = media?.requestId ?: TorrentOfflineDownloads.PREFIX + file?.id
    val controllable = (request.startsWith(TorrentOfflineDownloads.PREFIX) ||
        request.startsWith(com.nikhil.niktv.data.ManagedDownloads.PREFIX)) && info != null &&
        info.status != MISSING && file?.state != "cancelled"
    val muted = Color(0xFFBFC5D0)
    val more = remember { FocusRequester() }
    var options by remember { mutableStateOf(false) }
    val redownload = LocalRedownloadOffline.current
    var choose by remember(request) { mutableStateOf(false) }
    if (choose) TorrentFileSelectionSheet(request) { choose = false; model.refreshTransfers() }
    fun close() { options = false; more.requestFocus() }
    val owner = LocalViewingOwner.current
    val context = LocalContext.current
    val storedName by produceState<String?>(null, owner, request, media?.fileType, info?.preparation != null) {
        value = if (owner != null && media != null && request.startsWith(TorrentOfflineDownloads.PREFIX))
            TorrentOfflineLibrary.metadata(context, owner, media)?.fileName else null
    }
    val name = (file?.fileName ?: storedName)?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }
    var confirmDeletion by remember(owner, request, media?.downloadId) { mutableStateOf(false) }
    if (confirmDeletion) {
        DeleteDownloadDialog(row.label, name,
            onDismiss = { confirmDeletion = false; more.requestFocus() },
            onConfirm = {
                confirmDeletion = false
                restore()
                if (media != null) model.removeDownload(media) else file?.let(model::removeFileDownload)
            })
    }
    val tags = remember(name) { transferTags(name.orEmpty()) }
    val title = if (name != null && row.label == name) name.substringBeforeLast('.').replace('.', ' ').replace('_', ' ')
        else row.label
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp), color = Color(0xFF191D26),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .09f))) {
        Row(Modifier.padding(10.dp).heightIn(min = 108.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val poster = media?.series?.logo ?: media?.media?.logo
            if (!poster.isNullOrBlank()) AsyncImage(poster, null, Modifier.size(72.dp, 108.dp)
                .clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (tags.quality != null || tags.detail.isNotEmpty()) {
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.quality?.let {
                            Text(it, Modifier.background(Color(0xFF303746), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp), color = Color.White,
                                fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (tags.detail.isNotEmpty()) Text(tags.detail, color = muted, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
                Spacer(Modifier.height(if (done) 16.dp else 10.dp))
                TransferStatus(info, file?.error, muted)
            }
            val hasAction = done || controllable || info?.needsFile == true
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val shape = RoundedCornerShape(10.dp)
                Surface(onClick = { options = true }, modifier = Modifier.size(44.dp).focusRequester(more)
                    .then(if (!hasAction) entry else Modifier).remoteFocusFrame(shape), shape = shape, color = Color.Transparent) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.MoreVert, "Download options", Modifier.size(22.dp), tint = muted)
                    }
                }
                if (hasAction) {
                    val (label, icon) = when {
                        info?.needsFile == true -> "Choose file" to Icons.Default.List
                        done && media == null -> "Open" to Icons.Default.OpenInNew
                        done -> "Play" to Icons.Default.PlayArrow
                        resume -> "Resume" to Icons.Default.PlayArrow
                        else -> "Pause" to Icons.Default.Pause
                    }
                    DiscoveryAction(label, icon, selected = done, iconOnly = true, modifier = Modifier.size(44.dp).then(entry)) {
                        when {
                            info?.needsFile == true -> choose = true
                            done -> if (media != null) play(media) else file?.let(model::openFileDownload)
                            else -> model.controlTransfer(request, resume)
                        }
                    }
                }
                if (options) DownloadOptions(info, name, ::close) {
                    if (done) TileSheetAction("Share", Icons.Default.Share) {
                        close()
                        if (media != null) model.shareDownload(media) else file?.let(model::shareFileDownload)
                    }
                    if (info?.needsFile == true) TileSheetAction("Choose file", Icons.Default.List) {
                        close(); choose = true
                    } else if (resume && controllable) TileSheetAction("Resume download", Icons.Default.PlayArrow) {
                        close(); model.controlTransfer(request, true)
                    }
                    if (info?.preparation == null && media != null && redownload != null)
                        TileSheetAction("Redownload", Icons.Default.Refresh) { close(); redownload(media) }
                    TileSheetAction("Delete download", Icons.Default.Delete) {
                        options = false
                        confirmDeletion = true
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferStatus(info: OfflineDownloadInfo?, error: String?, muted: Color) {
    val total = info?.totalBytes?.takeIf { it > 0 }?.let(::torrentSize)
    if (info?.status == COMPLETE) {
        val mint = Color(0xFF9FE6CA)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = mint)
            Text("Ready offline", Modifier.weight(1f), fontSize = 13.sp, lineHeight = 17.sp, color = mint)
            Text(total ?: torrentSize(info.bytesDownloaded), color = muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        return
    }
    val status = info?.preparation ?: error ?: when (info?.status) {
        DOWNLOADING -> torrentTransferLabel(info.bytesDownloaded, info.totalBytes, info.bytesPerSecond)
        FAILED -> "Download interrupted"
        MISSING -> "File missing"
        PAUSED -> "Paused"
        QUEUED -> info.retryMessage ?: "Queued"
        else -> "Checking download…"
    }
    val active = info?.status == DOWNLOADING
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (info == null || info.preparation != null || info.status == MISSING) {
            Text(status, color = muted, fontSize = 13.sp, lineHeight = 16.sp)
            if (active) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp), color = NikColors.primary)
            return@Column
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            info.percent?.let {
                Text("${it.toInt()}%", Modifier.padding(end = 6.dp), color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, lineHeight = 17.sp)
            }
            Text(if (info.percent != null) status.removePrefix("Downloading · ") else status,
                color = muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        TransferBar((info.percent ?: 0f) / 100, if (active) NikColors.primary else muted)
        val bytes = torrentSize(info.bytesDownloaded)
        val size = if (total == null) bytes else bytes.removeSuffix(" " + total.substringAfterLast(' ')) + " / " + total
        val speed = info.bytesPerSecond?.takeIf { active && it > 0 }?.let { " · ${torrentSize(it)}/s" }.orEmpty()
        Text(size + speed, fontSize = 12.sp, lineHeight = 16.sp, color = muted)
    }
}

@Composable
private fun DownloadOptions(info: OfflineDownloadInfo?, name: String?, close: () -> Unit, actions: @Composable ColumnScope.() -> Unit) {
    val entry = remember { TileMenuEntry() }
    CompositionLocalProvider(LocalTileMenuEntry provides entry) {
        ProgressiveOptionsSheet(close, modifier = Modifier.tileMenuEntry(entry), bodyFocus = entry.body,
            header = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Download options", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            if (info?.status == DOWNLOADING && info.seeders != null) {
                                Text("${info.seeders} seeders · ${info.leechers ?: 0} leechers",
                                    color = Color(0xFFBFC5D0), fontSize = 13.sp, lineHeight = 17.sp)
                            }
                        }
                        TileSheetCloseButton(close, Modifier.focusRequester(entry.close), label = "Close download options")
                    }
                    if (name != null) {
                        Text(name.replace(".", ".\u200B").replace("_", "_\u200B"),
                            Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * .24f)
                                .verticalScroll(rememberScrollState())
                                .clearAndSetSemantics { text = androidx.compose.ui.text.AnnotatedString(name) },
                            fontSize = 13.sp, lineHeight = 18.sp, color = Color(0xFFBFC5D0))
                    }
                }
            }, content = actions)
    }
}

@Composable
internal fun TorrentFileSelectionSheet(request: String, close: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalViewingOwner.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val files by produceState<List<TorrentFileChoice>?>(null, request, owner) {
        value = withContext(Dispatchers.IO) {
            TorrentOfflineDownloads.load(context, request.removePrefix(TorrentOfflineDownloads.PREFIX))
                ?.takeIf { it.owner == owner }?.setup?.choices.orEmpty()
        }
    }
    NikMenuSheet(true, close, title = "Choose file") {
        if (files == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (files.isNullOrEmpty()) Text("No files awaiting selection.")
        error?.let { Text(it) }
        error?.let { com.nikhil.niktv.ui.CopyErrorDiagnostics(it, "Torrent downloads") }
        files.orEmpty().forEach { file ->
            SourcePickerButton("${torrentPreparationFileName(file.name)} · ${torrentSize(file.size)}", {
                if (!busy && owner != null) {
                    busy = true
                    scope.launch {
                        try {
                            TorrentOfflineDownloads.chooseFile(context, request, owner, file.index)
                            close()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { error = "Could not queue the file. Please try again." }
                        finally { busy = false }
                    }
                }
            }, Modifier.fillMaxWidth())
        }
    }
}
