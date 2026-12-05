package com.nikhil.niktv.discovery

import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class TmdbCollectionPagerTest {
    private fun card(id: Int) = DiscoveryCard(id, false, "Film $id", date = "2020-01-01")
    @Test fun appendKeepsOptionsAndDeduplicatesWithoutRefetchingEarlierPages() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val requests = mutableListOf<Pair<TmdbBrowseOptions, Int>>()
        try {
            val model = TmdbCollectionPager(scope) { options, page, _, _ ->
                requests += options to page
                WatchProviderPage(listOf(card(page), card(page + 1)), page, 3)
            }
            val options = TmdbBrowseOptions(sort = TmdbBrowseSort.NEWEST, minimumRating = 7)
            model.configure(options); model.load(true); model.load(true); model.load(true)
            assertEquals(listOf(1, 2, 3), requests.map { it.second })
            assertTrue(requests.all { it.first == options })
            assertEquals(listOf(1, 2, 3, 4), model.state.value.cards.map { it.id })
            assertFalse(model.state.value.more)
        } finally { scope.cancel() }
    }
    @Test fun changingFiltersRejectsLateUncancellableResponses() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val old = CompletableDeferred<WatchProviderPage>()
        try {
            val model = TmdbCollectionPager(scope) { options, _, _, _ ->
                if (!options.active) withContext(NonCancellable) { old.await() }
                else WatchProviderPage(listOf(card(20)), 1, 1)
            }
            model.load(); assertTrue(model.state.value.loading)
            model.configure(TmdbBrowseOptions(minimumRating = 8))
            old.complete(WatchProviderPage(listOf(card(1)), 1, 20)); yield()
            assertEquals(listOf(20), model.state.value.cards.map { it.id })
            assertEquals(8, model.options.value.minimumRating)
        } finally { old.complete(WatchProviderPage(emptyList(), 1, 1)); scope.cancel() }
    }
    @Test fun emptyMatchingPageCanContinueAndDuplicateRequestsAreBlocked() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gate = CompletableDeferred<WatchProviderPage>(); var calls = 0
        try {
            val model = TmdbCollectionPager(scope) { _, page, _, _ -> calls++
                if (page == 1) gate.await() else WatchProviderPage(listOf(card(2)), page, 2) }
            model.load(); model.load(); model.load(true)
            assertEquals(1, calls)
            gate.complete(WatchProviderPage(emptyList(), 1, 2))
            assertTrue(model.state.value.more)
            model.load(true)
            assertEquals(listOf(2), model.state.value.cards.map { it.id })
            assertEquals(2, calls)
        } finally { gate.complete(WatchProviderPage(emptyList(), 1, 1)); scope.cancel() }
    }
    @Test fun retryAfterStaleCacheRetriesTheFailedPageAndReplacesItsCachedCards() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val requests = mutableListOf<Int>(); var fail = true
        try {
            val model = TmdbCollectionPager(scope) { _, page, _, stale ->
                requests += page
                if (page == 2 && fail) {
                    stale(WatchProviderPage(listOf(card(2).copy(title = "Stale")), 2, 2))
                    throw java.io.IOException("Fixture failure")
                }
                WatchProviderPage(listOf(card(page)), page, 2)
            }
            model.load(); model.load(true)
            assertNotNull(model.state.value.error)
            fail = false; model.load(true)
            assertEquals(listOf(1, 2, 2), requests)
            assertEquals(listOf("Film 1", "Film 2"), model.state.value.cards.map { it.title })
            assertNull(model.state.value.error)
        } finally { scope.cancel() }
    }
}
