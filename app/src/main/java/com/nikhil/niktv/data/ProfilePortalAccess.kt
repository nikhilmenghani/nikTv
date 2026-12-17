package com.nikhil.niktv.data

import android.content.Context
import android.content.SharedPreferences
import com.nikhil.niktv.model.PortalProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/** Profile permissions sync as opaque connection IDs; connection credentials remain device-owned. */
internal object ProfilePortalAccess {
    val LocalBlockedTabs = androidx.compose.runtime.staticCompositionLocalOf<Set<String>> { emptySet() }
    private val edits = kotlinx.coroutines.sync.Mutex()
    private const val DOMAIN = "profile_portal_access_v1"
    const val SPORTS = "sports"
    const val PLAYFY = "playfy"
    const val TORRENTS = "torrents"
    const val FLIXQUEST_LIVE = "flixquest_live"
    const val CRICBUZZ = "cricbuzz"
    val sportsSources = setOf(SPORTS, PLAYFY, FLIXQUEST_LIVE, CRICBUZZ)
    fun sportsAllowed(hidden: Set<String>) = sportsSources.any { it !in hidden }
    fun key(portal: PortalProfile): String = MessageDigest.getInstance("SHA-256")
        .digest(portal.cacheKey().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun preferences(context: Context, owner: UserScope) = UserProfilePreferences.get(context, DOMAIN, owner = owner)
    fun denied(context: Context, owner: UserScope?) =
        owner?.let { preferences(context, it).getStringSet("admin_limits", emptySet()) }.orEmpty()
    fun userTabs(context: Context, owner: UserScope?) =
        owner?.let { preferences(context, it).getStringSet("viewer_tabs", emptySet()) }.orEmpty()
    fun tab(portal: String, label: String) = "tab/$portal/$label"
    const val HUB = "sports_hub"
    fun tabs(portal: String) = when (portal) {
        HUB -> listOf("Events", "Channels", "Highlights")
        TORRENTS -> listOf("Home", "Movies", "Series", "My List")
        else -> listOf("Home", "Movies", "Series", "Live TV", "My List")
    }
    fun blocked(hidden: Set<String>, portal: String) = tabs(portal).filterTo(mutableSetOf()) { tab(portal, it) in hidden }
    // If Admin narrows the list to only tabs the viewer previously hid, restore
    // one permitted tab rather than leaving an empty navigation bar.
    fun effective(viewer: Set<String>, limits: Set<String>, preferences: Set<String>): Set<String> {
        val hidden = (viewer + limits + preferences).toMutableSet()
        preferences.filter { it.startsWith("tab/") }.map { it.substringAfter('/').substringBefore('/') }.distinct().forEach { portal ->
            val allowed = tabs(portal).map { tab(portal, it) }.filterNot { it in limits }
            if (allowed.isNotEmpty() && allowed.all { it in hidden }) hidden.remove(allowed.first())
        }
        return hidden
    }
    fun hidden(context: Context, owner: UserScope?): Set<String> =
        effective(viewerHidden(context, owner), denied(context, owner), userTabs(context, owner))
    fun viewerHidden(context: Context, owner: UserScope?): Set<String> {
        val prefs = owner?.let { preferences(context, it) }
        val hidden = prefs?.getStringSet("hidden", emptySet()).orEmpty().toMutableSet()
        // New optional portals stay opt-in for existing profiles, including Easy profiles.
        if (prefs?.getBoolean("torrents_enabled", false) != true) hidden.add(TORRENTS)
        if (prefs?.getBoolean("flixquest_live_enabled", false) != true) hidden.add(FLIXQUEST_LIVE)
        if (prefs?.getBoolean("cricbuzz_configured", false) != true && SPORTS in hidden) hidden.add(CRICBUZZ)
        return hidden
    }
    fun allowed(context: Context, portal: PortalProfile, owner: UserScope? = UserSyncStore.get(context).selectedScope.value) =
        key(portal) !in hidden(context, owner)
    fun observe(context: Context, owner: UserScope?) = callbackFlow {
        if (owner == null) { trySend(setOf(TORRENTS, FLIXQUEST_LIVE)); close(); return@callbackFlow }
        UserProfilePreferences.warm(context, owner)
        val prefs = preferences(context, owner)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(hidden(context, owner)) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(hidden(context, owner))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()
    suspend fun setAllowed(context: Context, owner: UserScope, key: String, allowed: Boolean) = withContext(Dispatchers.IO) {
        UserProfilePreferences.warm(context, owner)
        edits.lock()
        try {
            if (allowed && key in denied(context, owner)) return@withContext
            val next = viewerHidden(context, owner).toMutableSet()
            if (allowed) next.remove(key) else next.add(key)
            check(preferences(context, owner).edit().putStringSet("hidden", next).apply {
                if (key == TORRENTS) putBoolean("torrents_enabled", allowed)
                if (key == FLIXQUEST_LIVE) putBoolean("flixquest_live_enabled", allowed)
                if (key == CRICBUZZ) putBoolean("cricbuzz_configured", true)
            }.commit())
        } finally { edits.unlock() }
    }
}
