package com.nikhil.niktv.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nikhil.niktv.data.SeriesDownloadJob
import com.nikhil.niktv.data.SeriesDownloadBackend
import com.nikhil.niktv.data.SeriesDownloadJobs
import com.nikhil.niktv.data.SeriesDownloadState
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberSeriesDownloadAction(series: MediaItem, portalKey: String? = null,
    torrentCard: DiscoveryCard? = null): (() -> Unit)? {
    val queue = rememberSeriesDownloadQueue(series, portalKey, torrentCard) ?: return null
    return { queue(null) }
}

/** Lives with the detail page, so closing its menu cannot cancel queue creation. */
@Composable
internal fun rememberSeriesDownloadQueue(
    series: MediaItem,
    portalKey: String? = null,
    torrentCard: DiscoveryCard? = null,
): ((com.nikhil.niktv.data.EpisodeDownloadSelection?) -> Unit)? {
    val owner = LocalViewingOwner.current ?: return null
    if (torrentCard == null && portalKey.isNullOrBlank()) return null
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var queuing by remember(owner, portalKey, series.id) { mutableStateOf(false) }
    var pendingPermission by remember(owner, portalKey, series.id) { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingPermission
        pendingPermission = null
        if (granted) action?.invoke()
        else Toast.makeText(context, "Allow storage access to save this series in Downloads/NikTV.", Toast.LENGTH_LONG).show()
    }
    val queue: (com.nikhil.niktv.data.EpisodeDownloadSelection?) -> Unit = { selection ->
        if (!queuing) {
            queuing = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        if (torrentCard != null) SeriesDownloadJobs.enqueueTorrent(context, owner, torrentCard, selection)
                        else SeriesDownloadJobs.enqueueIptv(context, owner, requireNotNull(portalKey), series, selection)
                    }
                    Toast.makeText(context, "Manage this series in Offline downloads.", Toast.LENGTH_LONG).show()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not queue this series. Try again from Series options.", Toast.LENGTH_LONG).show()
                } finally { queuing = false }
            }
        }
    }
    return { selection ->
        if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            if (pendingPermission == null) {
                pendingPermission = { queue(selection) }
                permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        } else queue(selection)
    }
}

/** Presentation state also lets native navigation fixtures exercise controls without a provider. */
internal data class SeriesDownloadCardState(
    val title: String,
    val source: String,
    val status: String,
    val count: String,
    val progress: Float?,
    val primaryLabel: String,
    val cancellable: Boolean,
    val error: String? = null,
)

internal fun SeriesDownloadJob.cardState(): SeriesDownloadCardState {
    val active = state in setOf(SeriesDownloadState.QUEUED, SeriesDownloadState.ENUMERATING,
        SeriesDownloadState.DOWNLOADING)
    return SeriesDownloadCardState(title, if (backend == SeriesDownloadBackend.IPTV) "IPTV" else "Torrents", when (state) {
        SeriesDownloadState.QUEUED -> "Queued"
        SeriesDownloadState.ENUMERATING -> "Finding all episodes…"
        SeriesDownloadState.DOWNLOADING -> "Downloading"
        SeriesDownloadState.PAUSED -> "Paused"
        SeriesDownloadState.CANCELLED -> "Cancelled · Downloaded episodes kept"
        SeriesDownloadState.COMPLETE -> "Available offline"
        SeriesDownloadState.FAILED -> "Needs attention"
    }, if (totalCount > 0) "$completedCount / $totalCount episodes" else "All seasons", progress,
        when {
            state == SeriesDownloadState.COMPLETE -> "Play"
            active -> "Pause"
            else -> "Resume"
        }, state !in setOf(SeriesDownloadState.COMPLETE, SeriesDownloadState.CANCELLED), error)
}

/** Stable controls remain mounted when progress, pause state or completion changes. */
@Composable
internal fun SeriesDownloadQueueCard(
    state: SeriesDownloadCardState,
    primary: () -> Unit,
    cancel: () -> Unit,
    details: () -> Unit,
    modifier: Modifier = Modifier,
    primaryModifier: Modifier = Modifier,
    initialFocus: FocusRequester? = null,
    busy: Boolean = false,
) {
    val primaryFocus = remember { FocusRequester() }
    val secondaryFocus = remember { FocusRequester() }
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = Color(0xFF151820), contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = .08f))) {
        Column {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.VideoLibrary, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(state.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Box(Modifier.size(18.dp)) {
                        if (busy) CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = 2.dp)
                    }
                }
                Text("${state.source} · ${state.count}", style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFBDC3CF))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.status, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFBDC3CF))
                    state.progress?.let { Text("${it.coerceIn(0f, 100f).toInt()}%",
                        style = MaterialTheme.typography.labelMedium, color = Color(0xFFBDC3CF)) }
                }
                state.error?.takeIf(String::isNotBlank)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE8B4B8))
                }
                if (state.progress != null) LinearProgressIndicator(progress = { state.progress.coerceIn(0f, 100f) / 100f },
                    modifier = Modifier.fillMaxWidth())
                else if (state.primaryLabel == "Pause") LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            HorizontalDivider(color = Color.White.copy(alpha = .09f))
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvSecondaryActionButton(onClick = { if (!busy) primary() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).then(primaryModifier)
                        .then(initialFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
                        .focusRequester(primaryFocus).focusProperties { right = secondaryFocus }) {
                    Icon(when (state.primaryLabel) {
                        "Pause" -> Icons.Default.Pause
                        "Play" -> Icons.Default.PlayArrow
                        else -> Icons.Default.PlayCircle
                    }, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text(state.primaryLabel, style = MaterialTheme.typography.labelMedium)
                }
                NikTvSecondaryActionButton(onClick = { if (!busy) { if (state.cancellable) cancel() else details() } },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).focusRequester(secondaryFocus).focusProperties { left = primaryFocus }) {
                    Icon(if (state.cancellable) Icons.Default.Close else Icons.Default.Info, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text(if (state.cancellable) "Cancel" else "Details",
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
