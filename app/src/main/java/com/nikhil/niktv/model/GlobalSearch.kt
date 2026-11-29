package com.nikhil.niktv.model

val globalSearchTypes = listOf(SearchContentType.SERIES, SearchContentType.MOVIES, SearchContentType.LIVE_TV)

/** Persist only a digest of the account/credentials/filter revision, never credentials themselves. */
internal fun searchCoverageFingerprint(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal fun SearchResultCache.freshCoverage(scope: String, now: Long = System.currentTimeMillis(),
    ttlMillis: Long = 5 * 60_000L): Boolean = coverageScope == scope && now - cachedAtMillis in 0 until ttlMillis

internal fun SearchResultCache.completeCoverage(scope: String, now: Long = System.currentTimeMillis(),
    ttlMillis: Long = 5 * 60_000L): Boolean = freshCoverage(scope, now, ttlMillis) && allCategoriesComplete && !hasMore

/** Legacy global rows without a visible media type cannot be opened or counted in a result tab. */
fun SearchResultCache.validItems(): List<MediaItem> =
    if (type == SearchContentType.ALL) items.mapIndexedNotNull { index, item ->
        (item.searchResultType ?: resultTypes.getOrNull(index))?.takeIf { it in globalSearchTypes }
            ?.let { item.copy(searchResultType = it) }
    } else items

data class SearchIndexCoverage(val items: Int, val scannedCategories: Int, val cachedAtMillis: Long)

fun MediaItem.searchIdentity(fallback: SearchContentType): String = "${searchResultType ?: fallback}:$id"

/** Reuse downloaded search rows without borrowing another query's page cursor. */
fun List<SearchResultCache>.cachedSearchItems(
    profileKey: String?, type: SearchContentType, categoryId: String
): List<MediaItem> = asSequence()
    .filter { it.profileKey == profileKey && it.type == type }
    .sortedByDescending { it.cachedAtMillis }
    .flatMap { cache ->
        cache.items.asSequence().filter { item ->
            categoryId == "*" || item.portalCategoryId == categoryId ||
                (item.portalCategoryId.isNullOrBlank() && cache.categoryId == categoryId)
        }
    }
    .distinctBy { it.id }
    .toList()

/** Provider IDs are only unique within a media type. Exact titles win within each group. */
fun List<MediaItem>.rankSearchResults(query: String, fallback: SearchContentType): List<MediaItem> =
    distinctBy { it.searchIdentity(fallback) }.sortedWith(
        compareByDescending<MediaItem> { it.title.normalizedSearchQuery() == query.normalizedSearchQuery() }
            .thenByDescending { it.title.titleKeywordScore(query) }
            .thenBy { it.title.lowercase() }
            .thenBy { it.searchIdentity(fallback) }
    )
