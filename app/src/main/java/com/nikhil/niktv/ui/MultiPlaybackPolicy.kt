package com.nikhil.niktv.ui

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

internal fun multiPlaybackMove(index: Int, count: Int, columns: Int, dx: Int, dy: Int): Int? {
    if (dy < 0 && index < columns) return null
    val target = when {
        dy != 0 -> index + dy * columns
        dx < 0 && index % columns == 0 -> index
        dx > 0 && (index % columns == columns - 1 || index == count - 1) -> index
        else -> index + dx
    }
    return target.takeIf { it in 0 until count } ?: index
}

internal fun selectedPaneResizeDelta(slots: List<Int>, selected: Int, swapped: Boolean): Float {
    val ordered = if (swapped) slots.reversed() else slots
    return if (ordered.indexOf(selected).coerceAtLeast(0) % 2 == 0) .05f else -.05f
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
