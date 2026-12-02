package com.nikhil.niktv.sports

import com.nikhil.niktv.data.ProfilePortalAccess
import org.junit.Assert.*
import org.junit.Test

class SportsHubTest {
    @Test fun onePortalRetainsIndependentSyncedSourcePermissions() {
        assertEquals(SportsCatalogueSource.entries, availableSportsSources(emptySet()))
        assertEquals(listOf(SportsCatalogueSource.PLAYFY), availableSportsSources(setOf(ProfilePortalAccess.SPORTS)))
        assertEquals(listOf(SportsCatalogueSource.CRICFY), availableSportsSources(setOf(ProfilePortalAccess.PLAYFY)))
        assertTrue(availableSportsSources(setOf(ProfilePortalAccess.SPORTS, ProfilePortalAccess.PLAYFY)).isEmpty())
        assertTrue(ProfilePortalAccess.sportsAllowed(setOf(ProfilePortalAccess.SPORTS)))
        assertFalse(ProfilePortalAccess.sportsAllowed(setOf(ProfilePortalAccess.SPORTS, ProfilePortalAccess.PLAYFY)))
        assertEquals("Cricbuzz highlights", SportsTab.HIGHLIGHTS.hubTitle(SportsCatalogueSource.CRICFY))
        assertEquals("Highlights", SportsTab.HIGHLIGHTS.hubTitle(SportsCatalogueSource.PLAYFY))
    }
}
