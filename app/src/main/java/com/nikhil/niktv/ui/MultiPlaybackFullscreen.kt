package com.nikhil.niktv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import com.nikhil.niktv.data.UserScope

/** Temporary transforms and previews belong to one visit to a maximized pane. */
internal class MultiPlaybackFullscreen {
    private enum class Panel { SIZE, PICTURE, EDITOR, GESTURES }
    private var panel by mutableStateOf<Panel?>(null)
    val menuOpen get() = panel != null
    private val sizeFocus = FocusRequester()
    private val pictureFocus = FocusRequester()
    private val gesturesFocus = FocusRequester()
    private var returnToEditor by mutableStateOf(false)
    private var sizePreview by mutableStateOf<VideoResizeMode?>(null)
    private var quickSize by mutableStateOf<VideoResizeMode?>(null)
    private var picturePreview by mutableStateOf<VideoAppearanceProfile?>(null)
    var scale by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set
    val offline = OfflineGestureFeedback()

    fun size(saved: VideoResizeMode) = sizePreview ?: quickSize ?: saved
    fun picture(saved: VideoAppearanceProfile) = picturePreview ?: saved
    val previewingSize get() = sizePreview != null
    fun quickFit(mode: VideoResizeMode) {
        quickSize = mode
        resetZoom()
    }
    fun resetZoom() {
        scale = 1f
        pan = Offset.Zero
    }
    fun transform(zoom: Float, delta: Offset, bounds: IntSize) {
        scale = (scale * zoom).coerceIn(1f, 3f)
        if (scale == 1f) {
            pan = Offset.Zero
            return
        }
        val x = bounds.width * (scale - 1f) / 2f
        val y = bounds.height * (scale - 1f) / 2f
        pan = Offset((pan.x + delta.x).coerceIn(-x, x), (pan.y + delta.y).coerceIn(-y, y))
    }

    @Composable
    fun Actions(up: FocusRequester, owner: UserScope?, savedSize: VideoResizeMode, savedPicture: VideoAppearanceProfile) {
        val mode = size(savedSize)
        val appearance = picture(savedPicture)
        val modifier = Modifier.focusProperties { this.up = up }
        MultiPlaybackAction("Video fit: ${mode.label}", Icons.Default.AspectRatio, modifier.focusRequester(sizeFocus)) {
            panel = Panel.SIZE
        }
        MultiPlaybackAction("Choose picture mode: ${appearance.name}", videoAppearanceIcon(appearance.id),
            modifier.focusRequester(pictureFocus)) {
            returnToEditor = false
            panel = Panel.PICTURE
        }
        if (owner != null) MultiPlaybackAction("Gestures", Icons.Default.TouchApp,
            modifier.focusRequester(gesturesFocus)) { panel = Panel.GESTURES }
    }

    private fun dismiss(trigger: FocusRequester) {
        trigger.requestFocus()
        panel = null
        sizePreview = null
        picturePreview = null
    }

    @Composable
    fun Overlays(owner: UserScope?, savedSize: VideoResizeMode, profiles: List<VideoAppearanceProfile>,
        savedPicture: VideoAppearanceProfile) {
        val context = LocalContext.current
        when (panel) {
            Panel.SIZE -> VideoResizeQuickOverlay(size(savedSize), onPreview = { sizePreview = it },
                onSave = {
                    VideoResizePreferences.save(context, size(savedSize))
                    quickSize = null
                    resetZoom()
                    dismiss(sizeFocus)
                }, onSkip = { dismiss(sizeFocus) })
            Panel.PICTURE -> PictureModeQuickOverlay(profiles, picture(savedPicture), returnToEditor,
                onPreview = { picturePreview = it }, onSettings = { panel = Panel.EDITOR },
                onApply = {
                    VideoAppearancePreferences.setActive(context, picture(savedPicture).id)
                    dismiss(pictureFocus)
                }, onSkip = { dismiss(pictureFocus) })
            Panel.EDITOR -> PlayerPictureModeEditor(profiles, picture(savedPicture).id,
                onDismiss = { returnToEditor = true; panel = Panel.PICTURE },
                onPreview = { picturePreview = it },
                onSelected = { VideoAppearancePreferences.setActive(context, it) })
            Panel.GESTURES -> if (owner != null) PlayerGestureControlsDialog(owner) { dismiss(gesturesFocus) }
            null -> Unit
        }
    }
}
