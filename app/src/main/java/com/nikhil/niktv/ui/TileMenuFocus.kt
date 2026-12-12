package com.nikhil.niktv.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo

internal class TileMenuEntry {
    var target: FocusRequester? = null
    val body = FocusRequester()
    val close = FocusRequester()
    val entry = InitialFocusEntry()
    fun enter() = entry.request {
        target?.let { runCatching { it.requestFocus() }.getOrDefault(false) }
            ?: (runCatching { body.requestFocus() }.getOrDefault(false) ||
                runCatching { close.requestFocus() }.getOrDefault(false))
    }
}

internal val LocalTileMenuEntry = staticCompositionLocalOf<TileMenuEntry?> { null }

/** Register the preferred action before the sheet window receives directional focus. */
@Composable
internal fun Modifier.preferredTileMenuAction(): Modifier {
    val menu = LocalTileMenuEntry.current ?: return this
    val target = remember { FocusRequester() }
    DisposableEffect(menu, target) {
        menu.target = target
        onDispose { if (menu.target === target) menu.target = null }
    }
    return focusRequester(target)
}

@Composable
internal fun Modifier.tileMenuEntry(menu: TileMenuEntry): Modifier {
    val directional = playerUsesDirectionalInput()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(menu, directional, windowFocused) {
        if (directional && windowFocused) {
            withFrameNanos { }
            menu.enter()
        }
    }
    return focusProperties {
        onEnter = { if (directional && menu.enter() == false) cancelFocusChange() }
    }
}
