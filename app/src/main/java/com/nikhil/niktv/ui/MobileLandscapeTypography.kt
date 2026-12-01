package com.nikhil.niktv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** Font preferences remain relative; dp layout and interaction bounds stay unchanged. */
@Composable
internal fun MobileLandscapeTypography(content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val ratio = configuration.mobileLandscapeFontRatio(context.isTvLikeDevice(configuration))
    val fontScale = configuration.fontScale * ratio
    val scaled = remember(density, fontScale, ratio) {
        if (ratio == 1f) density else Density(density.density, fontScale)
    }
    // Keep one content slot across rotation so remembered portal/tab state survives.
    CompositionLocalProvider(LocalDensity provides scaled, content = content)
}
