package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.NativeDiscoveryRow
import com.nikhil.niktv.discovery.RecycledDiscoveryRows
import java.util.concurrent.CopyOnWriteArraySet
import org.junit.Assert.*
import org.junit.Test

class DiscoveryRowVisibilityDeviceTest {
    @Test fun adjacentPlaceholderRowsEachStartLoadingWithoutScrollingAgain() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        val seen = CopyOnWriteArraySet<String>()
        val rows = (0 until 8).map { NativeDiscoveryRow("shelf:$it", "Shelf $it", emptyList(), loading = true) }
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme {
                RecycledDiscoveryRows(rows, Modifier.fillMaxSize(), remember { FocusRequester() }, {},
                    visible = { seen.add(it) }, showSkeletons = true)
            } } }
            val attached = mutableSetOf<String>()
            val deadline = SystemClock.uptimeMillis() + 6000
            while (SystemClock.uptimeMillis() < deadline) {
                ins.runOnMainSync {
                    fun visit(view: View) {
                        if (view is RecyclerView && view.adapter?.itemCount == rows.size) {
                            attached.clear()
                            for (i in 0 until view.childCount) {
                                val position = view.getChildAdapterPosition(view.getChildAt(i))
                                if (position in rows.indices) attached.add(rows[position].id)
                            }
                        }
                        if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
                    }
                    visit(host.window.decorView)
                }
                if (attached.size >= 2 && seen.containsAll(attached)) break
                Thread.sleep(50)
            }
            assertTrue("Multiple rows must attach together: $attached", attached.size >= 2)
            assertTrue("Each attached shelf must load; attached=$attached callbacks=$seen", seen.containsAll(attached))
        } finally { ins.runOnMainSync { host.finish() } }
    }
}
