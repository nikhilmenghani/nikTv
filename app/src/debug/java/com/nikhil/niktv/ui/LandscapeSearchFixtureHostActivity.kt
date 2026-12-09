package com.nikhil.niktv.ui

/** Genuine wide-window search fixture; orientation is activity-local and restored on finish. */
class LandscapeSearchFixtureHostActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
