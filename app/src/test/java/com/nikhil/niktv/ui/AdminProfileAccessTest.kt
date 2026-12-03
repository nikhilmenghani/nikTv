package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class AdminProfileAccessTest {
    @Test fun chooserShowsOnlyEnabledExistingProfilesInEveryBuild() {
        val original = com.nikhil.niktv.data.UserProfile("one", "First")
        val added = com.nikhil.niktv.data.UserProfile("two", "Added remotely")
        val people = listOf(original, added)
        val enabled = setOf("one", "removed-profile")
        assertEquals(setOf("one"), profileChooserIds(people, enabled))
        assertTrue(profileChooserIds(people, emptySet()).isEmpty())
        assertTrue(profileChooserIds(emptyList(), enabled).isEmpty())
        assertEquals(setOf("one", "two"), profileChooserIds(people, setOf("one", "two")))
        assertEquals(setOf("one", "removed-profile"), enabled)
    }

    @Test fun userProfileLoggingNeverExposesEitherPinRepresentation() {
        val value = com.nikhil.niktv.data.UserProfile("fixture", "Fixture", pinVerifier = "synthetic-secret-verifier", adminPinValue = "9753").toString()
        assertFalse(value.contains("synthetic-secret-verifier"))
        assertFalse(value.contains("9753"))
    }

    @Test fun adminGrantsAreBoundToTheAuthenticatedAccount() {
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
