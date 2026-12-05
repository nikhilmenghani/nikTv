package com.nikhil.niktv.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Selection follows the tile occurrence through inserts, pins and programme updates. */
@Stable
internal class QueueFocusCursor(initial: QueueOccurrence?, initialIndex: Int) {
    private var selected by mutableStateOf(initial)
    private var fallback by mutableIntStateOf(initialIndex)
    private var edge by mutableIntStateOf(0)

    fun index(keys: List<QueueOccurrence>): Int = when (edge) {
        -1 -> -1
        1 -> keys.size
        else -> keys.indexOf(selected).takeIf { it >= 0 }
            ?: fallback.coerceIn(0, keys.lastIndex.coerceAtLeast(0))
    }

    fun select(index: Int, keys: List<QueueOccurrence>) {
        selected = keys.getOrNull(index)
        fallback = index
        edge = when { index < 0 -> -1; index >= keys.size -> 1; else -> 0 }
    }
}
