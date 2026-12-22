package com.nikhil.niktv.discovery

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.widget.TextView
import com.nikhil.niktv.R
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class MediaWidgetTest {
    private val context = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(AppWidgetManager.getInstance(context))
    private val show = MediaShortcut(UserScope("account", "viewer"), "portal", CatalogType.SERIES,
        MediaItem("series", "Example", null, null))

    private fun register(id: Int) {
        manager.addBoundWidget(id, AppWidgetProviderInfo().apply {
            provider = ComponentName(context, MediaWidget::class.java)
            initialLayout = R.layout.media_widget
        })
    }

    @Test fun manualSetupExpiresAndRejectsStaleOrUnrelatedWidgets() {
        val id = requireNotNull(MediaShortcuts.save(context, show))
        assertTrue(MediaWidget.stage(context, id, 1000L))
        assertEquals(id, MediaWidget.staged(context, 600999L))
        assertNull(MediaWidget.staged(context, 601000L))
        assertFalse(MediaWidget.bind(context, 55, id))
        register(1)
        assertFalse(MediaWidget.bind(context, 1, id, manual = true))
        assertTrue(MediaWidget.available(context, 1))
    }

    @Test fun differentActionsSurviveRefreshAndManualChoiceIsUsedJustOnce() {
        register(1)
        register(2)
        register(3)
        val channel = requireNotNull(shortcutTarget(show.owner, show.portal, CatalogType.LIVE_TV,
            MediaItem("42", "Channel", null, "/live/expired", portalCategoryId = "12")))
        assertEquals(listOf(ShortcutAction.PLAY), channel.options(adding = true, movieBox = true))
        assertNull(channel.item.command)
        assertTrue(MediaWidget.bind(context, 3, requireNotNull(MediaShortcuts.save(context, channel))))
        val ask = show.copy(action = ShortcutAction.ASK)
        val a = requireNotNull(MediaShortcuts.save(context, ask))
        val b = requireNotNull(MediaShortcuts.save(context, show))
        assertNotEquals(a, b)
        assertTrue(MediaWidget.stage(context, a))
        assertFalse(MediaWidget.bind(context, 1, b, manual = true))
        assertTrue(MediaWidget.bind(context, 1, a, manual = true))
        assertNull(MediaWidget.staged(context))
        assertFalse(MediaWidget.bind(context, 1, b))
        assertTrue(MediaWidget.bind(context, 2, b))
        for ((id, expected) in listOf(1 to ask, 2 to show, 3 to channel)) {
            MediaWidget.render(context, id)
            val root = manager.getViewFor(id)
            assertEquals(expected.launcherLabel, root.findViewById<TextView>(R.id.widget_label).text.toString())
            assertTrue(root.performClick())
            val intent = shadowOf(context).nextStartedActivity
            PortalNavigationRequests.receive(intent, context)
            val request = PortalNavigationRequests.pending.value
            PortalNavigationRequests.pending.value = null
            assertEquals(expected, request?.shortcut)
        }
    }
}
