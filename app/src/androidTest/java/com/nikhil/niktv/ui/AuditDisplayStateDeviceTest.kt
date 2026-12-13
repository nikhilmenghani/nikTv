package com.nikhil.niktv.ui

import android.app.UiAutomation
import org.junit.Assert.assertEquals
import org.junit.Test

class AuditDisplayStateDeviceTest {
    @Test fun rotatingPhoneRestoresPersistentRotationPreferences() {
        val saved = AuditDisplayState.capture()
        withAuditDisplayRotation(UiAutomation.ROTATION_FREEZE_90) { }
        val restored = AuditDisplayState.capture()
        assertEquals("Configured rotation is restored independently of the physical display", saved.configured, restored.configured)
        assertEquals("Automatic/locked policy is restored", saved.automatic, restored.automatic)
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            withAuditDisplayRotation(UiAutomation.ROTATION_FREEZE_90) { error("Simulated test failure") }
        }
        val afterFailure = AuditDisplayState.capture()
        assertEquals(saved.configured, afterFailure.configured)
        assertEquals(saved.automatic, afterFailure.automatic)
    }
}
