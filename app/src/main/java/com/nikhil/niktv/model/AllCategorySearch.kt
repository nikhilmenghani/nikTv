package com.nikhil.niktv.model

import kotlinx.coroutines.*
import kotlinx.serialization.Serializable

@Serializable
data class CategorySearchCoverage(val hasMore: Boolean, val fingerprints: List<String> = emptyList())

internal data class AllCategorySearchResult(val page: PortalSearchPage, val failedCategories: Int,
    val coverage: Map<String, CategorySearchCoverage>)

internal fun requiresCategorySearch(portal: PortalType, type: SearchContentType, category: String,
    complete: Boolean) = category == "*" && !complete && (portal == PortalType.STALKER || type == SearchContentType.ALL)

/** A wildcard is only a hint on Stalker: every enabled category must still be searched. */
internal suspend fun searchAllCategoryPage(page: Int, categoryIds: List<String>,
    search: suspend (String) -> PortalSearchPage,
    progress: (Int, Int) -> Unit = { _, _ -> },
    publish: suspend (List<MediaItem>) -> Unit = {},
    completed: MutableMap<String, PortalSearchPage>? = null,
    previousCoverage: Map<String, CategorySearchCoverage> = emptyMap()): AllCategorySearchResult {
    suspend fun request(category: String) = try { Result.success(completed?.get(category) ?: search(category)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: SessionRecoveryRejectedException) { throw error }
        catch (error: Exception) { Result.failure(error) }
    val coverage = previousCoverage.toMutableMap()
    val items = linkedMapOf<String, MediaItem>()
    val rawIds = mutableSetOf<String>()
    var revisions = 0
    fun record(category: String, result: PortalSearchPage) {
        completed?.put(category, result)
        val history = SearchPageProgress(previousCoverage[category]?.fingerprints.orEmpty())
        val more = history.hasNext(result)
        coverage[category] = CategorySearchCoverage(more, if (more) history.snapshot() else emptyList())
        for (row in result.items) {
            if (items.retainSearchResult(row.id, row.withSearchCategory(category))) revisions++
        }
        rawIds += result.providerItemIds
    }
    val wildcard = if (previousCoverage["*"]?.hasMore != false) request("*") else null
    wildcard?.getOrNull()?.let { record("*", it) }
    // Some portals reject wildcard search entirely. Once a wildcard has produced
    // a real next page, a failed continuation must remain retryable.
    var failures = if (wildcard?.isFailure == true && previousCoverage["*"]?.hasMore == true) 1 else 0
    var successes = if (wildcard?.isSuccess == true) 1 else 0
    val categories = categoryIds.distinct().filter { it != "*" && previousCoverage[it]?.hasMore != false }
    if (items.isNotEmpty()) publish(items.values.toList())
    for ((index, batch) in categories.chunked(3).withIndex()) {
        currentCoroutineContext().ensureActive()
        progress(index * 3, categories.size)
        val pages = coroutineScope { batch.map { category -> async { request(category) } }.awaitAll() }
        val revisionBefore = revisions
        for ((categoryIndex, result) in pages.withIndex()) result.fold(onSuccess = { found ->
            record(batch[categoryIndex], found)
            successes++
        }, onFailure = { failures++ })
        if (revisions != revisionBefore) publish(items.values.toList())
    }
    if (successes == 0 && (categories.isNotEmpty() || wildcard != null))
        throw wildcard?.exceptionOrNull() ?: IllegalStateException("Provider unavailable")
    if (wildcard?.isFailure == true && previousCoverage["*"] == null) coverage["*"] = CategorySearchCoverage(false)
    val more = coverage["*"]?.hasMore == true || categories.any { coverage[it]?.hasMore == true }
    return AllCategorySearchResult(PortalSearchPage(items.values.toList(), page, more, providerItemIds = rawIds.toList()), failures, coverage)
}
