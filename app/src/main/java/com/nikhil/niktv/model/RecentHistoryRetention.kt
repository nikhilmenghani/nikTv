package com.nikhil.niktv.model

/** Live channel surfing must never evict the movie/series Continue Watching history. */
internal fun retainRecentHistory(items: List<RecentItem>, limit: Int = 100): List<RecentItem> {
    var channels = 0
    var media = 0
    return items.distinctBy { it.key }.filter {
        if (it.kind == FavoriteKind.CHANNEL) ++channels <= limit else ++media <= limit
    }
}
