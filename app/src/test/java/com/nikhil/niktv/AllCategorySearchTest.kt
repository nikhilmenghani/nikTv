package com.nikhil.niktv

import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class AllCategorySearchTest {
    @Test fun pagingAndRestoringVisitsOnlyCategoriesWithUnfinishedPages() = runBlocking {
        val categories = (1..20).map { "short-$it" } + "long"
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Int>>()
        var coverage = emptyMap<String, CategorySearchCoverage>()
        val ids = mutableSetOf<String>()
        for (number in 1..5) {
            val result = searchAllCategoryPage(number, categories, search = { category ->
                requests.add(category to number)
                PortalSearchPage(listOf(item("$category-$number")), number, category == "long" && number < 5)
            }, previousCoverage = coverage)
            assertEquals(number < 5, result.page.hasMore)
            ids += result.page.items.map { it.id }
            val cached = SearchResultCache("profile", SearchContentType.MOVIES, "film", "*",
                number, result.page.hasMore, result.page.items, categoryCoverage = result.coverage)
            coverage = Json.decodeFromString<SearchResultCache>(Json.encodeToString(cached)).categoryCoverage
        }
        assertEquals(26, requests.size)
        assertEquals(categories.toSet() + "*", requests.filter { it.second == 1 }.map { it.first }.toSet())
        assertTrue(requests.filter { it.second > 1 }.all { it.first == "long" })
        assertEquals(26, ids.size)
    }

    @Test fun aRepeatingCategoryStopsWhileASecondCategoryStillMakesProgress() = runBlocking {
        var coverage = emptyMap<String, CategorySearchCoverage>()
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Int>>()
        for (number in 1..3) {
            val result = searchAllCategoryPage(number, listOf("repeated", "filtered"), search = { category ->
                requests.add(category to number)
                when (category) {
                    "*" -> page()
                    "repeated" -> PortalSearchPage(listOf(item("same")), number, true)
                    else -> PortalSearchPage(if (number == 3) listOf(item("late match")) else emptyList(),
                        number, number < 3, providerItemIds = listOf("raw-$number"))
                }
            }, previousCoverage = coverage)
            coverage = result.coverage
            assertEquals(number < 3, result.page.hasMore)
            if (number == 3) assertEquals(listOf("late match"), result.page.items.map { it.id })
        }
        assertEquals(2, requests.count { it.first == "repeated" })
        assertEquals(3, requests.count { it.first == "filtered" })
    }

    @Test fun retryVisitsOnlyUnfinishedCategoriesAndRetainsAllEarlierMatches() = runBlocking {
        val completed = mutableMapOf<String, PortalSearchPage>()
        val calls = mutableListOf<String>()
        var fail = true
        val search: suspend (String) -> PortalSearchPage = {
            calls += it
            if (it == "broken" && fail) throw IOException("Temporary failure")
            page(item(it))
        }
        val first = searchAllCategoryPage(1, listOf("good", "broken"), search, completed = completed)
        assertEquals(1, first.failedCategories)
        calls.clear(); fail = false
        val retry = searchAllCategoryPage(1, listOf("good", "broken"), search, completed = completed)
        assertEquals(listOf("broken"), calls)
        assertEquals(setOf("*", "good", "broken"), retry.page.items.map { it.id }.toSet())
        assertEquals(0, retry.failedCategories)
    }
    private fun item(id: String, title: String = id) = MediaItem(id, title, null, null)
    private fun page(vararg items: MediaItem, more: Boolean = false) = PortalSearchPage(items.toList(), 1, more)

    @Test fun wildcardFailureStillFindsFriendsInEnglishSeries() = runBlocking {
        val found = item("friends-1994", "Friends (1994)")
        val visited = mutableListOf<String>()
        val result = searchAllCategoryPage(1, listOf("documentaries", "english-series"), search = {
            visited += it
            if (it == "*") throw IOException("Wildcard unsupported")
            if (it == "english-series") page(found) else page(item("other", "Other Friends"))
        })
        assertTrue("English category must be searched after wildcard failure", "english-series" in visited)
        assertTrue(found.copy(portalCategoryId = "english-series") in result.page.items)
        assertEquals(0, result.failedCategories)
    }

    @Test fun partialWildcardAndMoreThan24MatchesDoNotStopLaterCategoriesOrExactTitle() = runBlocking {
        val friends = item("original", "Friends (1994)")
        val categories = (1..8).map { "category-$it" }
        val visited = mutableListOf<String>()
        val result = searchAllCategoryPage(1, categories, search = { category ->
            visited += category
            when (category) {
                "*" -> page(item("wildcard", "Your Friends & Neighbors"))
                "category-1" -> page(item("exact", "friends"))
                "category-8" -> page(friends)
                else -> PortalSearchPage((1..6).map { item("$category-$it", "Other Friends $it") }, 1, false)
            }
        })
        assertTrue(result.page.items.size > 24)
        assertTrue(friends.copy(portalCategoryId = "category-8") in result.page.items)
        assertTrue(categories.all { it in visited })
        assertEquals("Exact title should rank first", "exact", result.page.items.rankSearchResults("friends", SearchContentType.SERIES).first().id)
    }

    @Test fun categoryFailurePreservesOtherResultsAndSignalsIncompleteCoverage() = runBlocking {
        val result = searchAllCategoryPage(1, listOf("broken", "english"), search = {
            if (it == "broken") throw IOException("Unavailable category")
            if (it == "english") page(item("friends")) else page()
        })
        assertEquals(listOf("friends"), result.page.items.map { it.id })
        assertEquals(1, result.failedCategories)
    }

    @Test fun pageContinuationAndDeduplicationArePreserved() = runBlocking {
        val result = searchAllCategoryPage(2, listOf("english", "english", "*"), search = {
            page(item("friends"), more = it == "english")
        })
        assertEquals(2, result.page.page)
        assertTrue(result.page.hasMore)
        assertEquals(1, result.page.items.size)
        assertEquals("english", result.page.items.single().portalCategoryId)
    }

    @Test fun cancelledSearchDoesNotContinueThroughOtherCategories() = runBlocking {
        val visited = mutableListOf<String>()
        try {
            searchAllCategoryPage(1, listOf("english"), search = {
                visited += it; throw CancellationException("Query changed")
            })
            fail("Cancellation must escape")
        } catch (_: CancellationException) { assertEquals(listOf("*"), visited) }
    }

    @Test fun providerRequestsStayWithinThreeConcurrentCategories() = runBlocking {
        val active = AtomicInteger(); val peak = AtomicInteger()
        searchAllCategoryPage(1, (1..10).map(Int::toString), search = {
            val count = active.incrementAndGet(); peak.updateAndGet { maxOf(it, count) }
            delay(5); active.decrementAndGet(); page()
        })
        assertEquals(3, peak.get())
    }

    @Test fun incompleteCachedStalkerMatchesStillRequireCategorySearchButXtreamDoesNot() {
        assertTrue(requiresCategorySearch(PortalType.STALKER, SearchContentType.SERIES, "*", false))
        assertFalse(requiresCategorySearch(PortalType.STALKER, SearchContentType.SERIES, "*", true))
        assertFalse(requiresCategorySearch(PortalType.STALKER, SearchContentType.SERIES, "english", false))
        assertFalse(requiresCategorySearch(PortalType.XTREAM, SearchContentType.SERIES, "*", false))
        assertTrue(requiresCategorySearch(PortalType.STALKER, SearchContentType.ALL, "*", false))
        assertTrue(requiresCategorySearch(PortalType.XTREAM, SearchContentType.ALL, "*", false))
        assertFalse(requiresCategorySearch(PortalType.XTREAM, SearchContentType.ALL, "*", true))
    }

    @Test fun totalProviderFailureIsNotReportedAsAnEmptySuccessfulSearch() = runBlocking {
        try {
            searchAllCategoryPage(1, listOf("english"), search = { throw IOException("Offline") })
            fail("Expected failure")
        } catch (_: IOException) { }
    }
}
