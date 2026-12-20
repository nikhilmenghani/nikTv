package com.nikhil.niktv.ui

import com.nikhil.niktv.data.PlayerGesturePreferences
import com.nikhil.niktv.data.PlayerSwipeControls
import org.junit.Assert.*
import org.junit.Test

class PlaybackTouchPolicyTest {
    @Test fun scrubPreviewReversesAndCommitsOnlyOnRelease() {
        val touch = OfflineGestureFeedback()
        fun drag(dx: Float) = touch.drag(60_000, 7_200_000, dx, 0f, 1000, 1f, 10_000)
        assertFalse(drag(25f))
        assertTrue(drag(48f))
        assertEquals(70_000L, touch.preview)
        assertTrue(drag(900f))
        assertEquals(7_200_000L, touch.preview)
        assertTrue(drag(-900f))
        assertEquals(0L, touch.preview)
        val seeks = mutableListOf<Long>()
        assertTrue(touch.finish { seeks.add(it) })
        assertFalse(touch.finish { seeks.add(it) })
        assertEquals(listOf(0L), seeks)
        assertNull(touch.preview)
        drag(200f)
        touch.cancel()
        assertFalse(touch.finish { fail() })
        assertEquals("+5s", offlineSeekLabel(5_000))
        assertEquals("−1m 5s", offlineSeekLabel(-65_000))
        assertEquals("+1h 2m 3s", offlineSeekLabel(3_723_000))
    }

    @Test fun reserveBottomAndSides() {
        assertTrue(mediaListStart(500f, 649f, 1000, 1000))
        for (y in 650..1000) assertFalse(mediaListStart(500f, y.toFloat(), 1000, 1000))
        assertFalse(mediaListStart(200f, 400f, 1000, 1000))
        assertFalse(mediaListStart(800f, 400f, 1000, 1000))
    }

    @Test fun offlineZonesAndDirection() {
        assertEquals(-1, offlineTapSide(90f, 900))
        assertEquals(0, offlineTapSide(450f, 900))
        assertEquals(1, offlineTapSide(810f, 900))
        assertEquals(0, offlineSwipeDirection(90f, 0f, 2f))
        assertEquals(0, offlineSwipeDirection(120f, -110f, 2f))
        assertEquals(-1, offlineSwipeDirection(-120f, 15f, 2f))
        assertEquals(1, offlineSwipeDirection(120f, -15f, 2f))
    }

    @Test fun intervalsPreserveDefault() {
        assertEquals(10, PlayerSwipeControls().seekSeconds)
        assertEquals(listOf(3, 5, 10, 15, 20, 30), PlayerGesturePreferences.seekChoices)
    }
}
