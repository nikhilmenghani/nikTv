package com.nikhil.niktv.data

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class AdminProfilePersistenceTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val users get() = UserSyncStore.get(context)
    @Before fun reset() = runBlocking {
        withContext(Dispatchers.IO) { users.db.clearAllTables() }
        context.getSharedPreferences("niktv_user_selection", 0).edit().clear().commit()
        users.disconnect(); users.selectAccount("101")
    }
    @Test fun adminPinCopyIsAtomicPortableAndNeverKeptForANewerVerifier() = runBlocking {
        val original = users.createProfile("Target")
        val secured = users.setProfilePin(original.id, ProfilePin.create("1357"), adminPinValue = "1357")
        users.updateProfile(original.copy(name = "Renamed target"))
        assertEquals("1357", users.profiles.first().single().adminPinValue)
        val record = users.snapshot("101").single { it.collection == "profile" }
        withContext(Dispatchers.IO) { users.db.clearAllTables() }
        users.merge("101", listOf(record))
        assertEquals("1357", users.profiles.first().single().adminPinValue)
        val changed = users.setProfilePin(original.id, ProfilePin.create("9753"), adminPinValue = "9753")
        users.updateProfile(secured.copy(name = "Stale rename"))
        assertEquals(changed.pinVerifier, users.profiles.first().single().pinVerifier)
        assertEquals("9753", users.profiles.first().single().adminPinValue)
        users.setProfilePin(original.id, ProfilePin.create("2468"))
        assertNull("A legacy reset without an admin copy cannot retain old digits", users.profiles.first().single().adminPinValue)
        try {
            users.setProfilePin(original.id, ProfilePin.create("1357"), adminPinValue = "2564")
            fail("Universal override must not validate a mismatched stored PIN copy")
        } catch (_: IllegalArgumentException) { }
    }
    @Test fun oldClientMetadataMergeRestoresThePinCopyOnlyForItsOwnVerifier() = runBlocking {
        val profile = users.createProfile("Target")
        users.setProfilePin(profile.id, ProfilePin.create("1357"), adminPinValue = "1357")
        val known = users.snapshot("101").single { it.collection == "profile" }
        val oldClient = Json.decodeFromString<UserProfile>(known.payload).copy(name = "Cloud rename", adminPinValue = null)
        users.merge("101", listOf(known.copy(payload = Json.encodeToString(oldClient), revision = known.revision + 5,
            mutationId = "old-client-rename")))
        assertEquals("1357", users.profiles.first().single().adminPinValue)
        val newPin = oldClient.copy(pinVerifier = ProfilePin.create("9753"))
        val latest = users.snapshot("101").maxOf { it.revision }
        users.merge("101", listOf(known.copy(payload = Json.encodeToString(newPin), revision = latest + 5,
            mutationId = "new-password-without-copy")))
        assertNull(users.profiles.first().single().adminPinValue)
    }
    @Test fun portalPermissionsTargetTheEditedProfileAndCrudEntersTheSyncOutbox() = runBlocking {
        val watching = users.createProfile("Watching")
        val target = users.createProfile("Managed")
        val owner = UserScope("101", target.id)
        users.selectProfile(watching.id)
        ProfilePortalAccess.setAllowed(context, owner, ProfilePortalAccess.SPORTS, false)
        ProfilePortalAccess.setAllowed(context, owner, ProfilePortalAccess.PLAYFY, true)
        assertTrue(ProfilePortalAccess.SPORTS in ProfilePortalAccess.hidden(context, owner))
        assertFalse(ProfilePortalAccess.PLAYFY in ProfilePortalAccess.hidden(context, owner))
        assertFalse(ProfilePortalAccess.SPORTS in ProfilePortalAccess.hidden(context, UserScope("101", watching.id)))
        assertEquals(watching.id, users.selectedScope.value?.profileId)
        assertTrue(users.snapshot("101").any { it.profileId == target.id && "profile_portal_access_v1" in it.payload })
        users.updateProfile(target.copy(name = "Renamed managed profile"))
        assertEquals("Renamed managed profile", users.profiles.first().first { it.id == target.id }.name)
        users.deleteProfile(target.id)
        assertTrue(users.pending("101").any { it.profileId == target.id && it.collection == "profile" && it.deleted })
        assertTrue(users.profiles.first().any { it.id == watching.id })
    }
}
