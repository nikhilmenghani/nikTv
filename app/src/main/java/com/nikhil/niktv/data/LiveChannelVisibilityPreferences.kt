package com.nikhil.niktv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** Uses the existing portable domain: viewer ownership, outbox, sync and backup
 * are identical to category collections. Rebuildable caches never own choices. */
internal object LiveChannelVisibilityPreferences {
    private fun prefix(connection: String) = "$connection|LIVE_TV|subcategories|"
    private fun prefs(context: Context, owner: UserScope?) =
        UserProfilePreferences.get(context, "browse_collections", owner = owner)
    fun read(context: Context, owner: UserScope?, connection: String): Map<String, Set<String>> {
        val prefix = prefix(connection)
        return prefs(context, owner).all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix)) null else (value as? Set<*>)?.let {
                key.removePrefix(prefix) to it.filterIsInstance<String>().toSet()
            }
        }.toMap()
    }
    fun observe(context: Context, owner: UserScope?, connection: String) = callbackFlow {
        if (owner != null) UserProfilePreferences.warm(context, owner)
        val preferences = prefs(context, owner)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(prefix(connection))) trySend(read(context, owner, connection))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(read(context, owner, connection))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    suspend fun save(context: Context, owner: UserScope?, connection: String,
        changes: Map<String, Set<String>>) = withContext(Dispatchers.IO) {
        if (owner != null) UserProfilePreferences.warm(context, owner)
        val editor = prefs(context, owner).edit()
        changes.forEach { (scope, excluded) -> editor.putStringSet(prefix(connection) + scope, excluded) }
        check(editor.commit()) { "Could not save channel subcategories." }
    }
}
