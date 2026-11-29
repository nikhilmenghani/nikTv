package com.nikhil.niktv

import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SearchCoverageOptimizationTest {
    private fun item(id: String) = MediaItem(id, "Old matching title", null, null)

    @Test fun allCoversEveryEnabledCategoryAndLatePagesAfterPersistingMoreThanFortyScopes() = runBlocking {
        val categories = (1..23).map { "enabled-$it" }
        val calls = mutableListOf<Triple<SearchContentType, String, Int>>()
        val found = mutableListOf<MediaItem>()
        var failOnce = true
        val search: suspend (SearchContentType, String, Int) -> PortalSearchPage = { type, category, page ->
            calls += Triple(type, category, page)
            if (type == SearchContentType.SERIES && category == "enabled-21" && failOnce) {
                failOnce = false; throw IOException("Transient fixture failure")
            }
            // The wildcard returns hits, but omits the exact title in the very last category/page.
            val visible = if (category == "*" || category == "enabled-23" && page == 3) listOf(item("$category/$page")) else emptyList()
            PortalSearchPage(visible, page, category == "enabled-23" && page < 3,
                providerItemIds = listOf("$category/raw-$page"))
        }
        var pager = GlobalSearchPager(exhaustiveCategories = true)
        var batches = 0
        while (pager.hasMore) {
            found += pager.next(search) { categories + categories.first() }.items
            // Simulate process death/reopening after every batch. No per-category result cache is required.
            val saved = Json.encodeToString(pager.snapshot())
            pager = GlobalSearchPager(true, Json.decodeFromString<GlobalSearchCheckpoint>(saved))
            assertTrue("Coverage must finish", ++batches < 50)
        }
        globalSearchTypes.forEach { type ->
            categories.forEach { category -> assertTrue(Triple(type, category, 1) in calls) }
            assertTrue(found.any { it.id == "enabled-23/3" && it.searchResultType == type })
        }
        assertFalse(calls.any { it.second == "disabled" })
        calls.groupingBy { it }.eachCount().forEach { (key, count) ->
            assertEquals(if (key == Triple(SearchContentType.SERIES, "enabled-21", 1)) 2 else 1, count)
        }
    }

    @Test fun cancelledCategoryDiscoveryPreservesSuccessfulWildcardAndItsLaterPages() = runBlocking {
        val first = GlobalSearchPager(true)
        val published = mutableListOf<MediaItem>()
        try {
            first.next(search = { _, _, page -> PortalSearchPage(listOf(item("wildcard")), page, true) },
                onItems = { published += it }, categories = { throw CancellationException("Closed") })
        } catch (_: CancellationException) { }
        assertEquals(listOf("wildcard"), published.map { it.id })
        val restored = GlobalSearchPager(true, first.snapshot())
        val calls = mutableListOf<Triple<SearchContentType, String, Int>>()
        while (restored.hasMore) restored.next(search = { type, category, page ->
            calls += Triple(type, category, page)
            PortalSearchPage(emptyList(), page, false)
        }) { listOf("hidden") }
        assertFalse(Triple(SearchContentType.SERIES, "*", 1) in calls)
        assertTrue(Triple(SearchContentType.SERIES, "*", 2) in calls)
        assertTrue(Triple(SearchContentType.SERIES, "hidden", 1) in calls)
    }

    @Test fun restoredRepeatedRawPageStillStopsWithoutLosingFilteredPagination() = runBlocking {
        var pager = GlobalSearchPager()
        pager.next(search = { _, _, page -> PortalSearchPage(emptyList(), page, true, listOf("raw")) }) { emptyList() }
        pager = GlobalSearchPager(checkpoint = pager.snapshot())
        pager.next(search = { _, _, page -> PortalSearchPage(emptyList(), page, true, listOf("raw")) }) { emptyList() }
        assertFalse(pager.hasMore)
    }

    @Test fun completedPagerKeepsItsResultsWhenIndividualQueryCachesAreEvicted() = runBlocking {
        val pager = GlobalSearchPager()
        pager.next(search = { type, _, page -> PortalSearchPage(listOf(item(type.name)), page, false) }) { emptyList() }
        assertFalse(pager.hasMore)
        assertEquals(3, pager.knownItems.size)
        val cache = SearchResultCache("fixture", SearchContentType.ALL, "Old", lastPage = 1, hasMore = false,
            items = pager.knownItems, resultTypes = pager.knownItems.map { it.searchResultType }, globalCheckpoint = pager.snapshot())
        val restoredCache = Json.decodeFromString<SearchResultCache>(Json.encodeToString(cache))
        val restored = GlobalSearchPager(checkpoint = restoredCache.globalCheckpoint, initialItems = restoredCache.validItems())
        restored.next(search = { _, _, _ -> error("Completed scopes must not refetch") }) { error("Already expanded") }
        assertEquals(globalSearchTypes.toSet(), restored.knownItems.map { it.searchResultType }.toSet())
    }

    @Test fun completeNegativeCoverageSkipsProviderButExpiresAndDoesNotCrossFilterRevisions() = runBlocking {
        val cache = SearchResultCache("portal", SearchContentType.ALL, "No matches", lastPage = 1,
            hasMore = false, items = emptyList(), cachedAtMillis = 1_000L, allCategoriesComplete = true, coverageScope = "revision-a")
        var requests = 0
        suspend fun search(scope: String, time: Long, force: Boolean = false) {
            cacheFirstSearch(forceProvider = force, cached = { emptyList<String>() }, publish = {},
                complete = cache.completeCoverage(scope, time), provider = { requests++ })
        }
        search("revision-a", 1_001L)
        assertEquals(0, requests)
        search("revision-a", 301_000L)
        search("revision-b", 1_001L)
        search("revision-a", 1_001L, force = true)
        assertEquals(3, requests)
        assertFalse(cache.copy(hasMore = true).completeCoverage("revision-a", 1_001L))
        assertFalse(cache.copy(coverageScope = null).completeCoverage("revision-a", 1_001L))
        assertFalse(cache.completeCoverage("revision-a", 999L))
    }
}
