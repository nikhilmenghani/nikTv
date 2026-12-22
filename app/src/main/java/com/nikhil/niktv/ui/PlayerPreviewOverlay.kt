package com.nikhil.niktv.ui

import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal val PlayerPanelWidth = 440.dp
internal val PlayerPanelMargin = 12.dp

@Composable
internal fun PlayerPreviewOverlay(
    title: String,
    subtitle: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignTop: Boolean = false,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    PlayerPreviewPanel("$title preview options", onDismissRequest, modifier, alignTop) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Color(0xFFC6CCD6))
            }
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) { content() }
            androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = .12f))
            actions()
        }
    }
}

/** Anchor compact playback controls at the right without dimming the video. */
@Composable
internal fun PlayerPreviewPanel(
    description: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignTop: Boolean = false,
    content: @Composable () -> Unit
) {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val owner = LocalView.current
    val hiddenBars = remember(owner) {
        val insets = ViewCompat.getRootWindowInsets(owner)
        listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars())
            .filter { insets != null && !insets.isVisible(it) }.fold(0) { mask, type -> mask or type }
    }
    val width = (config.screenWidthDp.dp - PlayerPanelMargin * 2).coerceAtMost(PlayerPanelWidth)
    val height = (config.screenHeightDp * .75f).dp
    val margin = with(density) { PlayerPanelMargin.roundToPx() }
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view, hiddenBars, margin) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.apply {
                setGravity(if (alignTop) Gravity.TOP else Gravity.BOTTOM)
                setDimAmount(0f)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                attributes = attributes.apply { x = 0; y = margin }
                if (hiddenBars != 0) WindowCompat.getInsetsController(this, decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(hiddenBars)
                }
            }
            onDispose { /* Preserve the owning player's system-bar policy. */ }
        }
        val shape = RoundedCornerShape(14.dp)
        var panelBounds by remember { mutableStateOf(Rect.Zero) }
        var hostOrigin by remember { mutableStateOf(Offset.Zero) }
        // Dialog's native window is full width. Align its compact child explicitly,
        // without stretching the window vertically or leaving transparent taps inert.
        Box(Modifier.fillMaxWidth()
            .onGloballyPositioned { hostOrigin = it.positionInRoot() }
            .pointerInput(onDismissRequest) {
                detectTapGestures { point ->
                    if (!panelBounds.contains(hostOrigin + point)) onDismissRequest()
                }
            }
            .padding(horizontal = PlayerPanelMargin), contentAlignment = Alignment.BottomEnd) {
            Surface(modifier.width(width).heightIn(max = height)
                .onGloballyPositioned { panelBounds = it.boundsInRoot() }
                .semantics { contentDescription = description },
                shape = shape, color = Color.Black, contentColor = Color.White,
                border = BorderStroke(1.dp, SheetStyle.outline), content = content)
        }
    }
}

/** Stable action nodes adapt into Settings / Skip + Apply when the window is narrow. */
@Composable
internal fun PlayerPicturePreviewActions(selectedMode: FocusRequester, settings: FocusRequester,
    skip: FocusRequester, apply: FocusRequester, onSettings: () -> Unit, onSkip: () -> Unit, onApply: () -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < (320 * density.fontScale.coerceAtLeast(1f)).dp
        val gap = with(density) { 8.dp.roundToPx() }
        val height = 44.dp
        Layout(content = {
            NikTvActionButton("Settings", onSettings, icon = Icons.Default.Tune,
                modifier = Modifier.height(height).focusRequester(settings).focusProperties {
                    left = FocusRequester.Cancel; right = if (stacked) FocusRequester.Cancel else skip
                    up = selectedMode; down = if (stacked) skip else FocusRequester.Cancel
                })
            NikTvActionButton("Skip", onSkip,
                modifier = Modifier.height(height).focusRequester(skip).focusProperties {
                    left = if (stacked) FocusRequester.Cancel else settings; right = apply
                    up = if (stacked) settings else selectedMode; down = FocusRequester.Cancel
                })
            NikTvActionButton("Apply", onApply, primary = true,
                modifier = Modifier.height(height).focusRequester(apply).focusProperties {
                    left = skip; right = FocusRequester.Cancel
                    up = if (stacked) settings else selectedMode; down = FocusRequester.Cancel
                })
        }) { children, constraints ->
            val width = constraints.maxWidth
            val settingsWidth = if (stacked) width else ((width - gap * 2) * 1.25f / 3.25f).toInt()
            val secondaryWidth = ((width - if (stacked) gap else settingsWidth + gap * 2) / 2).coerceAtLeast(1)
            fun measure(index: Int, cell: Int) = children[index].measure(constraints.copy(
                minWidth = cell, maxWidth = cell, minHeight = 0))
            val setting = measure(0, settingsWidth)
            val cancel = measure(1, secondaryWidth)
            val save = measure(2, secondaryWidth)
            val rowHeight = maxOf(cancel.height, save.height)
            layout(width, if (stacked) setting.height + gap + rowHeight else maxOf(setting.height, rowHeight)) {
                setting.placeRelative(0, 0)
                cancel.placeRelative(if (stacked) 0 else settingsWidth + gap, if (stacked) setting.height + gap else 0)
                save.placeRelative(width - secondaryWidth, if (stacked) setting.height + gap else 0)
            }
        }
    }
}
