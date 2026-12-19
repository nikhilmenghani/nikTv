package com.nikhil.niktv.sports

import android.content.Context
import androidx.compose.runtime.*
import android.widget.Toast
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.OfflineMediaDownload
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal const val CRICKET_OFFLINE = "sports:cricbuzz"
internal val LocalHighlightDownload = staticCompositionLocalOf<((CricketHighlight) -> Unit)?> { null }

internal object CricketDownloads {
    private val mutex = Mutex()
    suspend fun enqueue(context: Context, owner: UserScope, video: CricketHighlight,
        region: String, version: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(canSaveCricket(context, owner))
            val store = ProfileStore(context).scoped(owner)
            val previous = store.offlineDownloads.first().firstOrNull { it.profileKey == CRICKET_OFFLINE && it.media.id == video.id }
            if (previous != null) {
                when (ManagedDownloads.info(context, previous.requestId).status) {
                    OfflineDownloadStatus.COMPLETE -> return@withLock "Already available offline"
                    OfflineDownloadStatus.PAUSED, OfflineDownloadStatus.FAILED -> {
                        ManagedDownloads.control(context, previous.requestId, owner, true)
                        return@withLock "Resuming highlight"
                    }
                    OfflineDownloadStatus.MISSING -> Unit
                    else -> return@withLock "Already in Offline downloads"
                }
            }
            withContext(NonCancellable) {
                // Only the stable ID goes into the queue. Resolve a fresh, full VOD at worker start.
                val job = ManagedTransfer(UUID.randomUUID().toString(), owner, video.title, "", emptyMap(),
                    "mp4", "application/x-mpegURL", cricketId = video.id, region = region, version = version, listing = video.listing)
                val handle = ManagedDownloads.enqueue(context, job)
                val entry = OfflineMediaDownload(requestId = handle.requestId, profileKey = CRICKET_OFFLINE,
                    catalogType = CatalogType.MOVIES, media = MediaItem(video.id, video.title, video.image, null),
                    fileType = handle.fileType)
                try {
                    check(store.upsertOfflineDownload(entry, owner, previous?.requestId, previous?.downloadId,
                        onlyIfAbsent = previous == null))
                } catch (failure: Throwable) {
                    ManagedDownloads.remove(context, job.request)
                    throw failure
                }
                if (previous != null) store.deleteReplacedOfflineFile(previous, owner)
                "Added to Offline downloads · Sports"
            }
        }
    }
}

@Composable internal fun highlightDownloadAction(state: CricketHighlightsState): (CricketHighlight) -> Unit {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val owner by UserSyncStore.get(app).selectedScope.collectAsState()
    return { video ->
        val viewer = owner
        scope.launch {
            val message = if (viewer == null) "Select a profile first" else try {
                CricketDownloads.enqueue(app, viewer, video, state.region, state.appVersion)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { "Unable to queue this highlight" }
            Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
internal fun highlightDownloadInfo(owner: UserScope?, id: String): OfflineDownloadInfo? {
    if (owner == null || id.isBlank()) return null
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    return key(owner, id) {
        produceState<OfflineDownloadInfo?>(null) {
            ProfileStore(app).scoped(owner).offlineDownloads.map { entries ->
                entries.firstOrNull { it.profileKey == CRICKET_OFFLINE && it.media.id == id }?.requestId
            }.distinctUntilChanged().collectLatest { request ->
                value = null
                if (request == null) return@collectLatest
                while (isActive) {
                    val info = withContext(Dispatchers.IO) { ManagedDownloads.info(app, request) }
                    value = info
                    if (info.status == OfflineDownloadStatus.COMPLETE) break
                    delay(1500)
                }
            }
        }.value
    }
}
