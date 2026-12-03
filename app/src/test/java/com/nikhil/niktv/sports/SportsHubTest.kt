package com.nikhil.niktv.sports

import com.nikhil.niktv.data.ProfilePortalAccess
import org.junit.Assert.*
import org.junit.Test

class SportsHubTest {
    @Test fun onePortalRetainsIndependentSyncedSourcePermissions() {
        assertEquals(SportsCatalogueSource.entries, availableSportsSources(emptySet()))
        val all = ProfilePortalAccess.sportsSources
        assertEquals(listOf(SportsCatalogueSource.PLAYFY), availableSportsSources(all - ProfilePortalAccess.PLAYFY))
        assertEquals(listOf(SportsCatalogueSource.CRICFY), availableSportsSources(all - ProfilePortalAccess.SPORTS))
        assertEquals(listOf(SportsCatalogueSource.FLIXQUEST_LIVE), availableSportsSources(all - ProfilePortalAccess.FLIXQUEST_LIVE))
        assertTrue(availableSportsSources(all).isEmpty())
        assertFalse(ProfilePortalAccess.sportsAllowed(all))
        assertTrue(ProfilePortalAccess.sportsAllowed(all - ProfilePortalAccess.CRICBUZZ))
        assertEquals("Highlights", SportsTab.HIGHLIGHTS.hubTitle(SportsCatalogueSource.CRICFY))
        assertEquals(listOf(SportsTab.EVENTS, SportsTab.CHANNELS, SportsTab.HIGHLIGHTS), sportsMainTabs(SportsCatalogueSource.FLIXQUEST_LIVE))
    }
}
