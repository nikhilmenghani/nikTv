package com.nikhil.niktv.data

import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PortalCatalogPage
import com.nikhil.niktv.model.currentLiveProgramme
import com.nikhil.niktv.model.isMissingLiveProgrammeTitle

/** The provider owns channel membership, ordering and metadata. Only a separately
 * fetched, still useful guide may survive a fresh listing of the same channel. */
internal fun List<MediaItem>.retainChannelGuides(previous: List<MediaItem>, now: Long): List<MediaItem> {
    if (previous.isEmpty()) return this
    val byId = previous.associateBy { it.id }
    return map { fresh ->
        val old = byId[fresh.id] ?: return@map fresh
        if (old === fresh || old.epgChannelId != fresh.epgChannelId) return@map fresh
        val current = old.currentLiveProgramme(now)
        val hasSchedule = old.liveSchedule.size > fresh.liveSchedule.size && old.liveSchedule.any {
            !isMissingLiveProgrammeTitle(it.title) && (it.endTimeMillis ?: 0L) > now
        }
        when {
            hasSchedule -> fresh.copy(liveProgramme = current ?: fresh.liveProgramme, liveSchedule = old.liveSchedule)
            current != null && fresh.currentLiveProgramme(now) == null -> fresh.copy(liveProgramme = current)
            else -> fresh
        }
    }
}

/** Manual refresh replaces the loaded window; background refresh keeps later pages. */
internal fun refreshedCategoryWindow(
    cachedItems: List<MediaItem>,
    cachedPage: Int,
    cachedHasMore: Boolean?,
    fresh: PortalCatalogPage,
    userRequested: Boolean
): PortalCatalogPage {
    if (userRequested || cachedPage <= fresh.page) return fresh
    return fresh.copy(
        items = (fresh.items + cachedItems).distinctBy { it.id },
        page = cachedPage,
        hasMore = fresh.totalPages?.let { cachedPage < it } ?: (cachedHasMore ?: fresh.hasMore)
    )
}
