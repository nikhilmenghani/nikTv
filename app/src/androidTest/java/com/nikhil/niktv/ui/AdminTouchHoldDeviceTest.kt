package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Test

class AdminTouchHoldDeviceTest {
    @Test fun releasedTimeDoesNotCountAndShortBreakResumes() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val opens = AtomicInteger()
        try {
            ins.runOnMainSync {
                host.setContent {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        HiddenAdminLogo(false) { opens.incrementAndGet() }
                    }
                }
            }
            ins.waitForIdleSync()
            val view = host.window.decorView
            fun hold(duration: Long) {
                val start = SystemClock.uptimeMillis()
                fun send(action: Int) {
                    val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, view.width / 2f, view.height / 2f, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    ins.sendPointerSync(event)
                    event.recycle()
                }
                send(MotionEvent.ACTION_DOWN)
                SystemClock.sleep(duration)
                send(MotionEvent.ACTION_UP)
            }
            hold(6000)
            SystemClock.sleep(5500)
            hold(11000)
            SystemClock.sleep(3000)
            hold(7500)
            assertEquals(0, opens.get())
            hold(2200)
            assertEquals(1, opens.get())
        } finally {
            ins.runOnMainSync { host.finish() }
        }
    }
}
