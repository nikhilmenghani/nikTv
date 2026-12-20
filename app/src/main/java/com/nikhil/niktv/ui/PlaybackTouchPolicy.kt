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

/** Fine control near the finger's starting point, faster travel for long drags. */
internal fun projectedOfflineSeek(start: Long, duration: Long, dx: Float, width: Int, density: Float, step: Long): Long {
    if (duration <= 0 || width <= 0) return start
    val threshold = 48f * density
    val distance = abs(dx)
    val near = step * (distance / threshold).coerceAtMost(1f)
    val travel = ((distance - threshold) / (width * .8f - threshold).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val delta = (near + (duration - step).coerceAtLeast(0) * travel * travel * travel).toLong()
    return (start + if (dx < 0) -delta else delta).coerceIn(0L, duration)
}

internal fun offlineSeekLabel(delta: Long): String {
    val seconds = abs(delta) / 1000
    val sign = if (delta < 0) "−" else "+"
    return sign + when {
        seconds >= 3600 -> "${seconds / 3600}h ${seconds / 60 % 60}m ${seconds % 60}s"
        seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds}s"
    }
}
