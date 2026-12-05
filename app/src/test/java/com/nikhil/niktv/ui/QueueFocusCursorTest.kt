package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class QueueFocusCursorTest {
    @Test fun insertingOlderEpisodesRetainsTheSelectedIdentity() {
        val before = queueOccurrences((20..100).map(Int::toString))
        val cursor = QueueFocusCursor(before[20], 20)
        cursor.select(23, before)
        val after = queueOccurrences((1..100).map(Int::toString))
        assertEquals("43", after[cursor.index(after)].id)
        assertEquals(42, cursor.index(after))
    }

    @Test fun pinningDoesNotConfuseTheProviderOccurrenceWithItsPinnedCopy() {
        val before = queueOccurrences(listOf("a", "b", "c"))
        val cursor = QueueFocusCursor(before[1], 1)
        val after = queueOccurrences(listOf("b", "a", "b", "c"))
        assertEquals(2, cursor.index(after))
        cursor.select(0, after)
        assertEquals(0, cursor.index(after))
    }

    @Test fun footerTracksTheEndWhileDataIsAddedAndMissingSelectionHasABoundedFallback() {
        val initial = queueOccurrences(listOf("a", "b"))
        val cursor = QueueFocusCursor(initial[1], 1)
        cursor.select(2, initial)
        assertEquals(4, cursor.index(queueOccurrences(listOf("a", "b", "c", "d"))))
        cursor.select(1, initial)
        assertEquals(0, cursor.index(queueOccurrences(listOf("a"))))
        cursor.select(-1, initial)
        assertEquals(-1, cursor.index(initial))
    }

    @Test fun prefetchRunsBeforeEitherBoundaryAndIgnoresEmptyOrStaleViewports() {
        assertTrue(shouldPrefetchCatalogPage(100, 80, 91))
        assertFalse(shouldPrefetchCatalogPage(100, 20, 30))
        assertTrue(shouldPrefetchCatalogPage(100, 8, 18, towardsStart = true))
        assertFalse(shouldPrefetchCatalogPage(100, 25, 35, towardsStart = true))
        assertFalse(shouldPrefetchCatalogPage(0, null, null))
        assertFalse(shouldPrefetchCatalogPage(20, -1, 7))
        assertFalse(shouldPrefetchCatalogPage(20, 15, 25))
    }
}
