package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class AdminProfileAccessTest {
    @Test fun releaseChooserDiscoversNewRemotePeopleWithoutEnablingTheirHistories() {
        val original = com.nikhil.niktv.data.UserProfile("one", "First")
        val added = com.nikhil.niktv.data.UserProfile("two", "Added remotely")
        val enabled = setOf("one")
        assertEquals(setOf("one", "two"), profileChooserIds(false, listOf(original, added), enabled))
        assertEquals(setOf("one", "two"), profileChooserIds(false, listOf(original, added), emptySet()))
        assertEquals(setOf("one"), enabled)
        assertEquals(setOf("one"), profileChooserIds(true, listOf(original, added), enabled))
    }

    @Test fun userProfileLoggingNeverExposesEitherPinRepresentation() {
        val value = com.nikhil.niktv.data.UserProfile("fixture", "Fixture", pinVerifier = "synthetic-secret-verifier", adminPinValue = "9753").toString()
        assertFalse(value.contains("synthetic-secret-verifier"))
        assertFalse(value.contains("9753"))
    }

    @Test fun grantsAreDebugOnlyAndBoundToTheAuthenticatedAccount() {
        assertTrue(adminProfileAllowed("101", "101"))
        assertFalse(adminProfileAllowed(null, null))
        assertFalse(adminProfileAllowed("101", "202"))
        assertTrue(adminProfileAllowed("101", "101"))
    }
    @Test fun configuredAdminUsesSeparatePinWithoutTheProfileOverride() {
        val verifier = com.nikhil.niktv.data.ProfilePin.create("9876")
        ProfileAdministration.lock()
        assertFalse(ProfileAdministration.unlock("101", "2564", verifier))
        assertFalse(ProfileAdministration.unlock("101", "0000", verifier))
        assertTrue(ProfileAdministration.unlock("101", "9876", verifier))
        assertTrue(adminProfileAllowed("101", "101"))
        ProfileAdministration.lock()
    }
    @Test fun wrongPinCannotOpenAdminAndLockClearsTheDeviceSession() {
        ProfileAdministration.lock()
        assertFalse(ProfileAdministration.unlock("101", "0000"))
        assertFalse(ProfileAdministration.allowed("101"))
        assertTrue(ProfileAdministration.unlock("101", "2564"))
        assertTrue(ProfileAdministration.allowed("101"))
        assertFalse(ProfileAdministration.allowed("202"))
        ProfileAdministration.lock()
        assertFalse(ProfileAdministration.allowed("101"))
    }
}
