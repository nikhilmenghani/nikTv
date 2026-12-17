package com.nikhil.niktv.discovery

import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.NikTvState
import com.nikhil.niktv.ui.XtreamContentGate

internal fun ProviderDiscoveryState.withContentPolicy(app: NikTvState): ProviderDiscoveryState {
    val gate = XtreamContentGate(app.copy(contentPolicyCategories = app.contentPolicyCategories + categories))
    if (!gate.active) return this
    // The gate already indexes this provider's categories by type and ID.
    return copy(
        categories = categories.mapValues { (_, rows) -> rows.filter(gate::allowsCategory) },
        items = items.mapValues { (type, rows) -> rows.filter { gate.allows(it, type) } },
        pages = pages.mapValues { (type, pages) -> pages.mapValues { (_, page) ->
            page.copy(items = page.items.filter { gate.allows(it, type) })
        } })
}

/** Public suggestions obey the same profile choices; provider variants remain separately checked. */
internal fun DiscoveryState.withContentPolicy(app: NikTvState): DiscoveryState {
    val gate = XtreamContentGate(app)
    if (!gate.active) return this
    fun allowed(card: DiscoveryCard): Boolean {
        val type = if (card.series) CatalogType.SERIES else CatalogType.MOVIES
        val matches = (if (card.series) app.modernTmdbSeriesMatches else app.modernTmdbMovieMatches)[card.id].orEmpty()
        if (matches.any { gate.allows(it, type) }) return true
        return gate.allows(card.media.copy(contentLanguage = card.originalLanguage, contentGenres = card.genres), type,
            if (card.series) "Series" else "Movies")
    }
    val visibleHeroes = heroes.filter(::allowed)
    val selectedKey = hero?.key
    return copy(sections = sections.filterNot { (if (it.series) "Series" else "Movies") in app.blockedTabs },
        feeds = feeds.mapValues { it.value.filter(::allowed) }, related = related.filter(::allowed),
        collection = collection.filter(::allowed), heroes = visibleHeroes,
        heroIndex = visibleHeroes.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0),
        heroPresentation = heroPresentation?.takeIf(::allowed), focusedPresentation = focusedPresentation?.takeIf(::allowed))
}
