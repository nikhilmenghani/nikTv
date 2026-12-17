package com.nikhil.niktv.ui

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import java.util.concurrent.CopyOnWriteArrayList

/** Observe actual menu nodes before draw, including intermediate focus during route replacement. */
internal class MenuFocusFrames(activity: Activity) : ViewTreeObserver.OnPreDrawListener {
    private val decor = activity.window.decorView
    val history = CopyOnWriteArrayList<String>()
    private val positions = CopyOnWriteArrayList<Map<String, androidx.compose.ui.geometry.Rect>>()
    private val tracked = setOf("Home", "Movies", "Series")
    fun assertStablePosition() {
        check(positions.size == 1) { "Menu moved during tab changes: ${positions.take(6)}" }
    }
    @Volatile private var tabs = emptyMap<String, androidx.compose.ui.geometry.Rect>()
    @Volatile var selected: String? = null
    @Volatile var focus: String? = null
    init { decor.viewTreeObserver.addOnPreDrawListener(this) }
    fun dispose() = decor.viewTreeObserver.removeOnPreDrawListener(this)

    private fun roots(view: View): List<ViewRootForTest> = buildList {
        if (view is ViewRootForTest) add(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) addAll(roots(view.getChildAt(index)))
    }

    fun tap(test: android.app.Instrumentation, label: String) {
        val center = tabs.getValue(label).center
        val command = "input tap ${center.x.toInt()} ${center.y.toInt()}"
        android.os.ParcelFileDescriptor.AutoCloseInputStream(test.uiAutomation.executeShellCommand(command)).use {
            it.readBytes()
        }
    }

    override fun onPreDraw(): Boolean {
        var current: String? = null
        var active: String? = null
        val bounds = mutableMapOf<String, androidx.compose.ui.geometry.Rect>()
        for (root in roots(decor)) for (node in root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)) {
            val config = node.config
            val label = config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                ?: config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text ?: continue
            if (config.getOrNull(SemanticsProperties.Focused) == true) current = label
            if (config.getOrNull(SemanticsProperties.Role) == Role.Tab) {
                bounds[label] = node.boundsInWindow
                if (config.getOrNull(SemanticsProperties.Selected) == true) active = label
            }
        }
        if (current != null && history.lastOrNull() != current) history += current
        val frame = bounds.filterKeys { it in tracked }
        if (frame.keys == tracked && frame != positions.lastOrNull()) {
            android.util.Log.i("MenuPosition", "active=$active focus=$current $frame")
            positions += frame
        }
        tabs = bounds
        focus = current
        selected = active
        return true
    }
}
