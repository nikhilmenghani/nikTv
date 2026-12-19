package com.nikhil.niktv.ui

import java.text.Normalizer
import java.util.Locale

/** Labels and aliases only: preferences, credentials and provider data never enter this index. */
internal data class SettingsSearchEntry(
    val id: String,
    val title: String,
    val page: SettingsPage,
    val aliases: List<String> = emptyList()
) {
    val breadcrumb: String
        get() = generateSequence(page) { it.parent }.take(16).toList().asReversed().joinToString(" › ") { it.title }
}

/** Shared by the index and the real control's focus registration. */
internal fun settingsSearchId(page: SettingsPage, title: String): String =
    "${page.name.lowercase(Locale.ROOT)}:${normalizeSettingsSearch(title).replace(' ', '_')}"

private fun normalizeSettingsSearch(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
    .replace(Regex("\\p{M}+"), "")
    .lowercase(Locale.ROOT)
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
    .trim()
    .replace(Regex("\\s+"), " ")

/**
 * Only directly reachable settings are listed. Profile-selection-dependent pages and
 * hidden catalog-cloud tools are deliberately absent: search must not bypass setup/access.
 * Conditional preference rows use aliases on their owning page rather than a dead row target.
 */
internal fun settingsSearchEntries(hasPortal: Boolean, debug: Boolean): List<SettingsSearchEntry> = buildList {
    fun page(page: SettingsPage, vararg aliases: String) {
        add(SettingsSearchEntry("page:${page.name}", page.title, page, aliases.toList()))
    }
    fun row(page: SettingsPage, title: String, vararg aliases: String) {
        add(SettingsSearchEntry(settingsSearchId(page, title), title, page, aliases.toList()))
    }

    page(SettingsPage.PLAYBACK, "video", "movie", "series", "player")
    page(SettingsPage.DISPLAY, "screen", "appearance", "brightness", "orientation", "rotation", "on screen dpad", "remote")
    page(SettingsPage.PROFILES, "people", "viewer", "parents", "profile settings", "parental controls", "pin", "pinch to zoom", "swipe volume brightness", "gesture controls", "languages", "content filters", "kids")
    page(SettingsPage.PROFILE_SYNC, "GitHub", "watch progress", "continue watching", "manual sync", "pull profile", "sync all enabled")
    page(SettingsPage.MANAGE_PROFILES, "IPTV", "Stalker", "MAG", "Xtream", "credentials", "shared connection", "portal address")
    page(SettingsPage.PRIVATE_CONFIGURATION, "GitHub owner", "private repository", "configuration file", "env", "read token", "TMDB API key", "OpenSubtitles", "subtitles credentials")
    page(SettingsPage.PAIRING, "pair devices", "nearby", "remote", "QR code", "configuration transfer")
    page(SettingsPage.LIBRARY, "catalog", "offline", "downloads", "storage", "cache", "backup")
    page(SettingsPage.CATALOG_UPDATES, "catalog scan", "IPTV scan", "resume scan", "refresh all", "check new channels", "schedule")
    page(SettingsPage.BROWSE_REFRESH, "provider searches", "cached lists", "refresh", "search behavior")
    page(SettingsPage.TORRENT_SOURCES, "Torrentio", "Stremio", "add ons", "MyTorrentClub", "torrent providers", "manifest URL")
    page(SettingsPage.DOWNLOADS, "download speed", "acceleration", "IPTV connections", "torrent speed", "Wi-Fi only", "resume downloads")
    page(SettingsPage.STORAGE, "disk space", "downloads", "recordings", "torrent files", "stream cache", "delete files", "free space", "cached APKs", "downloaded update installers")
    page(SettingsPage.BACKUPS, "backup activity", "export", "import", "restore")
    page(SettingsPage.DEVICE_BACKUP, "full device backup", "export backup", "import backup", "restore settings", "favorites", "watch history")
    page(SettingsPage.BACKUP_DESTINATION, "GitHub username", "repository", "personal access token", "PAT", "backup password", "encryption", "automatic device backup", "scheduled backup", "local file")
    page(SettingsPage.APP, "version", "updates", "installer", "APK")
    page(SettingsPage.DIAGNOSTICS, "logs", "playback errors", "HTTP", "server", "authentication", "debugging", "trace")
    page(SettingsPage.UPDATE_PREFERENCES, "update enforcement", "installer architecture", "arm64", "Fire TV APK")
    page(SettingsPage.RESET, "account", "user profiles", "disconnect", "logout", "delete profile")
    page(SettingsPage.COMPATIBILITY, "audio", "sound", "earphones", "recovery")

    row(SettingsPage.PLAYBACK, "Playback engine", "decoder", "codec", "hardware", "software", "ExoPlayer", "VLC", "MPV", "Flow", "video player")
    row(SettingsPage.PLAYBACK, "Player media browser", "channel list", "episode list", "queue", "grid", "list view")
    row(SettingsPage.PLAYBACK, "Default season", "first season", "latest season", "series start season")
    row(SettingsPage.PLAYBACK, "Are you still watching?", "inactivity", "watch time", "episode limit", "without interaction", "automatic pause")
    row(SettingsPage.COMPATIBILITY, "Continue video if audio fails", "audio failure", "sound recovery", "earphones", "ExoPlayer")
    row(SettingsPage.DISPLAY, "Modern menu search", "legacy search", "search page", "menu search", "search overlay")
    row(SettingsPage.DISPLAY, "Keep screen awake", "sleep", "screen timeout", "caffeine", "keep awake", "display timeout")
    row(SettingsPage.LIBRARY, "Use local catalog first", "offline catalog", "cached titles", "local database", "fast browsing")
    row(SettingsPage.BROWSE_REFRESH, "Automatic provider search", "manual search", "press search", "while typing", "server requests", "IPTV search")
    row(SettingsPage.BROWSE_REFRESH, "Refresh cached lists after", "cache duration", "expiry", "refresh interval", "cached categories")
    row(SettingsPage.MANAGE_PROFILES, "Configure portal", "add portal", "Stalker", "MAG", "Xtream", "connection setup")
    row(SettingsPage.BACKUPS, "Backup activity", "backup status", "transfer", "backup history")
    row(SettingsPage.BACKUP_DESTINATION, "Save backups to", "backup location", "local file", "GitHub")
    row(SettingsPage.BACKUP_DESTINATION, "Backup device name", "device label", "rename backup device")
    row(SettingsPage.TORRENT_SOURCES, "Base URL", "MyTorrentClub", "website address", "torrent search URL")
    row(SettingsPage.TORRENT_SOURCES, "Backup URL", "MyTorrentClub", "web seeds", "backup address")
    row(SettingsPage.PRIVATE_CONFIGURATION, "GitHub owner", "private configuration account")
    row(SettingsPage.PRIVATE_CONFIGURATION, "Private GitHub repository", "myenv", "environment repository")
    row(SettingsPage.PRIVATE_CONFIGURATION, "Configuration file", "env", "environment file")
    row(SettingsPage.PRIVATE_CONFIGURATION, "GitHub read token", "private configuration credentials", "access token")
    row(SettingsPage.APP, "Check for updates on startup", "automatic update check", "startup updates")
    row(SettingsPage.APP, "Check for updates", "new version", "download update", "install update", "upgrade")
    row(SettingsPage.APP, "Delete older update APKs", "delete installers", "APK cleanup", "free update storage")
    row(SettingsPage.UPDATE_PREFERENCES, "Require available updates", "mandatory update", "update gate", "enforcement")
    row(SettingsPage.UPDATE_PREFERENCES, "Installer package", "APK architecture", "arm64", "armeabi", "universal", "Fire TV")
    row(SettingsPage.DIAGNOSTICS, "Capture logs", "record logs", "playback error", "HTTP error", "diagnostic capture")
    row(SettingsPage.DIAGNOSTICS, "Include URLs & credentials", "unmask", "authentication headers", "cookies", "tokens", "sensitive logs", "server authentication")
    row(SettingsPage.DIAGNOSTICS, "View logs", "share logs", "clear logs", "diagnostic report", "export logs")
    row(SettingsPage.RESET, "User profiles", "manage users", "delete user profile", "people")
    row(SettingsPage.RESET, "GitHub account", "disconnect", "logout", "sign out", "authentication")

    if (hasPortal) {
        page(SettingsPage.CONNECTION, "portal URL", "session", "authentication", "MAC address", "credentials")
        page(SettingsPage.CATALOG_MEDIA_TYPES, "Live TV", "movies", "series", "catalog scan by media type")
        page(SettingsPage.CATALOG_TOOLS, "saved database", "stored provider IDs", "local channels", "catalog tools")
        row(SettingsPage.CONNECTION, "Renew expired sessions automatically", "authentication", "reauthenticate", "session recovery", "token refresh")
        row(SettingsPage.CONNECTION, "Re-authenticate", "login", "fresh session", "portal authentication")
        row(SettingsPage.CONNECTION, "Edit connection", "portal address", "IPTV credentials", "MAC", "username", "password")
        row(SettingsPage.BROWSE_REFRESH, "Initial category load", "page size", "items per page", "IPTV category size")
        row(SettingsPage.CATALOG_UPDATES, "Automatic catalog updates", "scan interval", "background scan", "new episodes", "new channels")
    }
    if (debug) row(SettingsPage.PROFILE_SYNC, "Manual pull only (debug)", "sync uploads", "read only sync", "developer")
}.distinctBy { it.id }

/** All query terms must match; exact titles rank ahead of aliases and category paths. */
internal fun searchSettings(entries: List<SettingsSearchEntry>, query: String): List<SettingsSearchEntry> {
    val normalized = normalizeSettingsSearch(query)
    if (normalized.isBlank()) return emptyList()
    val terms = normalized.split(' ')
    return entries.mapNotNull { entry ->
        val title = normalizeSettingsSearch(entry.title)
        val aliases = entry.aliases.map(::normalizeSettingsSearch)
        val breadcrumb = normalizeSettingsSearch(entry.breadcrumb)
        val all = "$title ${aliases.joinToString(" ")} $breadcrumb"
        if (!terms.all { it in all }) return@mapNotNull null
        val rank = when {
            title == normalized -> 0
            title.startsWith(normalized) -> 1
            normalized in title -> 2
            aliases.any { it == normalized } -> 3
            aliases.any { it.startsWith(normalized) } -> 4
            terms.all { it in title } -> 5
            terms.all { term -> aliases.any { term in it } } -> 6
            else -> 7
        }
        Triple(entry, rank, title)
    }.sortedWith(compareBy<Triple<SettingsSearchEntry, Int, String>> { it.second }
        .thenBy { if (it.first.id.startsWith("page:")) 1 else 0 }
        .thenBy { it.third }
        .thenBy { it.first.id })
        .map { it.first }
}
