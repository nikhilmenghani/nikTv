package com.nikhil.niktv.ui

import android.app.Application
import com.nikhil.niktv.data.DevicePreferencesBackup
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class PictureComfortPreferencesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = VideoAppearancePreferences.sharedPreferences(context)
    @Before fun clear() { prefs.edit().clear().commit() }

    @Test fun recommendedModesKeepNeutralColourControlsAndStrongerNightDimming() {
        val profiles = recommendedVideoAppearanceProfiles()
        assertTrue(profiles.all { it.brightness == 0f && it.coolness == 0f && it.tint == 0f && it.blueLight == 0f })
        assertEquals(.05f, profiles.first { it.id == "movie" }.dimming)
        assertEquals(.25f, profiles.first { it.id == "bedroom" }.dimming)
        assertEquals(.45f, profiles.first { it.id == "night" }.dimming)
        assertEquals(.20f, profiles.first { it.id == "night" }.warmth)
    }

    @Test fun migrationUpdatesUntouchedBuiltInsAndPreservesEditedAndCustomProfiles() {
        prefs.edit().putInt("recommended_preset_schema", 2)
            .putInt("movie_brightness", -3).putInt("movie_warmth", 10).putInt("movie_dimming", 2)
            .putInt("bedroom_dimming", 61).putString("bedroom_name", "My evening")
            .putInt("custom_warmth", 42).putInt("custom_dimming", 73).commit()
        val profiles = VideoAppearancePreferences.profiles(context)
        assertEquals(.05f, profiles.first { it.id == "movie" }.dimming)
        assertEquals(0f, profiles.first { it.id == "movie" }.brightness)
        assertEquals(.61f, profiles.first { it.id == "bedroom" }.dimming)
        assertEquals("My evening", profiles.first { it.id == "bedroom" }.name)
        assertEquals(.42f, profiles.first { it.id == "custom" }.warmth)
        assertEquals(.73f, profiles.first { it.id == "custom" }.dimming)
        assertEquals(profiles, VideoAppearancePreferences.profiles(context))
    }

    @Test fun oldUnversionedUserEditsAreNotErased() {
        prefs.edit().putInt("night_dimming", 80).putString("custom_name", "Personal").commit()
        val profiles = VideoAppearancePreferences.profiles(context)
        assertEquals(.80f, profiles.first { it.id == "night" }.dimming)
        assertEquals("Personal", profiles.first { it.id == "custom" }.name)
    }

    @Test fun blueLightPersistsClampsAndRoundTripsThroughDeviceBackup() {
        val custom = VideoAppearancePreferences.profiles(context).first { it.id == "custom" }
        VideoAppearancePreferences.update(context, custom.copy(blueLight = .63f))
        val backup = DevicePreferencesBackup.capture(context)
        prefs.edit().clear().commit()
        DevicePreferencesBackup.restore(context, backup)
        assertEquals(.63f, VideoAppearancePreferences.profiles(context).first { it.id == "custom" }.blueLight)
        VideoAppearancePreferences.update(context, custom.copy(blueLight = 2f))
        assertEquals(1f, VideoAppearancePreferences.profiles(context).first { it.id == "custom" }.blueLight)
        VideoAppearancePreferences.update(context, custom.copy(blueLight = -1f))
        assertEquals(0f, VideoAppearancePreferences.profiles(context).first { it.id == "custom" }.blueLight)
    }

    @Test fun defaultRemainsUnfilteredAndBrightnessAllowsOnePercent() {
        val default = VideoAppearancePreferences.profiles(context).first { it.id == "default" }
        VideoAppearancePreferences.update(context, default.copy(blueLight = 1f, dimming = .9f))
        assertEquals(default, VideoAppearancePreferences.profiles(context).first { it.id == "default" })
        AppBrightnessPreferences.set(context, 0f)
        assertEquals(.01f, AppBrightnessPreferences.get(context))
        AppBrightnessPreferences.set(context, .47f)
        assertEquals(.47f, AppBrightnessPreferences.get(context))
    }
}
