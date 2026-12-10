package com.nikhil.niktv.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.R
import kotlinx.coroutines.*

internal const val ADMIN_HOLD_MILLIS = 20_000L
internal const val ADMIN_HOLD_FEEDBACK_DELAY_MILLIS = 5_000L

@Composable internal fun HiddenAdminLogo(short: Boolean, open: () -> Unit) {
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(open)
    var progress by remember { mutableFloatStateOf(0f) }
    var holding by remember { mutableStateOf(false) }
    var showProgress by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    fun stop() { job?.cancel(); job = null; holding = false; showProgress = false; progress = 0f }
    fun start() {
        if (holding) return
        holding = true
        job = scope.launch {
            val started = android.os.SystemClock.elapsedRealtime()
            // Ordinary presses must not reveal the hidden entry. The complete
            // hold still lasts 20 seconds; feedback fills during the final 15.
            delay(ADMIN_HOLD_FEEDBACK_DELAY_MILLIS)
            showProgress = true
            while (isActive) {
                progress = ((android.os.SystemClock.elapsedRealtime() - started - ADMIN_HOLD_FEEDBACK_DELAY_MILLIS).toFloat() /
                    (ADMIN_HOLD_MILLIS - ADMIN_HOLD_FEEDBACK_DELAY_MILLIS)).coerceIn(0f, 1f)
                if (progress >= 1f) { holding = false; showProgress = false; progress = 0f; job = null; latest(); break }
                delay(50)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    Box(Modifier.size(if (short) 40.dp else 64.dp).remoteFocusFrame(RoundedCornerShape(12.dp))
        .onFocusChanged { if (!it.hasFocus && holding) stop() }
        .onPreviewKeyEvent { event ->
            if (event.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                if (event.type == KeyEventType.KeyDown) { if (event.nativeKeyEvent.repeatCount == 0) start() }
                else if (event.type == KeyEventType.KeyUp) stop()
                true
            } else false
        }.focusable().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                start()
                try { waitForUpOrCancellation() } finally { stop() }
            }
        }) {
        Image(painterResource(R.drawable.niktv_logo_foreground), "NikTV", Modifier.fillMaxSize().graphicsLayer { scaleX = 1.8f; scaleY = 1.8f })
        if (showProgress) LinearProgressIndicator(progress = { progress }, modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().height(2.dp))
    }
}
