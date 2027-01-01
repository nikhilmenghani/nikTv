package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.PlayingMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class PlayerAudioTrackOption(val id: String, val label: String, val selected: Boolean)

/** Each local copy can contain different dubs, even for the same movie ID. */
internal class OfflineAudioChoice(context: android.content.Context, owner: UserScope?, uri: String) {
    private val preferences = context.getSharedPreferences("offline_audio", android.content.Context.MODE_PRIVATE)
    private val key = java.util.UUID.nameUUIDFromBytes(
        "${owner?.accountId}\u0000${owner?.profileId}\u0000$uri".toByteArray()
    ).toString()
    private var handled = false

    fun save(id: String, label: String) {
        handled = true
        preferences.edit().putString(key, "$id\n$label").apply()
    }

    suspend fun restore(tracks: List<PlayerAudioTrackOption>, select: (String) -> Unit) {
        if (handled || tracks.size < 2) return
        val value = withContext(Dispatchers.IO) { preferences.getString(key, null) } ?: return
        if (handled) return // A manual choice while reading always wins.
        val id = value.substringBefore('\n')
        val label = value.substringAfter('\n')
        val track = tracks.firstOrNull { it.id == id && it.label == label }
            ?: tracks.singleOrNull { it.label == label } ?: return
        handled = true
        if (!track.selected) select(track.id)
    }
}

@Composable
internal fun rememberOfflineAudioChoice(media: PlayingMedia, owner: UserScope?, player: Any): OfflineAudioChoice? {
    val context = LocalContext.current.applicationContext
    return remember(owner, media.url, media.offlinePlayback, player) {
        if (media.offlinePlayback) OfflineAudioChoice(context, owner, media.url) else null
    }
}

@Composable
internal fun PlayerAudioTrackDialog(
    tracks: List<PlayerAudioTrackOption>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val requesters = remember(tracks.map { it.id }) { tracks.map { FocusRequester() } }
    val entry = requesters.getOrNull(tracks.indexOfFirst { it.selected }.coerceAtLeast(0))
    NikMenuSheet(expanded = true, onDismissRequest = onDismiss, title = "Audio language", initialFocus = entry) {
        tracks.forEachIndexed { index, track -> key(track.id) {
            NikDropdownMenuItem(
                text = { Text(track.label) },
                onClick = { onSelect(track.id) },
                modifier = Modifier.focusRequester(requesters[index]),
                trailingIcon = if (track.selected) ({ Icon(Icons.Default.Check, "Selected") }) else null,
                selected = track.selected)
        } }
    }
}
