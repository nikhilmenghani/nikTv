package com.nikhil.niktv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nikhil.niktv.data.OfflineDownloadInfo
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.OfflineMediaDownload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** One observable snapshot shared by tiles, player controls and the downloads screen. */
internal data class ViewerDownloadSnapshot(val owner: UserScope?, val infos: Map<String, OfflineDownloadInfo>) {
    fun forViewer(viewer: UserScope?): Map<String, OfflineDownloadInfo> =
        if (viewer == owner) infos else emptyMap()
}

internal object OfflineDownloadSnapshots {
    private val refresh = MutableStateFlow(0L)
    val refreshRequests = refresh.asStateFlow()
    fun requestRefresh() { refresh.value++ }

    private val mutableState = MutableStateFlow(ViewerDownloadSnapshot(null, emptyMap()))
    val state = mutableState.asStateFlow()
    fun publish(value: ViewerDownloadSnapshot) { mutableState.value = value }
}

/** WorkManager futures, Media3 indices and DownloadManager cursors must never block Main. */
internal class OfflineDownloadStatusReader(private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private data class Completed(val requestId: String, val downloadId: Long, val checked: Long, val info: OfflineDownloadInfo)
    private val completed = mutableMapOf<String, Completed>()

    // One reader per viewer/collector. Only completed physical files are cached.
    // A replacement handle for the same episode always gets a fresh status.
    suspend fun read(entries: List<OfflineMediaDownload>, query: (OfflineMediaDownload) -> OfflineDownloadInfo):
        Map<String, OfflineDownloadInfo> = withContext(Dispatchers.IO) {
        val now = nowMillis()
        val result = HashMap<String, OfflineDownloadInfo>(entries.size)
        for (entry in entries) {
            currentCoroutineContext().ensureActive()
            val key = entry.key
            if (key in result) continue
            val cached = completed[key]
            if (cached != null && cached.requestId == entry.requestId && cached.downloadId == entry.downloadId &&
                now - cached.checked < COMPLETE_RECHECK_MS) {
                result[key] = cached.info
                continue
            }
            val info = try {
                query(entry)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A revoked URI or unavailable storage provider affects just
                // this file. Retry its status on a later sample.
                OfflineDownloadInfo(OfflineDownloadStatus.FAILED)
            }
            result[key] = info
            if (info.status == OfflineDownloadStatus.COMPLETE)
                completed[key] = Completed(entry.requestId, entry.downloadId, now, info)
            else completed.remove(key)
        }
        completed.keys.retainAll(result.keys)
        result
    }

    companion object { const val COMPLETE_RECHECK_MS = 60_000L }
}

internal fun offlineStatusPollDelay(infos: Collection<OfflineDownloadInfo>): Long {
    var interval = OfflineDownloadStatusReader.COMPLETE_RECHECK_MS
    for (info in infos) {
        when (info.status) {
            OfflineDownloadStatus.DOWNLOADING, OfflineDownloadStatus.QUEUED -> return 2_000L
            OfflineDownloadStatus.PAUSED -> interval = 5_000L
            else -> Unit
        }
    }
    return interval
}

@Composable
internal fun observedOfflineDownloadInfo(entry: OfflineMediaDownload?): OfflineDownloadInfo? {
    val entryKey = entry?.key ?: return null
    val owner = LocalViewingOwner.current
    return androidx.compose.runtime.key(owner, entryKey) {
        val info by remember {
            OfflineDownloadSnapshots.state.map { it.forViewer(owner)[entryKey] }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = null)
        info ?: OfflineDownloadInfo(OfflineDownloadStatus.QUEUED)
    }
}
