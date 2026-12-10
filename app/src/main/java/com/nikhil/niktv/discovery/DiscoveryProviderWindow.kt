package com.nikhil.niktv.discovery

import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.Category

/** Keep adjacent provider demand alive when a public row crosses the viewport anchor. */
internal class DiscoveryProviderWindow {
    private val anchors = mutableMapOf<CatalogType, String>()

    fun selections(categories: Map<CatalogType, List<Category>>, nearbyRow: String?): Map<CatalogType, List<Category>> =
        categories.mapValues { (type, values) ->
            val candidate = nearbyRow?.takeIf { it.startsWith("provider:${type.name}:") }
                ?.removePrefix("provider:${type.name}:")
            val anchor = candidate?.takeIf { id -> values.any { it.id == id } }
                ?: anchors[type]?.takeIf { id -> values.any { it.id == id } }
            if (anchor == null) anchors.remove(type) else anchors[type] = anchor
            discoveryRecycledProviderScope(values, anchor)
        }
}
