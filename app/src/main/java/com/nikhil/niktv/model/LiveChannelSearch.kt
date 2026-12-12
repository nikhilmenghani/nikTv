package com.nikhil.niktv.model

private const val UNTIMED_PROGRAMME_FRESHNESS_MS = 5 * 60_000L

/** When a displayed row stops being safe to show, including provider text without times. */
fun LiveProgramme.freshUntilMillis(): Long? =
    if (startTimeMillis != null && endTimeMillis != null) endTimeMillis
    else observedAtMillis?.let { observed ->
        minOf(endTimeMillis ?: Long.MAX_VALUE, observed + UNTIMED_PROGRAMME_FRESHNESS_MS)
    }

/** A successful guide response replaces the previous guide, including an empty response. */
fun MediaItem.withFreshLiveSchedule(schedule: List<LiveProgramme>, now: Long): MediaItem {
    val updated = copy(
        liveProgramme = null,
        liveSchedule = schedule.filter {
            !isMissingLiveProgrammeTitle(it.title) && (it.endTimeMillis == null || it.endTimeMillis > now)
        }.distinct().sortedBy { it.startTimeMillis ?: Long.MAX_VALUE }
    )
    return updated.copy(liveProgramme = updated.currentLiveProgramme(now))
}

/** Do not match tomorrow's schedule or stale "now playing" text from disk. */
fun MediaItem.currentLiveProgramme(now: Long): LiveProgramme? {
    fun LiveProgramme.isAiring(): Boolean {
        if (isMissingLiveProgrammeTitle(title)) return false
        if (startTimeMillis != null && startTimeMillis > now) return false
        if (endTimeMillis != null && endTimeMillis <= now) return false
        if (startTimeMillis != null && endTimeMillis != null) return true
        return observedAtMillis?.let { now - it in 0 until UNTIMED_PROGRAMME_FRESHNESS_MS } == true
    }
    return liveSchedule.firstOrNull {
        it.startTimeMillis != null && it.endTimeMillis != null && it.isAiring()
    } ?: liveSchedule.firstOrNull {
        // Some providers return the current short-EPG row without broadcast
        // bounds. It is still the same programme shown by the full-guide
        // calendar, and observedAtMillis prevents it becoming a stale match.
        (it.startTimeMillis == null || it.endTimeMillis == null) && it.isAiring()
    } ?: liveProgramme?.takeIf { it.isAiring() }
}

fun MediaItem.matchesLiveChannelQuery(query: String, now: Long): Boolean =
    liveChannelMatcher(query, now)(this)

/** Reuse tokenization across all channel and programme names in one scan. */
internal fun liveChannelMatcher(query: String, now: Long): (MediaItem) -> Boolean {
    val matchesKeywords = titleKeywordMatcher(query)
    val compactQuery = query.trim().lowercase().takeIf { it.length >= 3 && it.all(Char::isLetterOrDigit) }
    fun String.matches(): Boolean {
        if (matchesKeywords(this)) return true
        // Providers spell names such as "Shin-chan" and "Shinchan" differently.
        return compactQuery != null && lowercase().filter(Char::isLetterOrDigit).contains(compactQuery)
    }
    return { item -> item.title.matches() || item.currentLiveProgramme(now)?.title?.matches() == true }
}
