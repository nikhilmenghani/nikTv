package com.nikhil.niktv.ui

import com.nikhil.niktv.model.PlayingMedia

/** Source identity comes from the active selection, never a signed URL or account credentials. */
internal fun playerSourceInformation(media: PlayingMedia): String {
    val alternate = media.alternateSource
    val selected = alternate?.streams?.firstOrNull { it.id == alternate.selectedId }
    val name = when {
        selected != null -> selected.label
        alternate != null -> alternate.target.provider.name.lowercase().replace('_', ' ')
            .replaceFirstChar(Char::uppercaseChar)
        media.offlinePlayback -> "Offline download"
        media.externalPlayback -> "Opened file or link"
        media.logicalPortalId.contains("torrent", ignoreCase = true) -> "Torrent stream"
        media.logicalPortalId.contains("xtream", ignoreCase = true) -> "Xtream IPTV"
        media.logicalPortalId.contains("stalker", ignoreCase = true) -> "Stalker IPTV"
        media.logicalPortalId.contains("sport", ignoreCase = true) -> "Sports"
        else -> "IPTV stream"
    }
    return "Source · $name"
}
