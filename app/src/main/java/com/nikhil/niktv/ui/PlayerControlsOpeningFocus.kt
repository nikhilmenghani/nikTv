package com.nikhil.niktv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo

/** One handoff per opening; a real control always wins over pending entry. */
internal class PlayerControlsOpeningFocus {
    var pending by mutableStateOf(false)
        private set
    private var visible = false
    private var completed = false
    private var controlOwnsFocus = false

    fun visibilityChanged(visible: Boolean, automatic: Boolean) {
        if (this.visible != visible) {
            this.visible = visible
            completed = false
            pending = false
            if (!visible) controlOwnsFocus = false
        }
        if (visible && automatic && !completed && !controlOwnsFocus) pending = true
    }

    /** Only a real entry from the video surface may request another handoff. */
    fun requestFromVideo() {
        if (controlOwnsFocus) return
        visible = true
        completed = false
        pending = true
    }

    fun cancel() { completed = true; pending = false }

    fun focusChanged(hasFocus: Boolean) {
        controlOwnsFocus = hasFocus
        if (hasFocus) claim()
    }

    fun claim() {
        completed = true
        pending = false
    }

    fun enter(allowed: Boolean = true, focus: () -> Boolean): Boolean {
        if (!visible || !allowed || !pending || completed || controlOwnsFocus) return false
        pending = false
        val accepted = focus()
        // A focus callback can acknowledge entry synchronously even when a
        // platform request reports false. Never recreate that completed work.
        if (accepted) completed = true
        if (!accepted && !completed && !controlOwnsFocus) pending = true
        return accepted || completed || controlOwnsFocus
    }
}

@Composable
internal fun Modifier.playerControlsOpeningFocus(
    entry: PlayerControlsOpeningFocus,
    target: FocusRequester,
    allowed: Boolean
): Modifier {
    var placed by remember(entry) { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(entry, allowed) { if (!allowed) entry.cancel() }
    LaunchedEffect(entry, entry.pending, allowed, placed, windowFocused, inputMode) {
        if (allowed && placed && windowFocused && entry.pending)
            entry.enter { runCatching { target.requestFocus() }.getOrDefault(false) }
    }
    return onGloballyPositioned { placed = true }
        .onFocusChanged { entry.focusChanged(it.hasFocus) }
        .onPreviewKeyEvent {
            // This modifier only sees keys dispatched to a real control. The
            // hidden video target's initial Down still requests Play/Pause.
            if (it.type == KeyEventType.KeyDown) entry.claim()
            false
        }
        .focusGroup()
}
