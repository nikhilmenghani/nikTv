package com.nikhil.niktv.data

import com.nikhil.niktv.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class SavedSeriesArtworkTest {
    @Test fun resolvedPosterAndTmdbIdentityAreSavedAlongsideTheOriginalIptvId() {
        val item = MediaItem("321395", "Sony Set Hindi : Celebrity MasterChef Hindi", null, "provider-command")
        val metadata = TmdbSeries(283216, "Celebrity MasterChef India", "Celebrity MasterChef India", null,
            "https://image.tmdb.org/t/p/w500/poster.jpg", null, "2025-01-27", null)
        val saved = item.withSavedSeriesArtwork(metadata)
        assertEquals(item.id, saved.id)
        assertEquals(item.title, saved.title)
        assertEquals(item.command, saved.command)
        assertEquals(metadata.id, saved.externalTmdbId)
        assertEquals(metadata.posterUrl, saved.logo)
        assertTrue(portablePublicArtwork(JsonPrimitive(saved.logo!!)))
    }

    @Test fun backdropRecoversAPosterlessMatchWithoutErasingExistingArtOnAnEmptyMatch() {
        val item = MediaItem("95329", "MasterChef India", "existing", null)
        val series = TmdbSeries(33982, "MasterChef India", "MasterChef India", null, null, "backdrop", null, null)
        assertEquals("backdrop", item.withSavedSeriesArtwork(series).logo)
        assertEquals("existing", item.withSavedSeriesArtwork(series.copy(backdropUrl = null)).logo)
    }

    @Test fun networkQualifiedBareLanguageDoesNotBecomePartOfTheLookupTitle() {
        assertEquals("Celebrity MasterChef", providerSeriesTmdbTitle("Sony Set Hindi : Celebrity MasterChef Hindi"))
        assertEquals("MasterChef India", providerSeriesTmdbTitle("Sony Set Hindi : MasterChef India"))
        assertEquals("The English", providerSeriesTmdbTitle("The English"))
        assertEquals("hi", ProviderTitles.seriesLanguageHint("Sony Set Hindi : Celebrity MasterChef Hindi"))
        assertNull(ProviderTitles.seriesLanguageHint("Celebrity MasterChef"))
    }
}
