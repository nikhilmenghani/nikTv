package com.nikhil.niktv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal class OfflineGestureFeedback {
    private var origin = 0L
    var preview by mutableStateOf<Long?>(null)
        private set
    var scrubbing by mutableStateOf(false)
    private var tap by mutableStateOf<Offset?>(null, neverEqualPolicy())

    fun ripple(x: Float, y: Float) { tap = Offset(x, y) }

    fun drag(position: Long, duration: Long, dx: Float, dy: Float, width: Int, density: Float, step: Long): Boolean {
        if (duration <= 0 || width <= 0) return false
        if (preview == null) {
            if (offlineSwipeDirection(dx, dy, density) == 0) return false
            origin = position.coerceIn(0L, duration)
        }
        preview = projectedOfflineSeek(origin, duration, dx, width, density, step)
        return true
    }

    fun cancel() { preview = null }
    fun finish(seek: (Long) -> Unit): Boolean {
        val target = preview ?: return false
        cancel()
        if (target != origin) seek(target)
        return true
    }

    @Composable
    fun Overlay() {
        val point = tap
        if (point != null) {
            val progress = remember { Animatable(0f) }
            LaunchedEffect(point) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(340))
                tap = null
            }
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Color.White.copy(alpha = .32f * (1 - progress.value)),
                    (12 + 76 * progress.value).dp.toPx(), point)
            }
        }
        preview?.let { target ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(offlineSeekLabel(target - origin), color = Color.White, fontSize = 20.sp,
                    modifier = Modifier.background(Color.Black.copy(alpha = .76f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 18.dp, vertical = 10.dp))
            }
        }
    }
}
