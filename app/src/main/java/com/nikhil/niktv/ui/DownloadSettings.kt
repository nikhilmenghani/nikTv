package com.nikhil.niktv.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.nikhil.niktv.data.DownloadPolicy
import com.nikhil.niktv.model.PortalProfile

@Composable
internal fun DownloadSettings(portals: List<PortalProfile>, showTorrents: Boolean) {
    val context = LocalContext.current
    val policy = remember(context) { DownloadPolicy(context) }
    @Composable fun toggle(key: String, title: String, hint: String, default: Boolean = true) {
        var checked by remember(key) { mutableStateOf(policy.enabled(key, default)) }
        SettingsControlRow(title, description = hint, checked = checked, onToggle = {
            policy.set(key, it)
            checked = it
        })
    }
    @Composable fun choice(key: String, title: String, hint: String, default: Int, options: List<Pair<Int, String>>) {
        var value by remember(key) { mutableIntStateOf(policy.number(key, default)) }
        SettingsPickerRow(title, options, value, { policy.set(key, it); value = it }, hint)
    }
    SettingsSection("Network", SettingsPage.DOWNLOADS) {
        toggle("wifi", "Wi-Fi only", "Use unmetered Wi-Fi for new jobs and retries.", false)
        toggle("priority", "Prioritize playback", "Limit background transfers while watching.")
        toggle("accelerate", "Accelerate alternate sources", "Use parallel requests for compatible videos and highlights. IPTV is configured separately.")
        choice("lanes", "Connections per file", "For alternate sources. Highlights use up to two.", 4,
            listOf(1 to "1", 2 to "2", 3 to "3", 4 to "4"))
    }
    if (portals.isNotEmpty()) SettingsSection("IPTV connections", SettingsPage.DOWNLOADS) {
        portals.distinctBy { it.cacheKey() }.forEach { portal ->
            choice(DownloadPolicy.portalSetting(portal.cacheKey()), portal.name.ifBlank { portal.displayName },
                "Only select two if your subscription allows it. Playback on this device uses a slot.", 1,
                listOf(1 to "1 · Acceleration off", 2 to "2 · Allow parallel downloads"))
        }
    }
    if (showTorrents) SettingsSection("Torrents", SettingsPage.DOWNLOADS) {
        choice("rate", "Speed per download", "Streaming and next-episode prefetch use separate limits.", 0,
            listOf(0 to "Unlimited", 512 to "512 KiB/s", 1024 to "1 MiB/s", 2048 to "2 MiB/s",
                4096 to "4 MiB/s", 8192 to "8 MiB/s"))
        choice("jobs", "Simultaneous downloads", "Applies as jobs start.", 2, listOf(1 to "1", 2 to "2"))
    }
    SettingsSection("Recovery", SettingsPage.DOWNLOADS) {
        toggle("retry", "Resume interrupted downloads", "Retry temporary connection failures. Manually paused jobs stay paused.")
        toggle("verify", "Verify completed downloads", "Check video tracks before saving. File length and torrent piece checks always run.")
    }
}

@Composable
internal fun TrackDownloadPlayback(media: com.nikhil.niktv.model.PlayingMedia) {
    if (media.offlinePlayback) return
    // Alternate videos can carry an IPTV library key without using the portal.
    val portal = media.profileKey.takeIf { it.isNotBlank() && media.alternateSource == null && !media.externalPlayback }
    DisposableEffect(portal) {
        DownloadPolicy.playback(portal, 1)
        onDispose { DownloadPolicy.playback(portal, -1) }
    }
}
