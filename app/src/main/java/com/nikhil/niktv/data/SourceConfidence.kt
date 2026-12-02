package com.nikhil.niktv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal data class SourceConfidence(val successes: Long = 0, val failures: Long = 0) {
    val samples get() = successes + failures
    val score get() = (successes + 1.0) / (samples + 2.0)
}
/** Per-device counter components merge through normal profile sync without lost concurrent increments. */
internal object SourceConfidenceStore {
    const val DOMAIN = "source_server_confidence_v1"
    private val edits = Mutex()
    private fun prefs(context: Context, owner: UserScope?) = UserProfilePreferences.get(context, DOMAIN, owner = owner)
    fun read(context: Context, owner: UserScope?, id: String): SourceConfidence {
        var yes = 0L; var no = 0L
        prefs(context, owner).all.forEach { (key, value) -> if (key.startsWith("$id|")) {
            val counts = (value as? String).orEmpty().split(',')
            yes += counts.getOrNull(0)?.toLongOrNull()?.coerceAtLeast(0) ?: 0
            no += counts.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(0) ?: 0
        } }
        return SourceConfidence(yes, no)
    }
    fun <T> order(context: Context, owner: UserScope?, values: List<T>, id: (T) -> String): List<T> =
        values.sortedByDescending { read(context, owner, id(it)).score }
    suspend fun record(context: Context, owner: UserScope?, id: String, found: Boolean) = withContext(Dispatchers.IO) {
        if (owner != null) UserProfilePreferences.warm(context, owner)
        edits.withLock {
            val local = context.getSharedPreferences("source_confidence_device", Context.MODE_PRIVATE)
            val device = local.getString("id", null) ?: UUID.randomUUID().toString().also { local.edit().putString("id", it).commit() }
            val preferences = prefs(context, owner)
            val key = "$id|$device"
            val prior = preferences.getString(key, "0,0").orEmpty().split(',')
            val yes = prior.getOrNull(0)?.toLongOrNull() ?: 0L
            val no = prior.getOrNull(1)?.toLongOrNull() ?: 0L
            check(preferences.edit().putString(key, "${yes + if (found) 1 else 0},${no + if (found) 0 else 1}").commit())
        }
    }
}
