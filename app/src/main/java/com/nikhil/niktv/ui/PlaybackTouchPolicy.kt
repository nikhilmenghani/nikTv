package com.nikhil.niktv.ui

import kotlin.math.abs

internal fun mediaListStart(x: Float, y: Float, width: Int, height: Int): Boolean =
    width > 0 && height > 0 && x in width * .25f..width * .75f && y >= 0 && y < height * .65f

internal fun offlineTapSide(x: Float, width: Int) = when {
    x < width / 3f -> -1
    x > width * (2f / 3f) -> 1
    else -> 0
}

internal fun offlineSwipeDirection(dx: Float, dy: Float, density: Float): Int =
    if (abs(dx) < 48f * density || abs(dx) < 2 * abs(dy)) 0 else if (dx > 0) 1 else -1
