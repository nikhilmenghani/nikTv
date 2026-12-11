package com.nikhil.niktv.ui

import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** Settings draws its own input-aware focus frame; Material must not add a second focus fill. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
internal fun SettingsInteractionTheme(
    shapes: Shapes = MaterialTheme.shapes,
    colorScheme: ColorScheme = MaterialTheme.colorScheme,
    content: @Composable () -> Unit,
) {
    MaterialTheme(shapes = shapes, colorScheme = colorScheme) {
        CompositionLocalProvider(LocalRippleConfiguration provides SettingsPressFeedback) { content() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
private val SettingsPressFeedback = RippleConfiguration(rippleAlpha = RippleAlpha(
    draggedAlpha = .16f, focusedAlpha = 0f, hoveredAlpha = 0f, pressedAlpha = .1f,
))
