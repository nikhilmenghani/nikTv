package com.nikhil.niktv.ui

import com.nikhil.niktv.data.PlayerGesturePreferences
import com.nikhil.niktv.data.PlayerSwipeControls
import org.junit.Assert.*
import org.junit.Test

class PlaybackTouchPolicyTest {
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
