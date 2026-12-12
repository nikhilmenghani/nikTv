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
    } else if (categoryId == "*") items else items.map { it.withSearchCategory(categoryId) }

data class SearchIndexCoverage(val items: Int, val scannedCategories: Int, val cachedAtMillis: Long)

fun MediaItem.searchIdentity(fallback: SearchContentType): String = "${searchResultType ?: fallback}:$id"

/** A real category returned later is stronger evidence than an unattributed wildcard hit. */
internal fun MutableMap<String, MediaItem>.retainSearchResult(key: String, item: MediaItem): Boolean {
    val previous = get(key)
    if (previous != null && (previous.hasSearchCategory || !item.hasSearchCategory)) return false
    put(key, item)
    return true
}

internal fun Sequence<MediaItem>.distinctSearchResults(fallback: SearchContentType): List<MediaItem> {
    val unique = LinkedHashMap<String, MediaItem>()
    for (item in this) unique.retainSearchResult(item.searchIdentity(fallback), item)
    return unique.values.toList()
}

/** Reuse downloaded search rows without borrowing another query's page cursor. */
fun List<SearchResultCache>.cachedSearchItems(
    profileKey: String?, type: SearchContentType, categoryId: String, allow: (MediaItem) -> Boolean = { true }
): List<MediaItem> = asSequence()
    .filter { it.profileKey == profileKey && it.type == type }
    .sortedByDescending { it.cachedAtMillis }
    .flatMap { cache ->
        cache.items.asSequence().map { it.withSearchCategory(cache.categoryId) }
            .filter { (categoryId == "*" || it.portalCategoryId == categoryId) && allow(it) }
    }
    .distinctSearchResults(type)

/** Provider IDs are only unique within a media type. Exact titles win within each group. */
fun List<MediaItem>.rankSearchResults(query: String, fallback: SearchContentType): List<MediaItem> {
    data class Ranked(val item: MediaItem, val identity: String, val exact: Boolean, val score: Int, val title: String)
    val exactQuery = query.normalizedSearchQuery()
    val score = titleKeywordScorer(query)
    return asSequence().distinctSearchResults(fallback).map { item ->
        Ranked(item, item.searchIdentity(fallback), item.title.normalizedSearchQuery() == exactQuery,
            score(item.title), item.title.lowercase())
    }.sortedWith(compareByDescending<Ranked> { it.exact }.thenByDescending { it.score }
        .thenBy { it.title }.thenBy { it.identity }).map { it.item }
}
