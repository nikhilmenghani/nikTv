package com.nikhil.niktv.discovery

import android.content.Context
import android.content.Intent
import android.appwidget.AppWidgetManager
import android.content.pm.PackageManager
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    var chosen by remember(target) { mutableStateOf<MediaShortcut?>(null) }
    val selection = if (target.type == CatalogType.LIVE_TV) target else chosen
    if (selection == null) {
        MediaShortcutActions(target, adding = true, close = { picker.pending = null }) { action ->
            chosen = target.copy(action = action)
        }
        return
    }
    val scope = rememberCoroutineScope()
    var saving by remember(selection) { mutableStateOf(false) }
    var instructions by remember(selection) { mutableStateOf<String?>(null) }
    val shortcut = remember(context) { MediaShortcuts.supported(context) }
    val widgets = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS) }
    val pinWidget = remember(context) { widgets && Build.VERSION.SDK_INT >= 26 &&
        runCatching { AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported }.getOrDefault(false) }
    fun place(mode: HomePlacement) {
        if (saving) return
        saving = true
        scope.launch {
            val id = withContext(Dispatchers.IO) { MediaShortcuts.save(context, selection) }
            if (id == null) {
                Toast.makeText(context, "Could not save this Home screen action. Check device storage.", Toast.LENGTH_LONG).show()
            } else {
                val requested = when (mode) {
                    HomePlacement.SHORTCUT -> MediaShortcuts.pin(context, id, selection)
                    HomePlacement.WIDGET -> MediaWidget.pin(context, id, selection)
                    HomePlacement.MANUAL -> false
                }
                if (requested) picker.pending = null
                else if (widgets && withContext(Dispatchers.IO) { MediaWidget.stage(context, id) }) {
                    instructions = (if (mode == HomePlacement.MANUAL) "" else "Your launcher declined the request. ") +
                        "Long-press an empty spot on Home, open Widgets and add NikTV Media within 10 minutes."
                } else Toast.makeText(context, "Could not add to Home. Check your launcher settings.", Toast.LENGTH_LONG).show()
            }
            saving = false
        }
    }
    val help = instructions
    key(help) {
        TileActionSheet(help ?: selection.launcherLabel, heading = if (help == null) "Add to Home screen" else "Add widget manually",
            close = { if (!saving) { if (help == null && chosen != null) chosen = null else picker.pending = null } }) {
            if (help != null) {
                TileSheetAction("Got it", Icons.Default.Check, preferredEntry = true) { picker.pending = null }
            } else {
                if (shortcut) TileSheetAction("Add shortcut", Icons.Default.AddToHomeScreen, preferredEntry = true) {
                    place(HomePlacement.SHORTCUT)
                }
                if (pinWidget) TileSheetAction("Add widget", Icons.Default.Widgets, preferredEntry = !shortcut) {
                    place(HomePlacement.WIDGET)
                }
                if (widgets) TileSheetAction("Add widget manually", Icons.Default.TouchApp, preferredEntry = !shortcut && !pinWidget) {
                    place(HomePlacement.MANUAL)
                }
            }
        }
    }
}

private enum class HomePlacement { SHORTCUT, WIDGET, MANUAL }

@Composable
private fun MediaShortcutActions(target: MediaShortcut, adding: Boolean, close: () -> Unit, select: (ShortcutAction) -> Unit) {
    val series = target.type == CatalogType.SERIES
    val choices = remember(target, adding) { target.options(adding, movieBoxSigningKey().isNotBlank()) }
    TileActionSheet(target.item.title, close = close,
        heading = if (adding) "Add to Home screen" else "Choose an action") {
        for (action in choices) key(action) {
            val (label, icon) = when (action) {
                ShortcutAction.PLAY -> (when { series -> "Continue watching"; target.type == CatalogType.LIVE_TV -> "Play channel"; else -> "Play movie" }) to Icons.Default.PlayArrow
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
        if (type == CatalogType.LIVE_TV) return@buildList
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
    if (type == CatalogType.LIVE_TV && portal == ProfilePortalAccess.TORRENTS) return null
    if (type == CatalogType.RADIO || item.episodeNumber != null || item.id.isBlank() ||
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

    fun supported(context: Context) = Build.VERSION.SDK_INT >= 26 && runCatching {
        context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true
    }.getOrDefault(false)

    fun save(context: Context, target: MediaShortcut): String? {
        val prefs = preferences(context)
        val encoded = Json.encodeToString(target)
        prefs.all.entries.firstOrNull { it.value == encoded }?.let { return it.key }
        val id = UUID.randomUUID().toString()
        return id.takeIf { prefs.edit().putString(id, encoded).commit() }
    }

    fun launchIntent(context: Context, id: String) =
        Intent(context, MainActivity::class.java).setAction(ACTION).putExtra(EXTRA, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun pin(context: Context, id: String, target: MediaShortcut): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        return runCatching {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return@runCatching false
            val info = ShortcutInfo.Builder(context, id).setShortLabel(target.launcherLabel)
                .setIcon(Icon.createWithResource(context, context.applicationInfo.icon)).setIntent(launchIntent(context, id)).build()
            manager.requestPinShortcut(info, MediaWidget.confirmation(context, id, widget = false).intentSender)
        }.getOrDefault(false)
    }
}

@Composable
internal fun pinMediaAction(item: MediaItem?, type: CatalogType?): (() -> Unit)? {
    val context = LocalContext.current
    val owner = LocalViewingOwner.current ?: return null
    val picker = LocalShortcutPicker.current ?: return null
    val target = shortcutTarget(owner, picker.portal, type ?: return null, item ?: return null) ?: return null
    val supported = remember(context) { MediaShortcuts.supported(context) ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS) }
    if (!supported) return null
    return { picker.pending = target }
}
