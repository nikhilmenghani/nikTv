package com.nikhil.niktv.model

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
data class SearchCursorCheckpoint(val type: SearchContentType, val category: String, val page: Int,
    val fingerprints: List<String> = emptyList(), val retry: Boolean = false, val discoveryOnly: Boolean = false)

@Serializable
data class GlobalSearchCheckpoint(val pending: List<SearchCursorCheckpoint>, val expanded: Set<SearchContentType>)

/** Session-local cursors. Never assume that three providers' media types share a page number. */
class GlobalSearchPager(private val exhaustiveCategories: Boolean = false, checkpoint: GlobalSearchCheckpoint? = null,
    initialItems: List<MediaItem> = emptyList(), blockedTabs: Set<String> = emptySet()) {
    private data class Cursor(val type: SearchContentType, val category: String, var page: Int = 1,
        val progress: SearchPageProgress = SearchPageProgress(),
        var retry: Boolean = false, val discoveryOnly: Boolean = false)
    private val pending = ArrayDeque<Cursor>().apply {
        if (checkpoint == null) globalSearchTypes.filterNot { it.title in blockedTabs }.forEach { add(Cursor(it, "*")) }
        else checkpoint.pending.filterNot { it.type.title in blockedTabs }.forEach { add(Cursor(it.type, it.category, it.page,
            progress = SearchPageProgress(it.fingerprints), retry = it.retry, discoveryOnly = it.discoveryOnly)) }
    }
    val hasMore: Boolean get() = pending.isNotEmpty()
    val failedPages: Int get() = pending.count { it.retry }
    val hasInitialPages: Boolean get() = pending.any { it.page == 1 && !it.retry }
    private val expanded = checkpoint?.expanded.orEmpty().toMutableSet()
    private val discoveredItems = linkedMapOf<String, MediaItem>().apply {
        for (item in initialItems) retainSearchResult(item.searchIdentity(SearchContentType.ALL), item)
    }
    val knownItems: List<MediaItem> get() = discoveredItems.values.toList()

    fun snapshot() = GlobalSearchCheckpoint(pending.map {
        SearchCursorCheckpoint(it.type, it.category, it.page, it.progress.snapshot(), it.retry, it.discoveryOnly)
    }, expanded.toSet())

    data class Batch(val items: List<MediaItem>, val failures: Int)

    /** At most three page requests per activation, plus category discovery for rejected wildcards. */
    suspend fun next(
        search: suspend (SearchContentType, String, Int) -> PortalSearchPage,
        onItems: suspend (List<MediaItem>) -> Unit = {},
        categories: suspend (SearchContentType) -> List<String>
    ): Batch {
        val items = mutableListOf<MediaItem>()
        var failures = 0
        repeat(minOf(3, pending.size)) {
            val cursor = pending.removeFirst()
            var discovered = emptyList<MediaItem>()
            var result: PortalSearchPage? = null
            if (!cursor.discoveryOnly) try {
                result = search(cursor.type, cursor.category, cursor.page)
            } catch (error: Exception) {
                if (error is CancellationException || error is SessionRecoveryRejectedException) { pending.addFirst(cursor); throw error }
                cursor.retry = true
                pending.addLast(cursor)
                failures++
            }
            result?.let { page ->
                discovered = page.items.mapNotNull { row ->
                    val item = row.withSearchCategory(cursor.category).copy(searchResultType = cursor.type)
                    item.takeIf { discoveredItems.retainSearchResult(it.searchIdentity(cursor.type), it) }
                }
                items += discovered
                if (cursor.progress.hasNext(page)) {
                    pending.addLast(cursor.copy(page = cursor.page + 1, retry = false))
                }
            }
            // Commit a successful wildcard before category discovery, which may itself fail.
            if (discovered.isNotEmpty()) onItems(discovered)
            if (cursor.type !in expanded && cursor.category == "*" && cursor.page == 1 &&
                (exhaustiveCategories || cursor.discoveryOnly || result?.items?.isEmpty() == true)) {
                try {
                    categories(cursor.type).filter { it != "*" }.distinct().forEach {
                        pending.addLast(Cursor(cursor.type, it))
                    }
                    expanded += cursor.type
                } catch (error: Exception) {
                    if (error is CancellationException || error is SessionRecoveryRejectedException) {
                        pending.addFirst(Cursor(cursor.type, "*", retry = true, discoveryOnly = true))
                        throw error
                    }
                    pending.addLast(Cursor(cursor.type, "*", retry = true, discoveryOnly = true))
                    failures++
                }
            }
        }
        return Batch(items, failures)
    }
}
