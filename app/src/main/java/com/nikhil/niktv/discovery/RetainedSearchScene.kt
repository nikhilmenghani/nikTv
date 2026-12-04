package com.nikhil.niktv.discovery

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import com.nikhil.niktv.ui.NikTvState

internal val LocalSearchSceneObscured = staticCompositionLocalOf { false }

/** A presentation snapshot only. Never write it back to the live application state. */
internal class SearchSceneSnapshot(var state: NikTvState)

/** The background call site, insets and remember owners survive opening and closing Search. */
@Composable
internal fun RetainedSearchScene(open: Boolean, modifier: Modifier = Modifier,
    background: @Composable () -> Unit, overlay: @Composable () -> Unit) {
    Box(modifier) {
        Box(Modifier.fillMaxSize()
            .consumeWindowInsets(WindowInsets.ime.exclude(WindowInsets.systemBars))
            .focusProperties { onEnter = { if (open) cancelFocusChange() } }.focusGroup()
            .then(if (open) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier)) {
            CompositionLocalProvider(LocalSearchSceneObscured provides open) { background() }
        }
        if (open) overlay()
    }
}
