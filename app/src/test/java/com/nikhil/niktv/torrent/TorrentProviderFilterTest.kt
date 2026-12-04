package com.nikhil.niktv.torrent

import org.junit.Assert.*
import org.junit.Test

class TorrentProviderFilterTest {
    private fun source(hash: Char, provider: String) = TorrentSource(hash.toString().repeat(40), "Result $hash",
        "magnet:?xt=urn:btih:${hash.toString().repeat(40)}", null, 1000, 5, null, provider)

    @Test fun filtersMergedProviderLabelsExactlyAndKeepsOriginalSources() {
        val shared = source('a', "Bitsearch · The Pirate Bay")
        val leetx = source('b', "1337x")
        val snapshot = TorrentSearchSnapshot(listOf(shared, leetx))
        assertEquals(listOf(shared, leetx), snapshot.filteredByProvider(null))
        assertEquals(listOf(shared), snapshot.filteredByProvider("The Pirate Bay"))
        assertEquals(listOf(shared), snapshot.filteredByProvider("Bitsearch"))
        assertEquals(listOf(leetx), snapshot.filteredByProvider("1337x"))
        assertTrue(snapshot.filteredByProvider("Pirate").isEmpty())
        assertEquals(2, snapshot.results.size)
    }

    @Test fun zeroResultAndFailedProvidersRemainSelectableAfterSearchFinishes() {
        val snapshot = TorrentSearchSnapshot(listOf(source('a', "Bitsearch")),
            errors = mapOf("1337x" to "Blocked (HTTP 403)"),
            searchedProviders = setOf("Bitsearch", "1337x", "Torrents.csv"))
        assertEquals(listOf("Bitsearch", "Torrents.csv", "1337x"), snapshot.providerChoices())
        assertTrue(snapshot.filteredByProvider("1337x").isEmpty())
        assertEquals("Blocked (HTTP 403)", snapshot.providerStatus("1337x"))
        assertEquals("No matching results returned.", snapshot.providerStatus("Torrents.csv"))
        assertEquals("1 matching results", snapshot.providerStatus("Bitsearch"))
    }

    @Test fun pendingProgressSurvivesAnEmptyFilteredList() {
        val snapshot = TorrentSearchSnapshot(listOf(source('a', "Bitsearch")), pending = setOf("1337x"))
        assertTrue(snapshot.providerChoices().contains("1337x"))
        assertEquals("Searching…", snapshot.providerStatus("1337x"))
        assertFalse(snapshot.finished)
        assertTrue(snapshot.filteredByProvider("1337x").isEmpty())
    }

    @Test fun legacySnapshotsDeriveProvidersFromMergedResultsAndErrors() {
        val snapshot = TorrentSearchSnapshot(listOf(source('a', "Bitsearch · The Pirate Bay")), errors = mapOf("1337x" to "Blocked"))
        assertEquals(listOf("The Pirate Bay", "Bitsearch", "1337x"), snapshot.providerChoices())
    }
}
