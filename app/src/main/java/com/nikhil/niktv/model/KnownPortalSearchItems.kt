package com.nikhil.niktv.model

/** Only the selected portal's provider identities may supplement catalogue search. */
internal fun knownPortalSearchItems(profile: String?, type: SearchContentType,
    recents: List<RecentItem>, favorites: List<FavoriteItem>): List<MediaItem> {
    if (profile.isNullOrBlank()) return emptyList()
    val kind = when (type) {
        SearchContentType.MOVIES -> FavoriteKind.MOVIE
        SearchContentType.SERIES -> FavoriteKind.SERIES
        SearchContentType.LIVE_TV -> FavoriteKind.CHANNEL
        else -> return emptyList()
    }
    return (recents.filter { it.profileKey == profile && it.kind == kind }.map { it.media } +
        favorites.filter { it.profileKey == profile && it.kind == kind && it.source == FavoriteSource.IPTV }.map { it.media })
        .filterNot { it.id.startsWith("tmdb-") }.distinctBy { it.id }
}
