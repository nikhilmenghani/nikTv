package com.nikhil.niktv.data

import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Test

class XtreamCatalogPageTest {
    private fun item(index: Int) = MediaItem(index.toString(), "Channel $index", null, null)

    @Test fun traversingTwentyThousandChannelsReadsEachOnlyOnce() {
        // Count indexed accesses rather than timing the JVM or relying on a particular machine.
        var reads = 0
        val catalog = object : AbstractList<MediaItem>() {
            override val size = 20_000
            override fun get(index: Int): MediaItem {
                reads++
                return item(index)
            }
        }
        var seen = 0
        var page = 1
        do {
            val result = xtreamCatalogPage(catalog, page++, 14)
            assertEquals(1_429, result.totalPages)
            assertEquals(20_000, result.totalItems)
            result.items.forEach { assertEquals((seen++).toString(), it.id) }
            assertEquals(seen, reads)
            assertEquals(seen < catalog.size, result.hasMore)
        } while (result.hasMore)
        assertEquals(catalog.size, seen)
    }

    @Test fun exactFinalPageEmptyAndOutOfRange() {
        val catalog = List(28, ::item)
        assertTrue(xtreamCatalogPage(catalog, 0, 14).hasMore)
        assertFalse(xtreamCatalogPage(catalog, 2, 14).hasMore)
        assertEquals(2, xtreamCatalogPage(catalog, 2, 14).totalPages)
        assertTrue(xtreamCatalogPage(catalog, Int.MAX_VALUE, 14).items.isEmpty())
        assertFalse(xtreamCatalogPage(emptyList(), 1, 14).hasMore)
        assertSame(catalog, xtreamCatalogPage(catalog, 1, null).items)
    }
}
