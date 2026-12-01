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
    if (ratio == 1f) content() else {
        val fontScale = configuration.fontScale * ratio
        val compact = remember(density.density, fontScale) { Density(density.density, fontScale) }
        CompositionLocalProvider(LocalDensity provides compact, content = content)
    }
}
