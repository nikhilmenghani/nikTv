package com.nikhil.niktv.ui
import com.nikhil.niktv.data.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
class SuccessfulSourcePolicyTest {
    private fun stream(id: String, height: Int) = AlternateStream(id, "${height}p", "https://fixture.invalid/$id", height = height)
    private fun state(checks: List<SourceServerStatus>, streams: List<AlternateStream>) = AlternateSourcePickerState(
        AlternateSourceRequest(MediaItem("movie", "Movie", null, null), CatalogType.MOVIES), AlternateSourceTarget("Movie", false), "fixture",
        streams = streams, serverChecks = checks, automaticPlay = true)
    @Test fun onlyThreeServersWithResultsTriggerLowerQuality() {
        val links = (1..3).map { stream("server$it", 720) }
        val empty = (1..10).map { SourceServerStatus("bad$it", "Empty", ServerCheck.FAILED) }
        val found = links.map { SourceServerStatus(it.id, it.id, ServerCheck.FOUND, listOf(it)) }
        assertNull(automaticSourceCandidate(state(empty + found.take(2), links.take(2))))
        assertEquals(links.first(), automaticSourceCandidate(state(empty + found, links)))
        assertNull(automaticSourceCandidate(state(listOf(found.first().copy(streams = links)), links)))
    }
    @Test fun oneHdServerStartsImmediatelyAndAnAggregateDoesNotCountTwice() {
        val hd = stream("hd", 1080)
        assertEquals(hd, automaticSourceCandidate(state(emptyList(), listOf(hd))))
        val low = stream("low", 480)
        val rows = listOf(SourceServerStatus("one", "One", ServerCheck.FOUND, listOf(low)),
            SourceServerStatus("AUTO", "Aggregate", ServerCheck.FOUND, listOf(low)),
            SourceServerStatus("two", "Two", ServerCheck.FOUND, listOf(stream("two", 720))))
        assertNull(automaticSourceCandidate(state(rows, rows.flatMap { it.streams })))
    }
}
