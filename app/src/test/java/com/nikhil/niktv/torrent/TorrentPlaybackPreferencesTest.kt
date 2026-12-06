package com.nikhil.niktv.torrent

import android.app.Application
import com.nikhil.niktv.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TorrentPlaybackPreferencesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val users get() = UserSyncStore.get(context)
    private val owner get() = UserScope("711", UserSyncStore.defaultProfileId("711", UserProfileType.GENERAL))
    @Before fun reset() = runBlocking {
        withContext(Dispatchers.IO) { users.db.clearAllTables() }
        users.disconnect(); users.selectAccount("711"); users.initializeDefaults("711")
        UserProfilePreferences.warm(context, owner)
        UserProfilePreferences.get(context, "niktv_playback_ui", owner = owner).edit().clear().commit()
        Unit
    }

    @Test fun newViewerDefaultsToPrefetchWithoutWritingAnOverride() = runBlocking {
        assertTrue(TorrentPlaybackPreferences.enabled(context, owner))
        assertTrue(TorrentPlaybackPreferences.observe(context, owner).first())
        assertFalse(UserProfilePreferences.get(context, "niktv_playback_ui", owner = owner).contains(TorrentPlaybackPreferences.KEY))
        assertFalse(TorrentPlaybackPreferences.enabled(context, null))
    }

    @Test fun anExplicitPortableOffIsRespectedByBothReadAndObservation() = runBlocking {
        val prefs = UserProfilePreferences.get(context, "niktv_playback_ui", owner = owner)
        prefs.edit().putBoolean(TorrentPlaybackPreferences.KEY, false).commit()
        assertFalse(TorrentPlaybackPreferences.enabled(context, owner))
        assertFalse(TorrentPlaybackPreferences.observe(context, owner).first())
        prefs.edit().putBoolean(TorrentPlaybackPreferences.KEY, true).commit()
        assertTrue(TorrentPlaybackPreferences.observe(context, owner).first())
    }
}
