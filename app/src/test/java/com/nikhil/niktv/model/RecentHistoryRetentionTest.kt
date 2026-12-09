package com.nikhil.niktv.model

import org.junit.Assert.*
import org.junit.Test

class RecentHistoryRetentionTest {
    private fun item(kind: FavoriteKind, id: String) =
        RecentItem(kind, MediaItem(id, id, null, null), profileKey = "fixture")

    @Test fun channelSurfingCannotEvictContinueWatching() {
        val movie = item(FavoriteKind.MOVIE, "movie")
        val show = item(FavoriteKind.SERIES, "show")
        val channels = (1..140).map { item(FavoriteKind.CHANNEL, "$it") }
        val result = retainRecentHistory(channels + movie + show)
        assertEquals(channels.take(100) + movie + show, result)
    }

    @Test fun movieHistoryCannotEvictRecentChannels() {
        val channel = item(FavoriteKind.CHANNEL, "channel")
        val movies = (1..140).map { item(FavoriteKind.MOVIE, "$it") }
        assertEquals(movies.take(100) + channel, retainRecentHistory(movies + channel))
    }

    @Test fun latestEntryWinsWithoutReorderingOrLosingItsResumeEpisode() {
        val old = item(FavoriteKind.SERIES, "show")
        val latest = old.copy(lastPlayed = MediaItem("episode42", "Episode 42", null, null), playedAtMillis = 42)
        val channel = item(FavoriteKind.CHANNEL, "channel")
        val movie = item(FavoriteKind.MOVIE, "movie")
        assertEquals(listOf(latest, channel, movie), retainRecentHistory(listOf(latest, channel, old, movie)))
    }

    @Test fun mediaAndChannelBudgetsAreIndependentAndBounded() {
        val input = (1..150).flatMap { listOf(item(FavoriteKind.CHANNEL, "$it"),
            item(if (it % 2 == 0) FavoriteKind.SERIES else FavoriteKind.MOVIE, "$it")) }
        val retained = retainRecentHistory(input)
        assertEquals(200, retained.size)
        assertEquals(input.take(200), retained)
        assertTrue(retainRecentHistory(input, 0).isEmpty())
    }
}
