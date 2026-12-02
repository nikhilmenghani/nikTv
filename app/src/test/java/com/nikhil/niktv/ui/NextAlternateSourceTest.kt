package com.nikhil.niktv.ui

import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.AlternatePlaybackSource
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class NextAlternateSourceTest {
    private val target = AlternateSourceTarget("Series", true, season = 1, episode = 2)
    private val active = AlternateStream("flixquest:chosen:1080", "1080p · FlixQuest", "https://fixture.invalid/one", height = 1080)
    private val source = AlternatePlaybackSource(target.copy(episode = 1), listOf(active), active.id, "fixture")

    @Test fun activeServerSuccessDoesNotScanOtherServers() = runBlocking {
        val calls = mutableListOf<AlternateSourceTarget>()
        val links = resolveNextAlternateSources(source, target, { error("Must not fetch catalogue") },
            lookup = { calls += it; listOf(active.copy(url = "https://fixture.invalid/two")) }, status = {})
        assertEquals(1, calls.size)
        assertEquals("chosen", calls.single().flixQuestProviderId)
        assertEquals(2, calls.single().episode)
        assertEquals(1, links.size)
    }

    @Test fun missingEpisodeChecksOtherServersAndKeepsEpisodeCoordinates() = runBlocking {
        val calls = mutableListOf<AlternateSourceTarget>()
        val other = active.copy(id = "flixquest:other:720", height = 720)
        val links = resolveNextAlternateSources(source, target,
            catalog = { listOf(FlixQuestProvider("chosen", "Chosen"), FlixQuestProvider("other", "Other")) },
            lookup = { calls += it; if (it.flixQuestProviderId == "other") listOf(other) else emptyList() }, status = {})
        assertEquals(listOf("chosen", "other"), calls.map { it.flixQuestProviderId })
        assertTrue(calls.all { it.season == 1 && it.episode == 2 })
        assertEquals(listOf(other), links)
    }

    @Test fun cancellationDoesNotTriggerFallbackRequests() = runBlocking {
        var catalogueCalls = 0
        try {
            resolveNextAlternateSources(source, target, { catalogueCalls++; emptyList() },
                lookup = { throw CancellationException("Cancelled") }, status = {})
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
        assertEquals(0, catalogueCalls)
    }
}
