package com.nikhil.niktv.model

/** Follow raw provider pages even when every row was filtered out of the visible results. */
internal class SearchPageProgress(fingerprints: List<String> = emptyList()) {
    private val pages = fingerprints.toMutableSet()
    fun snapshot(): List<String> = pages.toList()
    fun hasNext(page: PortalSearchPage): Boolean = page.providerItemIds.toSet().let { ids ->
        val fresh = ids.isNotEmpty() && pages.add(searchCoverageFingerprint(ids.sorted().joinToString("") { "${it.length}:$it" }))
        page.hasMore && fresh
    }
}
