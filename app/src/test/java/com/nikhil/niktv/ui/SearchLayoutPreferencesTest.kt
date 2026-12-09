package com.nikhil.niktv.ui

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class SearchLayoutPreferencesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    @Before fun reset() { context.getSharedPreferences("niktv_ui_preferences", Context.MODE_PRIVATE).edit().clear().commit() }
    @Test fun existingDevicesKeepModernSearch() { assertTrue(SearchLayoutPreferences.modern(context)) }
    @Test fun legacyChoicePersistsAndCanBeReverted() {
        SearchLayoutPreferences.setModern(context, false)
        assertFalse(SearchLayoutPreferences.modern(context))
        assertFalse(context.getSharedPreferences("niktv_ui_preferences", Context.MODE_PRIVATE).getBoolean("modern_menu_search", true))
        SearchLayoutPreferences.setModern(context, true)
        assertTrue(SearchLayoutPreferences.modern(context))
    }
}
