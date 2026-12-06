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
    val compact = compactTileOptionsLayout()
    val gap = if (compact) 6.dp else 8.dp
    TileOptionsSheet(onDismissRequest, maxHeightFraction = 1f,
        sheetMaxWidth = tileActionSheetWidth(), scrollContent = false) {
        Column(Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
            TileSheetHeader(onDismissRequest)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                val columns = if (compact) (maxWidth / 140.dp).toInt().coerceIn(2, 3)
                    else (maxWidth / 240.dp).toInt().coerceIn(1, 3)
                val cellWidth = with(LocalDensity.current) {
                    ((maxWidth.roundToPx() - gap.roundToPx() * (columns - 1)) / columns).toDp()
                }
                CompositionLocalProvider(LocalTileActionWidth provides cellWidth) {
                    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
                        horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                        content()
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TileOptionsSheet(close: () -> Unit, maxHeightFraction: Float = .72f, sheetMaxWidth: Dp = Dp.Unspecified,
    scrollContent: Boolean = true, modifier: Modifier = Modifier,
    properties: androidx.compose.ui.window.DialogProperties = androidx.compose.ui.window.DialogProperties(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    swipeToDismiss: Boolean = true,
    content: @Composable ColumnScope.() -> Unit) {
    val remote = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val ownerView = androidx.compose.ui.platform.LocalView.current
    // A sheet is a new Window. Preserve the owner's immersive policy before its
    // first layout, otherwise Android reveals system bars and moves the dock.
    val hiddenOwnerBars = remember(ownerView) {
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(ownerView)
        listOf(androidx.core.view.WindowInsetsCompat.Type.statusBars(),
            androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            .filter { insets != null && !insets.isVisible(it) }.fold(0) { mask, type -> mask or type }
    }
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = close, sheetState = sheetState,
        containerColor = Color(0xF51D222D), contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        // D-pad focus scrolling must not drag the sheet through its nested-scroll
        // connection. Touch users can still swipe the sheet normally.
        sheetMaxWidth = sheetMaxWidth, dragHandle = null,
        sheetGesturesEnabled = swipeToDismiss && !remote && properties.dismissOnClickOutside,
        properties = androidx.compose.material3.ModalBottomSheetProperties(
            securePolicy = properties.securePolicy,
            shouldDismissOnBackPress = properties.dismissOnBackPress,
            shouldDismissOnClickOutside = properties.dismissOnClickOutside)) {
        StableTileFocusViewport {
        MobileLandscapeTypography {
        // The native sheet dialog handles Escape before Compose's focused content.
        // Route it through the same dismissal callback as Back and the Close row.
        val view = androidx.compose.ui.platform.LocalView.current
        val dialogWindow = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val dialog = dialogWindow?.callback as? androidx.activity.ComponentDialog
        DisposableEffect(dialogWindow, hiddenOwnerBars) {
            if (hiddenOwnerBars != 0 && dialogWindow != null) {
                androidx.core.view.WindowCompat.getInsetsController(dialogWindow, dialogWindow.decorView).apply {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(hiddenOwnerBars)
                }
            }
            onDispose { /* The owner retains its own system-bar policy. */ }
        }
        val dismiss by rememberUpdatedState(close)
        DisposableEffect(dialog, properties.dismissOnBackPress) {
            // Material's default Back hides first and calls onDismiss afterwards.
            // Editors and nested selectors may only unwind one step, so let the
            // owner decide whether the sheet should actually leave composition.
            val back = object : androidx.activity.OnBackPressedCallback(properties.dismissOnBackPress) {
                override fun handleOnBackPressed() { dismiss() }
            }
            dialog?.onBackPressedDispatcher?.addCallback(back)
            dialog?.setOnKeyListener { _, code, event ->
                if (code == android.view.KeyEvent.KEYCODE_ESCAPE) {
                    if (event.action == android.view.KeyEvent.ACTION_UP && properties.dismissOnBackPress) dismiss()
                    true
                } else false
            }
            onDispose { back.remove(); dialog?.setOnKeyListener(null) }
        }
        Column(modifier.fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Escape) {
                    if (event.type == KeyEventType.KeyUp && properties.dismissOnBackPress) close()
                    true
                } else false
            }
            // Callers own selected-item/editor entry. A second root request here
            // would replace it with the first visible item a frame later.
            .focusGroup()
            .heightIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * maxHeightFraction)
            .then(if (scrollContent) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(contentPadding), content = content)
        }
        }
    }
}
