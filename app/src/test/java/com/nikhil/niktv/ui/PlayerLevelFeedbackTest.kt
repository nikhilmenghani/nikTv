package com.nikhil.niktv.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, manifest = Config.NONE)
class PlayerLevelFeedbackTest {
    private class EmptyApplier: AbstractApplier<Unit>(Unit) {
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun remove(index: Int, count: Int) {}
        override fun onClear() {}
    }
    @Test fun repeatedClampedValueBeforeClearIsDrawnStillExpires() = runTest {
        val frameClock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + frameClock)
        val loop = launch(frameClock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(EmptyApplier(), recomposer)
        fun frame() {
            Snapshot.sendApplyNotifications()
            runCurrent()
            frameClock.sendFrame(currentTime * 1000000)
            runCurrent()
        }
        var attempt by mutableStateOf("first")
        lateinit var levels: PlayerLevelState
        try {
            composition.setContent {
                val state by rememberPlayerLevels(attempt)
                SideEffect { levels = state }
            }
            frame()
            for (brightness in listOf(true, false)) {
                levels.show(brightness, 0f)
                frame()
                advanceTimeBy(800)
                runCurrent()
                assertNull(levels.event)
                // A second swipe at zero arrives before the next Compose frame.
                levels.show(brightness, 0f)
                frame()
                advanceTimeBy(799)
                assertNotNull(levels.event)
                advanceTimeBy(2)
                frame()
                assertNull(levels.event)
            }
            levels.show(false, .5f)
            frame()
            attempt = "other-channel"
            frame()
            assertNull(levels.event)
        } finally {
            composition.dispose()
            recomposer.cancel()
            loop.cancelAndJoin()
        }
    }
}
