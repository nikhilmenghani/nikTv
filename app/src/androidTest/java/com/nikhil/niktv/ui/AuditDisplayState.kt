package com.nikhil.niktv.ui

import android.app.UiAutomation
import android.provider.Settings
import android.view.WindowManager
import androidx.test.platform.app.InstrumentationRegistry

/** UiAutomation's unfreeze does not restore the persistent user_rotation value. */
internal data class AuditDisplayState(val rotation: Int, val automatic: String?, val configured: String?) {
    fun restore() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val automation = ins.uiAutomation
        check(automation.setRotation(rotation)) { "Could not restore display rotation" }
        fun restoreSetting(name: String, value: String?) {
            require(value == null || value.toIntOrNull() != null)
            val command = if (value == null) "settings delete system $name" else "settings put system $name $value"
            android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes() }
            check(Settings.System.getString(ins.targetContext.contentResolver, name) == value) { "Could not restore $name" }
        }
        restoreSetting("user_rotation", configured)
        restoreSetting("accelerometer_rotation", automatic)
        if (automatic == "1") check(automation.setRotation(UiAutomation.ROTATION_UNFREEZE))
    }

    companion object {
        @Suppress("DEPRECATION")
        fun capture(): AuditDisplayState {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            return AuditDisplayState(context.getSystemService(WindowManager::class.java).defaultDisplay.rotation,
                Settings.System.getString(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION),
                Settings.System.getString(context.contentResolver, Settings.System.USER_ROTATION))
        }
    }
}

internal fun <T> withAuditDisplayRotation(rotation: Int, action: () -> T): T {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    org.junit.Assume.assumeFalse("Physical phone/tablet rotation is not a TV test", context.isTvLikeDevice(context.resources.configuration))
    val saved = AuditDisplayState.capture()
    try {
        check(InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(rotation))
        return action()
    } finally { saved.restore() }
}
