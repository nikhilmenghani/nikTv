package com.nikhil.niktv.ui

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Wait for rendered layout stability before comparing focus-dependent geometry. */
internal object UiGeometrySettler {
    fun stableBounds(ins: Instrumentation, host: Activity, readBounds: () -> Rect?,
        ready: () -> Boolean = { true }, stableFrames: Int = 8, timeoutMs: Long = 10_000): Rect {
        require(stableFrames > 0)
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var previous: Rect? = null
        var consecutive = 0
        val samples = ArrayDeque<String>()
        while (SystemClock.uptimeMillis() < deadline) {
            val frame = CountDownLatch(1)
            var owner: View? = null
            var observer: ViewTreeObserver? = null
            var listener: ViewTreeObserver.OnPreDrawListener? = null
            ins.runOnMainSync {
                // A bottom sheet owns a different Window from its Activity.
                // Older Android still provides a real frame barrier through the
                // visible Activity behind its translucent dialog.
                owner = if (Build.VERSION.SDK_INT >= 29)
                    android.view.inspector.WindowInspector.getGlobalWindowViews()
                        .lastOrNull { it.isShown && it.hasWindowFocus() } ?: host.window.decorView
                else host.window.decorView
                observer = owner!!.viewTreeObserver
                listener = ViewTreeObserver.OnPreDrawListener { frame.countDown(); true }
                observer!!.addOnPreDrawListener(listener!!)
                owner!!.postInvalidateOnAnimation()
            }
            val drawn = try {
                frame.await((deadline - SystemClock.uptimeMillis()).coerceIn(1, 1000), TimeUnit.MILLISECONDS)
            } finally {
                ins.runOnMainSync {
                    if (observer?.isAlive == true) listener?.let { observer!!.removeOnPreDrawListener(it) }
                }
            }
            ins.waitForIdleSync()
            val bounds = if (drawn) readBounds() else null
            val eligible = drawn && ready() && bounds != null && !bounds.isEmpty
            consecutive = if (eligible && bounds == previous) consecutive + 1 else if (eligible) 1 else 0
            previous = bounds?.let(::Rect)
            samples += "drawn=$drawn ready=$eligible bounds=$bounds stable=$consecutive"
            if (samples.size > 20) samples.removeFirst()
            if (consecutive >= stableFrames) return checkNotNull(previous)
        }
        throw AssertionError("Control geometry did not settle across $stableFrames pre-draw frames: ${samples.joinToString()}")
    }
}
