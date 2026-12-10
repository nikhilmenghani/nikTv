package com.nikhil.niktv.discovery

import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.Category
import org.junit.Assert.*
import org.junit.Test

class DiscoveryProviderWindowTest {
    private val movies = CatalogType.MOVIES
    private val selected = (0..19).map { Category("$it", "Category $it", movies) }

    @Test fun publicRowsAfterTheLastCategoryKeepItsDemandWindow() {
        val window = DiscoveryProviderWindow()
        val categories = mapOf(movies to selected)
        val last = window.selections(categories, "provider:MOVIES:19")
        assertEquals(listOf("18", "19"), last.getValue(movies).map { it.id })
        for (row in listOf("genres", "watch-providers", "unknown-public-row", null))
            assertEquals("A public anchor must not reset provider demand to the first six rows", last,
                window.selections(categories, row))
        assertEquals(20, categories.getValue(movies).size)
    }

    @Test fun eachCatalogTypeRetainsItsOwnValidAnchor() {
        val series = CatalogType.SERIES
        val categories = mapOf(movies to selected, series to selected.map { it.copy(type = series) })
        val window = DiscoveryProviderWindow()
        window.selections(categories, "provider:MOVIES:19")
        val next = window.selections(categories, "provider:SERIES:12")
        assertEquals(listOf("18", "19"), next.getValue(movies).map { it.id })
        assertEquals((11..16).map(Int::toString), next.getValue(series).map { it.id })
    }

    @Test fun removedSelectionsCannotRetainAnUnreachableAnchor() {
        val window = DiscoveryProviderWindow()
        window.selections(mapOf(movies to selected), "provider:MOVIES:19")
        val enabled = selected.take(10)
        val rows = window.selections(mapOf(movies to enabled), "watch-providers").getValue(movies)
        assertEquals((0..5).map(Int::toString), rows.map { it.id })
        assertTrue(rows.all { it in enabled })
    }
}
