package com.nikhil.niktv.ui

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.data.OfflineDownloadInfo
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.OfflineMediaDownload
import kotlinx.coroutines.flow.*
import java.security.MessageDigest

internal data class MediaDownloadBadgeState(val percent: Int?, val ready: Boolean = false,
    val complete: Boolean = false, val paused: Boolean = false, val cached: Boolean = false,
    val warning: String? = null, val offline: Boolean = false) {
    val label: String get() = when {
        complete -> "Downloaded"
        paused -> "Paused" + (percent?.let { " · $it%" } ?: "")
        ready -> "Ready to play" + (percent?.let { " · $it%" } ?: "")
        cached -> "Cached" + (percent?.let { " · $it%" } ?: "")
        percent != null -> "Downloading · $percent%"
        else -> "Preparing download"
    }
}
internal fun mediaDownloadBadgeState(downloaded: Long, total: Long, ready: Boolean = false,
    paused: Boolean = false, warning: String? = null): MediaDownloadBadgeState = MediaDownloadBadgeState(
    percent = if (total > 0) ((downloaded.coerceIn(0, total).toDouble() / total) * 100).toInt()
        .coerceAtMost(if (downloaded < total) 99 else 100) else null,
    ready = ready, complete = total > 0 && downloaded >= total, paused = paused, warning = warning)

/** Byte counters stay local, viewer-scoped and bounded. No signed source link is retained. */
internal object MediaDownloadBadges {
    private data class Key(val owner: UserScope, val identity: String)
    private val values = MutableStateFlow<Map<Key, MediaDownloadBadgeState>>(emptyMap())
    private fun mediaKey(item: MediaItem, series: MediaItem? = null): String {
        val id = series?.externalTmdbId ?: item.externalTmdbId
        val episode = item.episodeNumber
        return if (id != null) "tmdb:${if (episode != null || series != null) "tv" else "movie"}:$id:${item.seasonNumber ?: 0}:${episode ?: 0}"
            else "media:${item.id}"
    }
    private fun sourceKey(source: String) = "source:" + MessageDigest.getInstance("SHA-256")
        .digest(source.toByteArray()).joinToString("") { "%02x".format(it) }
    fun publish(owner: UserScope?, item: MediaItem, status: MediaDownloadBadgeState, series: MediaItem? = null,
        source: String? = null) {
        owner ?: return
        val keys = listOfNotNull(Key(owner, mediaKey(item, series)), source?.let { Key(owner, sourceKey(it)) })
        values.update { previous ->
            if (keys.all { previous[it] == status }) previous else LinkedHashMap(previous).apply {
                keys.forEach { put(it, status) }
                while (size > 256) remove(this.keys.first())
            }
        }
    }
    fun pause(owner: UserScope?, item: MediaItem, source: String? = null) {
        owner ?: return
        val keys = listOfNotNull(Key(owner, mediaKey(item)), source?.let { Key(owner, sourceKey(it)) })
        values.update { old -> old.toMutableMap().apply {
            keys.forEach { key -> put(key, (get(key) ?: MediaDownloadBadgeState(null)).copy(paused = true, cached = false)) }
        } }
    }
    fun cached(owner: UserScope?, item: MediaItem, series: MediaItem? = null, source: String? = null) {
        owner ?: return
        val keys = listOfNotNull(Key(owner, mediaKey(item, series)), source?.let { Key(owner, sourceKey(it)) })
        values.update { old -> old.mapValues { (key, value) ->
            if (key in keys && !value.complete) value.copy(ready = false, paused = false, cached = true) else value
        } }
    }
    fun publishOffline(owner: UserScope?, entries: List<OfflineMediaDownload>, infos: Map<String, OfflineDownloadInfo>) {
        owner ?: return
        val refreshed = linkedMapOf<Key, MediaDownloadBadgeState>()
        // Library order is newest first. Keep active transfers visible even if
        // the viewer has thousands of older completed episodes.
        for (completed in listOf(false, true)) {
            for (entry in entries) {
                if (refreshed.size >= 256) break
                val info = infos[entry.key] ?: continue
                if ((info.status == OfflineDownloadStatus.COMPLETE) != completed ||
                    info.status == OfflineDownloadStatus.FAILED || info.status == OfflineDownloadStatus.MISSING) continue
                val value = mediaDownloadBadgeState(info.bytesDownloaded, info.totalBytes ?: 0,
                    paused = info.status == OfflineDownloadStatus.PAUSED).copy(
                    complete = info.status == OfflineDownloadStatus.COMPLETE, offline = true)
                refreshed.putIfAbsent(Key(owner, mediaKey(entry.media, entry.series)), value)
                if (refreshed.size < 256 && entry.sourceUrl.isNotBlank())
                    refreshed.putIfAbsent(Key(owner, sourceKey(entry.sourceUrl)), value)
            }
        }
        values.update { old -> LinkedHashMap(old.filterNot { (key, value) -> key.owner == owner && value.offline }).apply {
            putAll(refreshed)
            while (size > 256) remove(keys.first())
        } }
    }
    fun observe(owner: UserScope?, item: MediaItem?, series: MediaItem? = null, source: String? = null): Flow<MediaDownloadBadgeState?> {
        val key = owner?.let { viewer -> source?.let { Key(viewer, sourceKey(it)) }
            ?: item?.let { Key(viewer, mediaKey(it, series)) } }
        return values.map { key?.let(it::get) }.distinctUntilChanged()
    }
    fun observeSources(owner: UserScope?, sources: List<String>): Flow<MediaDownloadBadgeState?> {
        val keys = owner?.let { viewer -> sources.map { Key(viewer, sourceKey(it)) } }.orEmpty()
        return values.map { state -> keys.firstNotNullOfOrNull { state[it] } }.distinctUntilChanged()
    }
}

@Composable
internal fun observedMediaDownloadBadge(item: MediaItem? = null, series: MediaItem? = null,
    source: String? = null): MediaDownloadBadgeState? {
    val owner = LocalViewingOwner.current
    val flow = remember(owner, item?.id, item?.seasonNumber, item?.episodeNumber, series?.id, source) {
        MediaDownloadBadges.observe(owner, item, series, source)
    }
    val value by flow.collectAsStateWithLifecycle(null)
    return value
}

@Composable
internal fun observedSourceDownloadBadge(sources: List<String>): MediaDownloadBadgeState? {
    val owner = LocalViewingOwner.current
    val flow = remember(owner, sources) { MediaDownloadBadges.observeSources(owner, sources) }
    val value by flow.collectAsStateWithLifecycle(null)
    return value
}

@Composable
internal fun MediaDownloadBadge(item: MediaItem? = null, modifier: Modifier = Modifier,
    series: MediaItem? = null, source: String? = null, compact: Boolean = false) {
    val value = observedMediaDownloadBadge(item, series, source)
    value?.let { badge -> Surface(modifier, shape = RoundedCornerShape(5.dp), color = Color(0xE51A3735), contentColor = Color(0xFFAAE8D8)) {
        val text = if (!compact || badge.percent == null) badge.label else when {
            badge.complete -> "Downloaded"
            badge.paused -> "Paused · ${badge.percent}%"
            badge.ready -> "Ready · ${badge.percent}%"
            badge.cached -> "Cached · ${badge.percent}%"
            else -> "↓ ${badge.percent}%"
        }
        Text(text, Modifier.padding(horizontal = 5.dp, vertical = 2.dp), fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
    } }
}
