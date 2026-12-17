package com.nikhil.niktv.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** Presentation belongs to this device: a TV and a phone can use different search layouts. */
internal object SearchLayoutPreferences {
    private const val KEY = "modern_menu_search"
    private fun prefs(context: Context) = context.getSharedPreferences("niktv_ui_preferences", Context.MODE_PRIVATE)
    fun modern(context: Context): Boolean = prefs(context).getBoolean(KEY, false)
    fun setModern(context: Context, enabled: Boolean) { prefs(context).edit().putBoolean(KEY, enabled).apply() }

    @Composable fun rememberModern(): Boolean {
        val context = LocalContext.current
        val preferences = remember(context) { prefs(context) }
        var value by remember(preferences) { mutableStateOf(modern(context)) }
        DisposableEffect(preferences) {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == KEY) value = modern(context)
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        return value
    }
}
