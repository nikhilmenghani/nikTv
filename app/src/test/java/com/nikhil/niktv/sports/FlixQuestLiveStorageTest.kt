package com.nikhil.niktv.sports

import android.app.Application
import com.nikhil.niktv.data.UserProfilePreferences
import com.nikhil.niktv.data.UserScope
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class FlixQuestLiveStorageTest {
    @Test fun selectedProfilesCanOpenEveryPortableLiveDomain() {
        val context = RuntimeEnvironment.getApplication()
        val owner = UserScope("live-fixture", "viewer")
        for (suffix in listOf("browse", "availability_v1", "favorites_v2")) {
            UserProfilePreferences.get(context, "flixquest_live_$suffix", owner = owner)
        }
    }
}
