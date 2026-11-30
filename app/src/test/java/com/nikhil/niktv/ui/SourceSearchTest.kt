package com.nikhil.niktv.ui
import com.nikhil.niktv.data.AlternateStream
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
class SourceSearchTest {
    private fun stream(id: String) = AlternateStream(id, id, "https://fixture.invalid/$id.m3u8")
    private val servers = (1..8).map { SourceServerStatus("$it", "Server $it") }
    @Test fun boundedScanReportsFailuresAndCollectsEverySuccessfulServer() = runTest {
        var active = 0; var maximum = 0
        val states = mutableMapOf<String, ServerCheck>()
        val links = scanSourceServers(servers, emptyList(), false, { id ->
            active++; maximum = maxOf(maximum, active); delay(100); active--
            if (id == "2") error("Unavailable") else listOf(stream(id))
        }, { id, status, _ -> states[id] = status })
        assertEquals(3, maximum); assertEquals(7, links.size)
        assertEquals(ServerCheck.FAILED, states["2"])
        assertEquals(7, states.values.count { it == ServerCheck.FOUND })
    }
    @Test fun preferredSuccessSkipsFallbackAndMissingEpisodeStartsFallback() = runTest {
        val calls = mutableListOf<String>()
        scanSourceServers(servers, listOf("8"), true, { calls += it; listOf(stream(it)) }, { _, _, _ -> })
        assertEquals(listOf("8"), calls)
        calls.clear()
        val result = scanSourceServers(servers, listOf("8"), true, { calls += it; if (it == "8") emptyList() else listOf(stream(it)) }, { _, _, _ -> })
        assertEquals("8", calls.first()); assertEquals(4, calls.size); assertEquals(3, result.size)
    }
    @Test fun cancellationNeverBecomesServerFailure() = runTest {
        val statuses = mutableListOf<ServerCheck>()
        val job = launch { scanSourceServers(servers, emptyList(), false, { awaitCancellation() }, { _, status, _ -> statuses += status }) }
        yield(); job.cancelAndJoin()
        assertFalse(ServerCheck.FAILED in statuses)
    }
    @Test fun automaticSearchStartsBothPipelinesAndKeepsFlixQuestWhenNativeFails() = runTest {
        var nativeStarted = false
        var flixStarted = false
        val links = automaticSourceResults({ nativeStarted = true; delay(100); error("Unavailable") }, {
            flixStarted = true; delay(100); listOf(stream("flixquest:cinejoy:auto"))
        })
        assertTrue(nativeStarted && flixStarted)
        assertEquals("flixquest:cinejoy:auto", links.single().id)
    }
    @Test fun automaticSearchKeepsNativeWhenFlixQuestFails() = runTest {
        val links = automaticSourceResults({ listOf(stream("native")) }, { error("Unavailable") })
        assertEquals("native", links.single().id)
    }
    @Test fun serverTilesAttachOnlyTheirOwnSelectableResolutions() {
        val first = stream("flixquest:movy:720").copy(height = 720)
        val second = stream("flixquest:cinejoy:1080").copy(height = 1080)
        val stale = stream("stale")
        val tiles = sourceServerTiles(listOf(
            SourceServerStatus("flixquest:movy", "Zeila", ServerCheck.FOUND, listOf(first, stale)),
            SourceServerStatus("flixquest:cinejoy", "Abyssinia", ServerCheck.FOUND, listOf(second))
        ), listOf(first, second))
        assertEquals(listOf(first), tiles[0].streams)
        assertEquals(listOf(second), tiles[1].streams)
    }
    @Test fun reopenedCachedLinksStillAppearOnServerTiles() {
        val link = stream("flixquest:movy:720").copy(height = 720)
        val tiles = sourceServerTiles(emptyList(), listOf(link), listOf(com.nikhil.niktv.data.FlixQuestProvider("movy", "Zeila")))
        assertEquals(1, tiles.size)
        assertEquals(ServerCheck.FOUND, tiles.single().state)
        assertEquals(listOf(link), tiles.single().streams)
    }
    @Test fun completedResultsGroupFailuresAndSortHighestQualityFirst() {
        val auto = stream("auto")
        val low = stream("low").copy(height = 720)
        val high = stream("high").copy(height = 2160)
        val ordinary = SourceServerStatus("ordinary", "Ordinary", ServerCheck.FOUND, listOf(auto, low))
        val best = SourceServerStatus("best", "Best", ServerCheck.FOUND, listOf(low, high, auto))
        val failed = SourceServerStatus("failed", "Failed", ServerCheck.FAILED)
        val pending = SourceServerStatus("pending", "Pending")
        val result = sourceServerSections(listOf(failed, ordinary, pending, best), false)
        assertEquals(listOf("best", "ordinary"), result.available.map { it.id })
        assertEquals(listOf("high", "low", "auto"), result.available.first().streams.map { it.id })
        assertEquals(listOf(failed), result.unavailable)
        assertEquals(listOf(pending), result.pending)
    }
    @Test fun scanningKeepsCardOrderAndEqualHeightMirrorsRemainStable() {
        val a = stream("mirror-b").copy(height = 720)
        val b = stream("mirror-a").copy(height = 720)
        val first = SourceServerStatus("first", "First", ServerCheck.FOUND, listOf(a, b))
        val better = SourceServerStatus("better", "Better", ServerCheck.FOUND, listOf(stream("4k").copy(height = 2160)))
        val result = sourceServerSections(listOf(first, better), true)
        assertEquals(listOf("first", "better"), result.available.map { it.id })
        assertEquals(listOf(a, b), result.available.first().streams)
    }
}
