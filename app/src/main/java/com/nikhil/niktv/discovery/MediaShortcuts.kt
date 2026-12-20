package com.nikhil.niktv.discovery

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.nikhil.niktv.MainActivity
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.LocalViewingOwner
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

internal val LocalShortcutPortal = staticCompositionLocalOf<String?> { null }

@Serializable
internal data class MediaShortcut(val owner: UserScope, val portal: String, val type: CatalogType, val item: MediaItem) {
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
            val info = ShortcutInfo.Builder(context, id).setShortLabel(target.item.title)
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
    val portal = LocalShortcutPortal.current ?: return null
    val target = shortcutTarget(owner, portal, type ?: return null, item ?: return null) ?: return null
    val supported = remember(context) { Build.VERSION.SDK_INT >= 26 &&
        context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true }
    if (!supported) return null
    return { MediaShortcuts.pin(context, target) }
}
