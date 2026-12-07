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
    @Test fun onlySixDistinctServersWithResultsTriggerAutoplay() {
        val links = (1..6).map { stream("server$it", if (it == 6) 1080 else 720) }
        val empty = (1..10).map { SourceServerStatus("bad$it", "Empty", ServerCheck.FAILED) }
        val found = links.map { SourceServerStatus(it.id, it.id, ServerCheck.FOUND, listOf(it)) }
        (1..5).forEach { count ->
            assertNull(automaticSourceCandidate(state(empty + found.take(count), links.take(count))))
        }
        assertEquals(links.last(), automaticSourceCandidate(state(empty + found, links)))
        assertNull(automaticSourceCandidate(state(listOf(found.first().copy(streams = links)), links)))
        assertNull(automaticSourceCandidate(state(found.take(5) + found.first(), links)))
    }
    @Test fun oneHdServerWaitsAndAnAggregateDoesNotCountTwice() {
        val hd = stream("hd", 1080)
        assertNull(automaticSourceCandidate(state(listOf(SourceServerStatus("hd", "HD", ServerCheck.FOUND, listOf(hd))), listOf(hd))))
        val rows = (1..5).map { SourceServerStatus("s$it", "Server $it", ServerCheck.FOUND, listOf(stream("s$it", 720))) }
            .let { it + SourceServerStatus("AUTO", "Aggregate", ServerCheck.FOUND, it.first().streams) }
        assertNull(automaticSourceCandidate(state(rows, rows.flatMap { it.streams })))
    }
}
