package com.nikhil.niktv.ui

/** Real portrait window for phone regressions; orientation belongs to this activity only. */
class PortraitFixtureHostActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
