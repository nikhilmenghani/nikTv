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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nikhil.niktv.data.OfflineDownloadInfo
import com.nikhil.niktv.data.OfflineDownloadStatus.*
import com.nikhil.niktv.model.OfflineMediaDownload
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.*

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
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TransferFilter.entries.forEach { item ->
            val selected = filter == item
            Surface(onClick = {
                if (!selected) { filter = item; scroll.requestScrollToItem(0) }
            }, modifier = Modifier.focusRequester(filters.getValue(item))
                .then(if (item == TransferFilter.ALL) entry("downloads-back") else Modifier)
                .onFocusChanged { if (it.hasFocus) focusedKey = null }
                .semantics { this.selected = selected }.heightIn(min = 44.dp)
                .remoteFocusFrame(RoundedCornerShape(22.dp)),
                shape = RoundedCornerShape(22.dp), color = if (selected) NikColors.primary else Color.Transparent) {
                Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    Text("${item.label} ${all.count { item.matches(it.info) }}", color = Color.White, fontSize = 12.sp)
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
        TransferBar(1f - free.toFloat() / total, if (low) tint else NikColors.primary)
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
    val controllable = request.startsWith(TorrentOfflineDownloads.PREFIX) && info != null &&
        info.status != MISSING && file?.state != "cancelled"
    val muted = Color(0xFFBFC5D0)
    val more = remember { FocusRequester() }
    var options by remember { mutableStateOf(false) }
    val redownload = LocalRedownloadOffline.current
    var choose by remember(request) { mutableStateOf(false) }
    if (choose) TorrentFileSelectionSheet(request) { choose = false; model.refreshTransfers() }
    fun close() { options = false; more.requestFocus() }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Color(0xFF191D26),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .11f))) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val poster = media?.series?.logo ?: media?.media?.logo
            if (poster != null) AsyncImage(poster, null, Modifier.size(76.dp, 114.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (media != null && media.requestId.startsWith(TorrentOfflineDownloads.PREFIX)) {
                    val owner = LocalViewingOwner.current
                    val context = LocalContext.current
                    val release by produceState<String?>(null, owner, media.requestId, media.fileType) {
                        value = owner?.let { TorrentOfflineLibrary.metadata(context, it, media) }
                            ?.fileName?.substringAfterLast('/')?.takeIf { it != row.label }
                    }
                    release?.let {
                        Text(it, color = muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(info?.preparation ?: file?.error ?: when (info?.status) {
                    COMPLETE -> "✓  Ready offline"
                    DOWNLOADING -> torrentTransferLabel(info.bytesDownloaded, info.totalBytes, info.bytesPerSecond)
                    FAILED -> "Download interrupted"
                    MISSING -> "File missing"
                    PAUSED -> "Paused"
                    QUEUED -> "Queued"
                    null -> "Checking download…"
                }, color = if (done) Color(0xFF9FE6CA) else muted, fontSize = 13.sp, lineHeight = 16.sp)
                if (info?.preparation != null && info.status == DOWNLOADING) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = NikColors.primary)
                } else if (info != null && info.preparation == null) {
                    if (!done) TransferBar((info.percent ?: 0f) / 100, if (resume) muted else NikColors.primary)
                    val total = info.totalBytes?.takeIf { it > 0 }?.let(::torrentSize)
                    val size = listOfNotNull(torrentSize(info.bytesDownloaded), total).joinToString(" / ")
                    Text(if (done) total ?: torrentSize(info.bytesDownloaded) else size + (info.percent?.let { " · ${it.toInt()}%" } ?: ""),
                        fontSize = 12.sp, lineHeight = 16.sp, color = muted)
                    if (done) TorrentButton(if (file == null) "Play" else "Open",
                        if (file == null) Icons.Default.PlayArrow else Icons.Default.OpenInNew,
                        Modifier.height(44.dp).then(entry), primary = true,
                        onClick = { if (media != null) play(media) else file?.let(model::openFileDownload) })
                    if (info.status == DOWNLOADING) Text(listOfNotNull(info.bytesPerSecond?.let { "${torrentSize(it)}/s" },
                        info.seeders?.let { "$it seeds" }).joinToString(" · "), color = muted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TorrentButton("Download options", Icons.Default.MoreVert, Modifier.size(44.dp).focusRequester(more)
                    .then(if (!controllable && !done) entry else Modifier), iconOnly = true, onClick = { options = true })
                if (info?.needsFile == true) TorrentButton("Choose file", Icons.Default.List,
                    Modifier.size(44.dp).then(entry), iconOnly = true, onClick = { choose = true })
                else if (!done && controllable) TorrentButton(if (resume) "Resume" else "Pause",
                    if (resume) Icons.Default.PlayArrow else Icons.Default.Pause,
                    Modifier.size(44.dp).then(entry), iconOnly = true, onClick = { model.controlTransfer(request, resume) })
                if (done) TorrentButton("Share", Icons.Default.Share, Modifier.size(44.dp), iconOnly = true,
                    onClick = { if (media != null) model.shareDownload(media) else file?.let(model::shareFileDownload) })
                TileActionsDropdown(options, ::close) {
                    if (info?.needsFile == true) NikDropdownMenuItem(text = { Text("Choose file") }, onClick = { close(); choose = true })
                    else if (resume && controllable) NikDropdownMenuItem(text = { Text("Resume download") },
                        onClick = { close(); model.controlTransfer(request, true) })
                    if (info?.preparation == null && media != null && redownload != null) NikDropdownMenuItem(text = { Text("Redownload") }, onClick = { close(); redownload(media) })
                    if (info?.seeders != null && info.status == DOWNLOADING)
                        Text("${info.seeders} seeders · ${info.leechers ?: 0} leechers", Modifier.padding(12.dp))
                    NikDropdownMenuItem(text = { Text("Delete download") }, onClick = {
                        options = false
                        restore()
                        if (media != null) model.removeDownload(media) else file?.let(model::removeFileDownload)
                    })
                }
            }
        }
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
