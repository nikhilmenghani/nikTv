package com.nikhil.niktv.discovery

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.lifecycleScope
import com.nikhil.niktv.R
import com.nikhil.niktv.ui.NikColors
import com.nikhil.niktv.ui.TileActionSheet
import com.nikhil.niktv.ui.TileSheetAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** Each widget points at one private shortcut. Never put playback URLs or profile data in launcher intents. */
class MediaWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            SHORTCUT_ADDED -> Toast.makeText(context, "Shortcut added to Home", Toast.LENGTH_SHORT).show()
            WIDGET_ADDED -> {
                val id = intent.getStringExtra(MediaShortcuts.EXTRA) ?: return
                val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                enqueue {
                    if (bind(context, widgetId, id)) {
                        android.os.Handler(context.mainLooper).post {
                            Toast.makeText(context, "Widget added to Home", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = enqueue {
        ids.forEach { render(context, it) }
    }

    override fun onDeleted(context: Context, ids: IntArray) = enqueue {
        val edit = prefs(context).edit()
        ids.forEach { edit.remove(key(it)) }
        edit.apply()
    }

    private fun enqueue(block: () -> Unit) {
        val pending = goAsync()
        worker.execute { try { block() } finally { pending?.finish() } }
    }

    internal companion object {
        private const val SHORTCUT_ADDED = "com.nikhil.niktv.SHORTCUT_ADDED"
        private const val WIDGET_ADDED = "com.nikhil.niktv.WIDGET_ADDED"
        private const val STAGED = "manual_target"
        private const val CREATED = "manual_created"
        private val worker = Executors.newSingleThreadExecutor()
        private fun component(context: Context) = ComponentName(context, MediaWidget::class.java)
        private fun prefs(context: Context) = context.getSharedPreferences("media_widgets", Context.MODE_PRIVATE)
        private fun key(widgetId: Int) = "widget_$widgetId"

        fun confirmation(context: Context, id: String, widget: Boolean): PendingIntent {
            val intent = Intent(context, MediaWidget::class.java)
                .setAction(if (widget) WIDGET_ADDED else SHORTCUT_ADDED)
                .setData(android.net.Uri.fromParts("niktv-pin", id, null))
                .putExtra(MediaShortcuts.EXTRA, id)
            // Android supplies EXTRA_APPWIDGET_ID only after the launcher accepts the request.
            val flags = when {
                !widget -> PendingIntent.FLAG_IMMUTABLE
                Build.VERSION.SDK_INT >= 31 -> PendingIntent.FLAG_MUTABLE
                else -> 0
            }
            return PendingIntent.getBroadcast(context, 0, intent, flags or PendingIntent.FLAG_ONE_SHOT)
        }

        fun pin(context: Context, id: String, target: MediaShortcut): Boolean {
            if (Build.VERSION.SDK_INT < 26) return false
            return runCatching {
                val extras = Bundle().apply {
                    putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, views(context, target.launcherLabel))
                }
                AppWidgetManager.getInstance(context).requestPinAppWidget(component(context), extras,
                    confirmation(context, id, widget = true))
            }.getOrDefault(false)
        }

        // Only an explicit manual request is offered in the launcher configuration screen.
        fun stage(context: Context, id: String, now: Long = System.currentTimeMillis()) =
            prefs(context).edit().putString(STAGED, id).putLong(CREATED, now).commit()

        fun staged(context: Context, now: Long = System.currentTimeMillis()): String? {
            val store = prefs(context)
            if (now - store.getLong(CREATED, 0L) !in 0L until 600_000L) return null
            return store.getString(STAGED, null)
        }

        fun available(context: Context, widgetId: Int) = widgetId > 0 &&
            AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId)?.provider == component(context) &&
            !prefs(context).contains(key(widgetId))

        @Synchronized
        fun bind(context: Context, widgetId: Int, id: String, manual: Boolean = false): Boolean {
            if (!available(context, widgetId) || MediaShortcuts.read(context, id) == null) return false
            val edit = prefs(context).edit().putString(key(widgetId), id)
            if (manual) {
                if (id != staged(context)) return false
                edit.remove(STAGED).remove(CREATED)
            }
            if (!edit.commit()) return false
            render(context, widgetId)
            return true
        }

        private fun views(context: Context, label: String) =
            RemoteViews(context.packageName, R.layout.media_widget).apply {
                setImageViewResource(R.id.widget_icon, context.applicationInfo.icon)
                setTextViewText(R.id.widget_label, label)
                setContentDescription(R.id.widget_root, label)
            }

        @Synchronized
        fun render(context: Context, widgetId: Int) {
            val id = prefs(context).getString(key(widgetId), null)
            val target = id?.let { MediaShortcuts.read(context, it) }
            val layout = views(context, target?.launcherLabel ?: context.getString(R.string.widget_setup))
            val intent = if (id != null && target != null) MediaShortcuts.launchIntent(context, id)
                else Intent(context, MediaWidgetSetup::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            layout.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, widgetId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            AppWidgetManager.getInstance(context).updateAppWidget(widgetId, layout)
        }
    }
}

/** Manual placement through Home > Widgets. The launcher must own an unconfigured NikTV widget. */
class MediaWidgetSetup : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        val reply = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, reply)
        lifecycleScope.launch {
            val selection = withContext(Dispatchers.IO) {
                if (!MediaWidget.available(this@MediaWidgetSetup, widgetId)) return@withContext null
                val id = MediaWidget.staged(this@MediaWidgetSetup)
                id to id?.let { MediaShortcuts.read(this@MediaWidgetSetup, it) }
            } ?: return@launch finish()
            val (id, target) = selection
            setContent {
                MaterialTheme(colorScheme = NikColors) {
                    TileActionSheet(target?.launcherLabel ?: getString(R.string.widget_help),
                        heading = getString(R.string.widget_name), close = { finish() }) {
                        if (id != null && target != null) {
                            TileSheetAction("Add widget", Icons.Default.Widgets, preferredEntry = true) {
                                confirm(widgetId, id, reply)
                            }
                        } else TileSheetAction("Got it", null, preferredEntry = true) { finish() }
                    }
                }
            }
        }
    }

    private var saving = false
    private fun confirm(widgetId: Int, id: String, reply: Intent) {
        if (saving) return
        saving = true
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { MediaWidget.bind(this@MediaWidgetSetup, widgetId, id, manual = true) }
            if (saved) setResult(RESULT_OK, reply)
            else Toast.makeText(this@MediaWidgetSetup, R.string.widget_help, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
