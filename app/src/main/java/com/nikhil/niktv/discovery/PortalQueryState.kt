package com.nikhil.niktv.discovery

import androidx.compose.runtime.*
import androidx.compose.foundation.text.input.*

/** Native edits own text and selection; query callbacks only publish changes. */
@Composable
internal fun rememberPortalQueryState(value: String, change: (String) -> Unit): TextFieldState {
    val text = rememberTextFieldState(initialText = value)
    val currentChange by rememberUpdatedState(change)
    val currentValue by rememberUpdatedState(value)
    // Retain text, selection and composition in one editor. Acknowledgements
    // from the query owner must not replace a newer native edit.
    val pendingQueries = remember { ArrayDeque<String>() }
    LaunchedEffect(text) {
        snapshotFlow { text.text.toString() }.collect { query ->
            if (query != currentValue) {
                pendingQueries.addLast(query)
                currentChange(query)
            }
        }
    }
    LaunchedEffect(value) {
        if (value in pendingQueries) {
            while (pendingQueries.isNotEmpty() && pendingQueries.removeFirst() != value) Unit
        } else if (value != text.text.toString()) {
            pendingQueries.clear()
            text.setTextAndPlaceCursorAtEnd(value)
        }
    }
    return text
}
