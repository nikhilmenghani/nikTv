package com.nikhil.niktv.ui

import android.content.Context
import android.content.SharedPreferences
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Transform only the video texture. Subtitles, focus bounds and controls stay at window scale. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun PlayerView.applyVideoSizing(mode: VideoResizeMode, scale: Float, offset: androidx.compose.ui.geometry.Offset) {
    val resize = when (mode) {
        VideoResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoResizeMode.FILL, VideoResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        VideoResizeMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    if (resizeMode != resize) resizeMode = resize
    videoSurfaceView?.apply {
        val zoom = if (mode == VideoResizeMode.ZOOM) 1.25f else 1f
        scaleX = scale * zoom
        scaleY = scale * zoom
        translationX = offset.x
        translationY = offset.y
    }
}

internal object VideoResizePreferences {
    private fun prefs(context: Context) = context.getSharedPreferences("player_video_sizing", Context.MODE_PRIVATE)
    fun mode(context: Context, fallback: VideoResizeMode = VideoResizeMode.FIT): VideoResizeMode = runCatching {
        VideoResizeMode.valueOf(prefs(context).getString("mode", fallback.name)!!)
    }.getOrDefault(fallback)
    fun save(context: Context, mode: VideoResizeMode) { prefs(context).edit().putString("mode", mode.name).apply() }
    fun preferences(context: Context): SharedPreferences = prefs(context)
}

@Composable
internal fun rememberVideoResizeMode(fallback: VideoResizeMode = VideoResizeMode.FIT): VideoResizeMode {
    val context = LocalContext.current
    var mode by remember(context, fallback) { mutableStateOf(VideoResizePreferences.mode(context, fallback)) }
    DisposableEffect(context, fallback) {
        val prefs = VideoResizePreferences.preferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> mode = VideoResizePreferences.mode(context, fallback) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return mode
}

@Composable
internal fun VideoResizeQuickOverlay(
    preview: VideoResizeMode,
    onPreview: (VideoResizeMode) -> Unit,
    onSave: () -> Unit,
    onSkip: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val compactPhone = configuration.usesPhoneLayout(LocalContext.current.isTvLikeDevice(configuration))
    val columns = if (compactPhone) 2 else 4
    val requesters = remember { VideoResizeMode.entries.map { FocusRequester() } }
    val skipRequester = remember { FocusRequester() }
    val saveRequester = remember { FocusRequester() }
    PlayerPreviewOverlay(title = "Video resize", subtitle = "Preview: ${preview.label} | Save to keep",
        onDismissRequest = onSkip,
        modifier = Modifier.playerChoiceFocusEntry(requesters[preview.ordinal]),
        content = {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                VideoResizeMode.entries.chunked(columns).forEachIndexed { row, modes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        modes.forEachIndexed { column, mode ->
                            val index = mode.ordinal
                            PlayerVisualChoiceButton(
                                label = mode.label,
                                selected = preview == mode,
                                modifier = Modifier.weight(1f).focusRequester(requesters[index]).focusProperties {
                                    left = if (column > 0) requesters[index - 1] else FocusRequester.Cancel
                                    right = if (column < modes.lastIndex) requesters[index + 1] else FocusRequester.Cancel
                                    up = if (row > 0) requesters[index - columns] else FocusRequester.Cancel
                                    down = requesters.getOrNull(index + columns) ?: saveRequester
                                },
                                onClick = { onPreview(mode) }
                            )
                        }
                    }
                }
            }
        },
        actions = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Row(Modifier.widthIn(max = 232.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                NikTvActionButton("Skip", onClick = onSkip,
                    modifier = Modifier.weight(1f).height(44.dp).focusRequester(skipRequester)
                        .focusProperties { left = FocusRequester.Cancel; right = saveRequester; up = requesters[preview.ordinal]; down = FocusRequester.Cancel })
                NikTvActionButton("Save", onClick = onSave, primary = true,
                    modifier = Modifier.weight(1f).height(44.dp).focusRequester(saveRequester)
                        .focusProperties { left = skipRequester; right = FocusRequester.Cancel; up = requesters[preview.ordinal]; down = FocusRequester.Cancel })
            }
            }
        })
}
