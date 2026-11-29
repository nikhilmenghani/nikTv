package com.nikhil.niktv.ui

import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.graphics.Bitmap
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.MainActivity
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.PortalNavigationRequests
import com.nikhil.niktv.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicit opt-in: tests this device's existing private defaults, saved viewer and movie history. */
class ConfiguredStalkerUpgradeDeviceTest {
    @Test fun savedDefaultAuthenticatesBeforeContinueWatchingWithoutManualSetup() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("realProviderPlayback") == "true")
        val context = instrumentation.targetContext
        assumeTrue(context.packageName == "com.nikhil.niktv.debug")
        context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        awaitSetupRecovery(context)
        val users = UserSyncStore.get(context)
        val account = requireNotNull(users.selectedAccount.value) { "Use the device's configured Dev account" }
        val owner = UserScope(account, requireNotNull(users.rememberedProfileId(account)) { "Use a remembered viewer" })
        val store = ProfileStore(context).scoped(owner)
        val before = store.connections.first()
        RemoteCredentials.currentStalkerConnection(context, before.first { it.portalType == PortalType.STALKER })
        val old = before.firstOrNull {
            it.portalType == PortalType.STALKER &&
                !sameStalkerCredentials(it, configuredStalkerConnection(it, RemoteCredentials.values))
        } ?: before.firstOrNull { it.usesConfiguredStalkerDefaults }?.let { migrated ->
            val row = Json.parseToJsonElement(RemoteCredentials.get(STALKER_PREVIOUS_IDENTITIES)).jsonArray
                .map { it.jsonObject }.first { it["macAddress"]?.jsonPrimitive?.content == migrated.storageIdentity }
            migrated.copy(macAddress = row.getValue("macAddress").jsonPrimitive.content,
                serialNumber = row.getValue("serialNumber").jsonPrimitive.content, storageIdentity = "", usesConfiguredStalkerDefaults = false)
        } ?: error("Device must contain an exact previous default before this upgrade check")
        val expected = RemoteCredentials.currentStalkerConnection(context, old)
        assertFalse(sameStalkerCredentials(old, expected))
        assertEquals(old.cacheKey(), expected.cacheKey())
        assertTrue(users.hasPortalAssociation(owner, old))
        val history = store.recentlyPlayed.first()
        val favorites = store.favorites.first()
        // This is a local obsolete session only; no deliberately invalid request reaches the provider.
        store.save(PortalSession(old, "obsolete-upgrade-fixture", old.portalUrl.trimEnd('/') + "/stalker_portal/server/load.php",
            old.serialNumber, "", ""))
        assertNull(store.sessionFor(expected))
        users.rememberDestination(owner, ViewerDestination(ViewerDestinationKind.PORTAL, old.cacheKey()))
        fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
        fun await(label: String, limit: Long = 60_000L, condition: () -> Boolean) {
            val until = SystemClock.elapsedRealtime() + limit
            while (SystemClock.elapsedRealtime() < until) {
                if (condition()) return
                SystemClock.sleep(100)
            }
            fail("Timed out: $label")
        }
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(PortalNavigationRequests.EXTRA_PORTAL, old.cacheKey())) as MainActivity
        lateinit var vm: NikTvViewModel
        main { vm = ViewModelProvider(activity)[NikTvViewModel::class.java] }
        try {
            await("automatic saved-profile authentication") {
                vm.state.value.session?.let { sameStalkerCredentials(it.profile, expected) && it.token != "obsolete-upgrade-fixture" } == true
            }
            assertNull(vm.state.value.error)
            assertEquals(before.size, store.connections.first().size)
            assertEquals(expected, store.connections.first().first { it.cacheKey() == old.cacheKey() })
            assertEquals(history, store.recentlyPlayed.first())
            assertEquals(favorites, store.favorites.first())
            val recent = history.firstOrNull { it.kind == FavoriteKind.MOVIE && it.profileKey == old.cacheKey() }
                ?: error("The selected viewer needs a saved Stalker movie for Continue Watching verification")
            instrumentation.sendStatus(0, Bundle().apply {
                putString("stream", "Checking saved movie: ${recent.media.title}; commandPresent=${!recent.media.command.isNullOrBlank()}\n")
            })
            main { vm.openRecent(recent) }
            await("Continue Watching movie link") { vm.state.value.nowPlaying != null || vm.state.value.error != null }
            assertNull("Continue Watching should resolve without an authentication popup", vm.state.value.error)
            val playing = requireNotNull(vm.state.value.nowPlaying)
            assertEquals(CatalogType.MOVIES, playing.catalogType)
            assertEquals(old.cacheKey(), playing.profileKey)
            val started = System.currentTimeMillis()
            await("first fresh player progress", 45_000L) {
                vm.state.value.playbackProgress.firstOrNull { it.key == playing.progressKey }
                    ?.let { it.updatedAtMillis >= started && it.durationMillis > 0 } == true
            }
            fun capture(name: String) {
                val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                context.filesDir.resolve(name).outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                screenshot.recycle()
            }
            capture("stalker-upgrade-playing-before.png")
            var baseline = requireNotNull(vm.state.value.playbackProgress.firstOrNull { it.key == playing.progressKey }).positionMillis
            var baselineAt = SystemClock.elapsedRealtime()
            await("advancing movie playback", 45_000L) {
                vm.state.value.playbackProgress.firstOrNull { it.key == playing.progressKey }
                    ?.let {
                        // A resume seek is not evidence that playback advanced. Start again after a discontinuity.
                        if (it.positionMillis < baseline || it.positionMillis - baseline > 15_000L) {
                            baseline = it.positionMillis; baselineAt = SystemClock.elapsedRealtime()
                        }
                        it.positionMillis >= baseline + 3_000L && SystemClock.elapsedRealtime() - baselineAt >= 3_000L
                    } == true
            }
            capture("stalker-upgrade-playing-after.png")
            instrumentation.sendStatus(0, Bundle().apply {
                putString("stream", "Saved default migrated; obsolete session rejected; Home opened; history/favorites retained; Continue Watching movie advanced.\n")
            })
        } finally { main { vm.closePlayer(); activity.finish() } }
    }
}
