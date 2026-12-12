package com.nikhil.niktv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.layout.onGloballyPositioned

/** Choose the entry target before an automatic first-child focus can be painted. */
@Composable
internal fun Modifier.initialFocusEntry(target: FocusRequester, enabled: Boolean = true, entryHandled: Boolean = false,
    targetReady: Boolean = true, fallback: FocusRequester? = null,
    alreadyEntered: (() -> Boolean)? = null): Modifier = composed {
    // Callers commonly construct this modifier before passing it to a dialog.
    // Read window/input locals where it is attached, not in the parent window
    // (which loses focus as soon as the dialog opens).
    val entry = remember(target) { InitialFocusEntry() }
    var placed by remember(target) { mutableStateOf(false) }
    // An explicitly opened editor/overlay already owns entry, even when the
    // default tab has been removed from composition before the first D-pad use.
    if (entryHandled) entry.request { true }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current.inputMode
    // Frame callbacks run before measure/layout. A one-shot request there can
    // fail forever on a fresh TV window even though its controls appear later.
    // Delayed/lazy children can explicitly publish readiness without any timer.
    val ready = placed && targetReady && windowFocused
    // Material buttons use system-defined focusability: a request made while
    // touch opens a sheet can fail even after layout/window attachment. Retry
    // that unfinished entry when the first D-pad switches input modes. Once
    // entry succeeds, the same one-shot guard never reclaims later navigation.
    LaunchedEffect(target, enabled, ready, inputMode) {
        if (enabled && ready) entry.request {
            // Focus may have entered since composition, in the same layout pass.
            if (alreadyEntered?.invoke() == true) return@request true
            runCatching { target.requestFocus() }.getOrDefault(false) ||
                fallback?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true
        }
    }
    onGloballyPositioned { placed = true }.focusProperties {
        onEnter = {
            if (enabled && !entry.request { ready && (runCatching { target.requestFocus() }.getOrDefault(false) ||
                fallback?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true) })
                cancelFocusChange()
        }
    }.focusGroup()
}

internal class InitialFocusEntry {
    private var entered = false
    fun request(focus: () -> Boolean): Boolean {
        if (entered) return true
        entered = true // requestFocus may recursively enter this same group.
        if (!focus()) { entered = false; return false }
        return true
    }
}
