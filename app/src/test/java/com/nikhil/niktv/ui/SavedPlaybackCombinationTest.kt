package com.nikhil.niktv.ui
import com.nikhil.niktv.model.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.*
import org.junit.Test
class SavedPlaybackCombinationTest {
    private val movie = MediaItem("movie-1", "Movie", null, null, portalCategoryId = "movies")
    private val channel = MediaItem("live-1", "Live", null, null, portalCategoryId = "live")
    private fun combination() = SavedPlaybackCombination("saved-1", listOf(
        SavedPlaybackPane(movie, CatalogType.MOVIES, positionMillis = 120_000, durationMillis = 300_000),
        SavedPlaybackPane(channel, CatalogType.LIVE_TV)), ratio = .65f, swapped = true, selectedIndex = 1)
    @Test fun favoriteRoundTripRetainsProgressAndLayoutWithoutPlaybackUrls() {
        val favorite = FavoriteItem(FavoriteKind.MOVIE, movie.copy(id = "multi:saved-1"), combination = combination())
        val encoded = Json.encodeToString(favorite)
        val decoded = Json.decodeFromString<FavoriteItem>(encoded)
        assertEquals(favorite, decoded)
        assertEquals(120_000L, decoded.combination!!.panes[0].positionMillis)
        assertEquals(0L, decoded.combination!!.panes[1].positionMillis)
        assertFalse(encoded.contains("http")); assertFalse(encoded.contains("token"))
    }
    @Test fun snapshotAlwaysIncludesItsOriginalTimestampWithDefaultJsonSettings() {
        repeat(40) {
            val snapshot = combination()
            val encoded = Json.encodeToString(snapshot)
            val fields = Json.parseToJsonElement(encoded).jsonObject
            assertEquals(snapshot.updatedAtMillis, requireNotNull(fields["updatedAtMillis"]).jsonPrimitive.long)
            assertEquals(snapshot, Json.decodeFromString<SavedPlaybackCombination>(encoded))
        }
    }
    @Test fun disabledCategoryIsIdentifiedBeforePlayback() {
        val issue = combinationCategoryIssue(combination()) { type -> if (type == CatalogType.MOVIES) listOf("movies") else emptyList() }
        assertTrue(issue!!.contains("Live")); assertTrue(issue.contains("Settings"))
    }
    @Test fun allEnabledAndUnconfiguredCategoriesRemainAvailable() {
        assertNull(combinationCategoryIssue(combination()) { listOf("*") })
        assertNull(combinationCategoryIssue(combination()) { null })
    }
    @Test fun unknownCategoryCannotBypassExplicitSelection() {
        val unknown = combination().copy(panes = listOf(SavedPlaybackPane(movie.copy(portalCategoryId = null), CatalogType.MOVIES)))
        assertNotNull(combinationCategoryIssue(unknown) { listOf("movies") })
    }
    @Test fun resumeUsesNewestSampleAndNeverSeeksLive() {
        val pane = combination().panes[0]
        val old = PlaybackProgress("key", 10_000, 300_000, updatedAtMillis = 100)
        assertEquals(120_000L, combinationResumePosition(pane, 200, pane.media.id, old))
        assertEquals(10_000L, combinationResumePosition(pane, 50, pane.media.id, old))
        assertEquals(0L, combinationResumePosition(pane, 200, "new-episode", null))
        assertEquals(0L, combinationResumePosition(combination().panes[1], 50, channel.id, old))
        assertEquals(0L, combinationResumePosition(pane, 50, pane.media.id, old.copy(action = ViewingAction.COMPLETED)))
    }
}
