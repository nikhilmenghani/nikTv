package com.nikhil.niktv.ui

import android.app.Instrumentation
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertTrue

/** An attached/cached IME window alone does not establish visible keyboard readiness. */
internal fun visibleImeWindowRoot(instrumentation: Instrumentation): AccessibilityNodeInfo? {
    for (window in instrumentation.uiAutomation.windows) {
        if (window.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
        val root = window.root ?: continue
        if (!root.refresh() || !root.isVisibleToUser) continue
        val rootBounds = Rect().also(root::getBoundsInScreen)
        val windowBounds = Rect().also(window::getBoundsInScreen)
        if (!rootBounds.isEmpty && !windowBounds.isEmpty && Rect.intersects(rootBounds, windowBounds)) return root
    }
    return null
}

/** Observe the same mounted editor continuously, including eight frames after Back completes. */
internal fun assertEditableFocusAcrossImeDismissal(instrumentation: Instrumentation, dismiss: () -> Unit) {
    if (Build.VERSION.SDK_INT < 29) { dismiss(); return }
    val samples = CopyOnWriteArrayList<Pair<Boolean, String>>()
    val released = AtomicBoolean(false)
    val frames = CountDownLatch(8)
    var ownerView: View? = null
    var owner: ViewRootForTest? = null
    var observer: ViewTreeObserver? = null
    var listener: ViewTreeObserver.OnPreDrawListener? = null
    instrumentation.runOnMainSync {
        fun visit(view: View) {
            if (owner != null) return
            if (view is ViewRootForTest && view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).any {
                    it.config.getOrNull(SemanticsProperties.EditableText) != null &&
                        it.config.getOrNull(SemanticsProperties.Focused) == true
                }) { owner = view; ownerView = view }
            if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
        }
        android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.forEach(::visit)
        checkNotNull(owner) { "The child editor must own focus before dismissing its visible IME" }
        observer = checkNotNull(ownerView).viewTreeObserver
        listener = ViewTreeObserver.OnPreDrawListener {
            val focused = checkNotNull(owner).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                .filter { it.config.getOrNull(SemanticsProperties.Focused) == true }
            val fieldFocused = focused.any { it.config.getOrNull(SemanticsProperties.EditableText) != null }
            val labels = focused.flatMap { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
            samples += fieldFocused to "field=$fieldFocused labels=$labels window=${ownerView?.hasWindowFocus()}"
            if (released.get()) frames.countDown()
            if (frames.count > 0L) ownerView?.postInvalidateOnAnimation()
            true
        }
        observer!!.addOnPreDrawListener(listener!!)
        ownerView!!.postInvalidateOnAnimation()
    }
    try {
        dismiss()
        released.set(true)
        instrumentation.runOnMainSync { ownerView?.postInvalidateOnAnimation() }
        assertTrue("Eight native frames follow IME dismissal", frames.await(5, TimeUnit.SECONDS))
        assertTrue("IME Back must retain the field without a painted footer focus: ${samples.map { it.second }}",
            samples.isNotEmpty() && samples.all { it.first })
    } finally {
        instrumentation.runOnMainSync {
            if (observer?.isAlive == true) listener?.let { observer!!.removeOnPreDrawListener(it) }
        }
        instrumentation.sendStatus(2, android.os.Bundle().apply {
            putString("stream", "\nIME dismissal rendered focus: ${samples.map { it.second }}\n")
        })
    }
}
