package com.nikhil.niktv.ui

import androidx.compose.ui.unit.IntRect
import kotlin.math.abs

internal enum class MultiPlaybackMode(val title: String, val maximum: Int) {
    LIVE_GRID("Multi-View", 4), SPLIT("Split Screen", 2)
}

/** Admission includes resolving slots, not just players that have started rendering. */
internal fun multiPlaybackCapacity(lowRam: Boolean, hardwareInstances: Int, totalMemoryBytes: Long = Long.MAX_VALUE): Int =
    minOf(if (lowRam || totalMemoryBytes in 1..(2L * 1024 * 1024 * 1024)) 2 else 4, hardwareInstances.coerceAtLeast(1))

internal fun multiPlaybackAdmission(count: Int, maximum: Int, available: Long, threshold: Long,
    heapHeadroom: Long, lowMemory: Boolean): String? = when {
    count >= maximum -> "This device can run $maximum streams at once. Remove a channel first."
    lowMemory || available - maxOf(threshold, 128L * 1024 * 1024) < 64L * 1024 * 1024 ->
        "Not enough free memory for another stream. Existing playback will continue."
    heapHeadroom < 24L * 1024 * 1024 -> "Player memory is low. Remove a channel before adding another."
    else -> null
}

/** Repeated OK/Retry and pending requests may never create duplicate provider resolutions. */
internal class MultiPlaybackRequestGate(private val clock: () -> Long) {
    private val pending = mutableSetOf<Int>()
    private val last = mutableMapOf<Int, Long>()
    fun begin(slot: Int): Boolean {
        val now = clock()
        if (slot in pending || last[slot]?.let { now - it < 2_000L } == true) return false
        pending += slot; last[slot] = now
        return true
    }
    fun finish(slot: Int) { pending -= slot }
    fun forget(slot: Int) { pending -= slot; last.remove(slot) }
}

/** Shared pixel boundaries keep the panes flush, including on odd-sized displays. */
internal fun multiPlaybackPanes(width: Int, height: Int, count: Int, ratio: Float): List<IntRect> {
    if (count == 1) return listOf(IntRect(0, 0, width, height))
    if (height > width) {
        // A tall phone can fit four full-width 16:9 videos. At the neutral ratio
        // all rows are equal. Resizing the first shares the remainder evenly.
        val first = (height * 2f * ratio / count).toInt()
        fun edge(i: Int) = if (i == 0) 0 else first + (height - first) * (i - 1) / (count - 1)
        return List(count) { i -> IntRect(0, edge(i), width, edge(i + 1)) }
    }
    // On wide phones give the main pane the spare width beside two 16:9
    // companions. Taper that adjustment to zero at both resize limits so
    // each press still changes the size all the way from 25% to 75%.
    val extra = if (count == 3) (width / 2 - height * 8 / 9).coerceIn(0, width / 6) else 0
    val split = (width * ratio + extra * (1f - abs(ratio - .5f) / .25f)).toInt()
    val middle = height / 2
    return when (count) {
        2 -> listOf(IntRect(0, 0, split, height), IntRect(split, 0, width, height))
        3 -> listOf(IntRect(0, 0, split, height), IntRect(split, 0, width, middle), IntRect(split, middle, width, height))
        else -> listOf(IntRect(0, 0, split, middle), IntRect(split, 0, width, middle),
            IntRect(0, middle, split, height), IntRect(split, middle, width, height))
    }
}

/** Neighbors share an edge. At an outside edge the caller routes focus to the controls. */
internal fun multiPlaybackMove(panes: List<IntRect>, index: Int, dx: Int, dy: Int): Int? {
    val from = panes[index]
    val neighbor = panes.indexOfFirst { to ->
        if (dy != 0) {
            (if (dy < 0) to.bottom == from.top else to.top == from.bottom) &&
                from.left < to.right && to.left < from.right
        } else {
            (if (dx < 0) to.right == from.left else to.left == from.right) &&
                from.top < to.bottom && to.top < from.bottom
        }
    }
    return neighbor.takeIf { it >= 0 }
}

internal fun selectedPaneResizeDelta(slots: List<Int>, selected: Int, swapped: Boolean, stacked: Boolean = false): Float {
    val ordered = if (swapped) slots.reversed() else slots
    val index = ordered.indexOf(selected).coerceAtLeast(0)
    return if (index == 0 || (!stacked && slots.size == 4 && index == 2)) .05f else -.05f
}

internal fun combinationCategoryIssue(
    combination: com.nikhil.niktv.model.SavedPlaybackCombination,
    enabled: (com.nikhil.niktv.model.CatalogType) -> List<String>?
): String? = combination.panes.firstOrNull { pane ->
    val selected = enabled(pane.type)
    val category = pane.media.portalCategoryId ?: pane.series?.portalCategoryId
    selected != null && "*" !in selected && (category == null || category !in selected)
}?.let { "Category for ${it.media.title} is no longer available. Add its category in Settings / IPTV categories before playing this combination." }

internal fun combinationResumePosition(pane: com.nikhil.niktv.model.SavedPlaybackPane,
    savedAt: Long, currentId: String, sample: com.nikhil.niktv.model.PlaybackProgress?): Long {
    if (pane.type == com.nikhil.niktv.model.CatalogType.LIVE_TV) return 0
    val latest = sample?.takeIf { it.updatedAtMillis >= savedAt || pane.media.id != currentId }
    if (latest?.action in setOf(com.nikhil.niktv.model.ViewingAction.COMPLETED, com.nikhil.niktv.model.ViewingAction.MARK_UNWATCHED)) return 0
    return (latest?.positionMillis ?: pane.positionMillis.takeIf { pane.media.id == currentId } ?: 0).coerceAtLeast(0)
}
