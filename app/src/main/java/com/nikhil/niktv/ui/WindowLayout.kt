package com.nikhil.niktv.ui

import android.content.res.Configuration

/** Wide touch chrome needs 600dp of actual window width, including in split screen. */
internal fun Configuration.usesPhoneLayout(television: Boolean = false): Boolean {
    if (television) return false
    val width = screenWidthDp.takeIf { it > 0 } ?: smallestScreenWidthDp
    return width < 600
}

/** All series sources choose the same layout from the actual available window. */
internal fun Configuration.usesSeriesPhoneLayout(television: Boolean = false): Boolean =
    usesPhoneLayout(television) && screenHeightDp >= screenWidthDp

/** Wide composition on a short touch window needs compact spacing, not TV input behavior. */
internal fun Configuration.usesShortWideLayout(television: Boolean = false): Boolean =
    !television && !usesPhoneLayout() && screenHeightDp in 1..479

/** Scale text on a physical phone's wide window without changing touch geometry. */
internal fun Configuration.mobileLandscapeFontRatio(television: Boolean = false): Float {
    val smallest = smallestScreenWidthDp.takeIf { it > 0 }
        ?: minOf(screenWidthDp, screenHeightDp)
    return if (!television && uiMode and Configuration.UI_MODE_TYPE_MASK != Configuration.UI_MODE_TYPE_TELEVISION &&
        smallest in 1..599 && screenHeightDp > 0 && screenWidthDp > screenHeightDp) .85f else 1f
}
