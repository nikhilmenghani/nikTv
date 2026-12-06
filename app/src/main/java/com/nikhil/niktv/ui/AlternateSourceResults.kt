package com.nikhil.niktv.ui

import com.nikhil.niktv.data.AlternateSourceTarget
import com.nikhil.niktv.data.UserScope

/** Session-only signed links. Hiding a chooser is not cancellation or a new lookup. */
internal class AlternateSourceResults(private val clock: () -> Long) {
    private data class Key(val owner: UserScope?, val profile: String, val target: AlternateSourceTarget)
    private data class Entry(val saved: Long, val state: AlternateSourcePickerState)
    private val entries = mutableMapOf<Key, Entry>()
    private fun key(owner: UserScope?, profile: String, target: AlternateSourceTarget) =
        Key(owner, profile, target.copy(preferredHeight = null))

    fun save(owner: UserScope?, state: AlternateSourcePickerState) {
        val target = state.lookupTarget ?: return
        if (state.loading && state.streams.isEmpty()) return
        val now = clock()
        entries.entries.removeAll { now - it.value.saved > HOUR }
        // Selection changes and repeated openings must not extend a signed link's lifetime.
        val saved = state.resultsAtMillis ?: now
        entries[key(owner, state.profileKey, target)] = Entry(saved, state.copy(
            minimized = false, loading = false, searchPaused = false, automaticPlay = false, resultsAtMillis = saved))
    }

    fun get(owner: UserScope?, profile: String, target: AlternateSourceTarget): AlternateSourcePickerState? {
        val key = key(owner, profile, target)
        val entry = entries[key] ?: return null
        if (clock() - entry.saved > HOUR) { entries.remove(key); return null }
        return entry.state
    }

    fun clear() = entries.clear()
    companion object { const val HOUR = 60 * 60 * 1000L }
}
