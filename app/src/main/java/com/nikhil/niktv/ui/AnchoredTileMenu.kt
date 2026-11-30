package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.InputMode
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** Native tiles publish their window bounds only when opening a menu. Other menus keep their normal anchor. */
internal val LocalTileMenuAnchor = staticCompositionLocalOf<IntRect?> { null }

internal fun tileMenuPosition(anchor: IntRect, window: IntSize, menu: IntSize, gap: Int, margin: Int): IntOffset {
    val maxX = (window.width - menu.width - margin).coerceAtLeast(margin)
    val x = when {
        anchor.right + gap + menu.width <= window.width - margin -> anchor.right + gap
        anchor.left - gap - menu.width >= margin -> anchor.left - gap - menu.width
        else -> anchor.left
    }.coerceIn(margin, maxX)
    return IntOffset(x, anchor.top.coerceIn(margin, (window.height - menu.height - margin).coerceAtLeast(margin)))
}

internal val LocalTileActionWidth = staticCompositionLocalOf<Dp?> { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TileActionsDropdown(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    if (!expanded) return
    TileOptionsSheet(onDismissRequest, sheetMaxWidth = tileActionSheetWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.material3.Text("Tile options", fontSize = 18.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = (maxWidth / 240.dp).toInt().coerceIn(1, 3)
                val cellWidth = with(LocalDensity.current) {
                    ((maxWidth.roundToPx() - 8.dp.roundToPx() * (columns - 1)) / columns).toDp()
                }
                CompositionLocalProvider(LocalTileActionWidth provides cellWidth) {
                    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        content()
                    }
                }
            }
            androidx.compose.material3.HorizontalDivider(color = Color(0xFF343945))
            Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                TileSheetAction("Close", androidx.compose.material.icons.Icons.Default.Close,
                    Modifier.width(132.dp), onClick = onDismissRequest)
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TileOptionsSheet(close: () -> Unit, maxHeightFraction: Float = .72f, sheetMaxWidth: Dp = Dp.Unspecified, content: @Composable ColumnScope.() -> Unit) {
    val entry = remember { FocusRequester() }
    val remote = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = close, sheetState = sheetState,
        containerColor = Color(0xF51D222D), contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        sheetMaxWidth = sheetMaxWidth, dragHandle = null) {
        // The native sheet dialog handles Escape before Compose's focused content.
        // Route it through the same dismissal callback as Back and the Close row.
        val view = androidx.compose.ui.platform.LocalView.current
        val dialog = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.callback as? android.app.Dialog
        val dismiss by rememberUpdatedState(close)
        DisposableEffect(dialog) {
            dialog?.setOnKeyListener { _, code, event ->
                if (code == android.view.KeyEvent.KEYCODE_ESCAPE) {
                    if (event.action == android.view.KeyEvent.ACTION_UP) dismiss()
                    true
                } else false
            }
            onDispose { dialog?.setOnKeyListener(null) }
        }
        Column(Modifier.fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Escape) {
                    if (event.type == KeyEventType.KeyUp) close()
                    true
                } else false
            }
            .focusRequester(entry).initialFocusEntry(entry)
            .heightIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * maxHeightFraction)
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), content = content)
    }
}
