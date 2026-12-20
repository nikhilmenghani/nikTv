package com.nikhil.niktv.discovery

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.nikhil.niktv.MainActivity
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.data.ProfilePortalAccess
import com.nikhil.niktv.data.movieBoxSigningKey
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.LocalViewingOwner
import com.nikhil.niktv.ui.TileActionSheet
import com.nikhil.niktv.ui.TileSheetAction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

internal val LocalShortcutPicker = staticCompositionLocalOf<ShortcutPicker?> { null }

/** The tile menu is dismissed before this sheet opens, so keep its state at portal level. */
internal class ShortcutPicker(val portal: String) {
    var pending by mutableStateOf<MediaShortcut?>(null)
}

@Composable
internal fun MediaShortcutSheet() {
    val picker = LocalShortcutPicker.current ?: return
    val target = picker.pending ?: return
    val context = LocalContext.current
    MediaShortcutActions(target, adding = true, close = { picker.pending = null }) { action ->
        picker.pending = null
        MediaShortcuts.pin(context, target.copy(action = action))
    }
}

@Composable
private fun MediaShortcutActions(target: MediaShortcut, adding: Boolean, close: () -> Unit, select: (ShortcutAction) -> Unit) {
    val series = target.type == CatalogType.SERIES
    val choices = remember(target, adding) { target.options(adding, movieBoxSigningKey().isNotBlank()) }
    TileActionSheet(target.item.title, close = close,
        heading = if (adding) "Add to Home screen" else "Choose an action") {
        for (action in choices) key(action) {
            val (label, icon) = when (action) {
                ShortcutAction.PLAY -> (if (series) "Continue watching" else "Play movie") to Icons.Default.PlayArrow
                ShortcutAction.DETAILS -> if (series) "Open series" to Icons.Default.Tv else "Open details" to Icons.Default.Info
                ShortcutAction.ASK -> "Ask each time" to Icons.Default.List
                ShortcutAction.SEARCH -> "Search alternate sources" to Icons.Default.ManageSearch
                ShortcutAction.ALTERNATE -> "Play from another source" to Icons.Default.AltRoute
                ShortcutAction.MOVIEBOX -> "Search MovieBox" to Icons.Default.Search
                ShortcutAction.TORRENTS -> "Search torrent files" to Icons.Default.Search
            }
            TileSheetAction(label, icon, preferredEntry = action == ShortcutAction.PLAY, onClick = { select(action) })
        }
    }
}

/** Resolve a single launch without changing the pinned shortcut's saved action. */
internal class MediaShortcutPrompt(val target: MediaShortcut) {
    val result = CompletableDeferred<MediaShortcut?>()

    @Composable
    fun Show(onDismiss: () -> Unit) {
        MediaShortcutActions(target, adding = false, close = {
            if (result.complete(null)) onDismiss()
        }) {
            result.complete(target.copy(action = it))
        }
    }
}

@Serializable
internal enum class ShortcutAction { PLAY, DETAILS, ASK, SEARCH, ALTERNATE, MOVIEBOX, TORRENTS }

@Serializable
internal data class MediaShortcut(
    val owner: UserScope, val portal: String, val type: CatalogType, val item: MediaItem,
    // Older shortcuts omit this field and keep following the viewer's current episode.
    val action: ShortcutAction = ShortcutAction.PLAY
) {
    fun options(adding: Boolean, movieBox: Boolean): List<ShortcutAction> = buildList {
        val torrent = portal == ProfilePortalAccess.TORRENTS
        add(ShortcutAction.PLAY)
        if (type == CatalogType.SERIES || torrent || !item.id.startsWith("tmdb-")) add(ShortcutAction.DETAILS)
        if (adding) add(ShortcutAction.ASK)
        add(ShortcutAction.SEARCH)
        add(ShortcutAction.ALTERNATE)
        if (movieBox) add(ShortcutAction.MOVIEBOX)
        if (torrent) add(ShortcutAction.TORRENTS)
    }

    val launcherLabel: String get() = when (action) {
        ShortcutAction.PLAY -> if (type == CatalogType.SERIES) "Play ${item.title}" else item.title
        ShortcutAction.ASK -> "Menu · ${item.title}"
        ShortcutAction.DETAILS -> "Open ${item.title}"
        ShortcutAction.SEARCH -> "Search · ${item.title}"
        ShortcutAction.ALTERNATE -> "Alt play · ${item.title}"
        ShortcutAction.MOVIEBOX -> "MovieBox · ${item.title}"
        ShortcutAction.TORRENTS -> "Torrents · ${item.title}"
    }

    fun discoveryCard(): DiscoveryCard? {
        val id = item.externalTmdbId ?: return null
        return DiscoveryCard(id, type == CatalogType.SERIES, item.title, adult = item.isAdult,
            genres = item.contentGenres, originalLanguage = item.contentLanguage)
    }
}

/** Store only the identity needed to look up current progress and request fresh playback. */
internal fun shortcutTarget(owner: UserScope, portal: String, type: CatalogType, item: MediaItem): MediaShortcut? {
    if ((type != CatalogType.SERIES && type != CatalogType.MOVIES) || item.episodeNumber != null || item.id.isBlank() ||
        item.title.isBlank() || item.isAdult || item.id.contains("://")) return null
    return MediaShortcut(owner, portal, type, MediaItem(item.id, item.title, null, null,
        portalCategoryId = item.portalCategoryId, externalTmdbId = item.externalTmdbId,
        streamType = item.streamType, vodSeriesContainer = item.vodSeriesContainer,
        contentLanguage = item.contentLanguage, contentGenres = item.contentGenres))
}

internal object MediaShortcuts {
    const val ACTION = "com.nikhil.niktv.OPEN_PINNED_MEDIA"
    const val EXTRA = "niktv.shortcut_id"
    private fun preferences(context: Context) = context.getSharedPreferences("pinned_media", Context.MODE_PRIVATE)
    fun read(context: Context, id: String): MediaShortcut? = runCatching {
        if (id.length != 36) return null
        Json.decodeFromString<MediaShortcut>(preferences(context).getString(id, null) ?: return null)
    }.getOrNull()

    fun pin(context: Context, target: MediaShortcut) {
        if (Build.VERSION.SDK_INT < 26) return
        val accepted = runCatching {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return@runCatching false
            val prefs = preferences(context)
            val encoded = Json.encodeToString(target)
            val id = prefs.all.entries.firstOrNull { it.value == encoded }?.key ?: UUID.randomUUID().toString()
            val launch = Intent(context, MainActivity::class.java).setAction(ACTION).putExtra(EXTRA, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val info = ShortcutInfo.Builder(context, id).setShortLabel(target.launcherLabel)
                .setIcon(Icon.createWithResource(context, context.applicationInfo.icon)).setIntent(launch).build()
            prefs.edit().putString(id, encoded).apply()
            manager.requestPinShortcut(info, null)
        }.getOrDefault(false)
        if (!accepted) Toast.makeText(context, "Could not add a shortcut. Check your Home screen settings.", Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun pinMediaAction(item: MediaItem?, type: CatalogType?): (() -> Unit)? {
    val context = LocalContext.current
    val owner = LocalViewingOwner.current ?: return null
    val picker = LocalShortcutPicker.current ?: return null
    val target = shortcutTarget(owner, picker.portal, type ?: return null, item ?: return null) ?: return null
    val supported = remember(context) { Build.VERSION.SDK_INT >= 26 &&
        context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true }
    if (!supported) return null
    return { picker.pending = target }
}
