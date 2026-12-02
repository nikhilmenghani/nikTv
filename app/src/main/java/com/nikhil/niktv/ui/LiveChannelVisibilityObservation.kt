package com.nikhil.niktv.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.nikhil.niktv.data.*

internal data class LiveChannelVisibilityObservation(val owner: UserScope?, val excluded: Map<String, Set<String>>, val ready: Boolean)

@Composable
internal fun rememberLiveChannelVisibility(connection: String): LiveChannelVisibilityObservation {
    val context = LocalContext.current.applicationContext
    val users = remember(context) { UserSyncStore.get(context) }
    val selected by users.selectedScope.collectAsState()
    val owner = LocalViewingOwner.current ?: selected
    val excluded by key(owner, connection) { produceState<Map<String, Set<String>>?>(null, context, owner, connection) {
        // Do not retain the previous viewer's filters during a profile switch.
        value = null
        LiveChannelVisibilityPreferences.observe(context, owner, connection).collect { value = it }
    }
    }
    return LiveChannelVisibilityObservation(owner, excluded.orEmpty(), excluded != null)
}
