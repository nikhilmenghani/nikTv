package com.nikhil.niktv.data

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class BackupActivityLogTest {
    private val context get() = RuntimeEnvironment.getApplication()
    @Before fun reset() { context.getSharedPreferences("backup_activity", 0).edit().clear().commit() }

    @Test fun recordsOutcomeAndTimestampAndReplaysHistoryToViewer() = runBlocking {
        val start = System.currentTimeMillis()
        assertEquals(3, BackupActivityLog.track(context, "Catalog restore", success = { "Merged $it snapshots" }) { 3 })
        val events = BackupActivityLog.observe(context).first()
        assertEquals(listOf("Completed", "Started"), events.map { it.status })
        assertEquals("Merged 3 snapshots", events.first().detail)
        assertTrue(events.all { it.timestamp >= start })
        assertEquals(events, BackupActivityLog.read(context))
    }

    @Test fun failedAndCancelledOperationsAreNeverReportedAsCompleted() = runBlocking {
        try { BackupActivityLog.track(context, "Export") { throw java.io.IOException("https://host/user/password") } }
        catch (_: java.io.IOException) { }
        assertEquals("Failed", BackupActivityLog.read(context).first().status)
        assertFalse(BackupActivityLog.read(context).first().detail.contains("password"))
        try { BackupActivityLog.track(context, "Restore") { throw CancellationException() } }
        catch (_: CancellationException) { }
        assertEquals("Cancelled", BackupActivityLog.read(context).first().status)
        assertFalse(BackupActivityLog.read(context).any { it.status == "Completed" })
    }

    @Test fun boundedLogKeepsNewestEventsAndDoesNotRetainSensitiveExceptionMessages() {
        repeat(125) { BackupActivityLog.record(context, "Backup $it", "Queued") }
        val events = BackupActivityLog.read(context)
        assertEquals(100, events.size)
        assertEquals("Backup 124", events.first().operation)
        assertEquals("Backup 25", events.last().operation)
        val message = BackupActivityLog.failureSummary(IllegalStateException("GitHub 403 https://private/token-secret"))
        assertTrue(message.contains("403"))
        assertFalse(message.contains("token-secret"))
    }

    @Test fun observerDecodesInitialAndChangedHistoryOffCallbackThreadAndUnregisters() = runBlocking {
        val base = context.getSharedPreferences("backup_activity", 0)
        val reads = CopyOnWriteArrayList<Thread>()
        val listener = AtomicReference<SharedPreferences.OnSharedPreferenceChangeListener?>()
        val unregistered = AtomicInteger()
        val monitored = object : SharedPreferences by base {
            override fun getString(key: String?, default: String?): String? {
                if (key == "events") reads += Thread.currentThread()
                return base.getString(key, default)
            }
            override fun registerOnSharedPreferenceChangeListener(value: SharedPreferences.OnSharedPreferenceChangeListener) {
                listener.set(value)
            }
            override fun unregisterOnSharedPreferenceChangeListener(value: SharedPreferences.OnSharedPreferenceChangeListener) {
                assertSame(listener.getAndSet(null), value)
                unregistered.incrementAndGet()
            }
        }
        val wrapped = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = monitored
        }
        val snapshots = Channel<List<BackupActivityEntry>>(Channel.UNLIMITED)
        val collector = launch { BackupActivityLog.observe(wrapped).collect { snapshots.send(it) } }
        try {
            withTimeout(5000) { assertTrue(snapshots.receive().isEmpty()) }
            assertNotNull(listener.get())
            base.edit().putString("events", """[{"id":"changed","timestamp":1,"operation":"Restore","status":"Completed"}]""").commit()
            val callbackThread = Thread.currentThread()
            listener.get()!!.onSharedPreferenceChanged(monitored, "events")
            val changed = withTimeout(5000) { snapshots.receive() }
            assertEquals("Restore", changed.single().operation)
            assertEquals(2, reads.size)
            assertTrue("Initial and callback-triggered decodes must run on IO", reads.none { it === callbackThread })
        } finally {
            collector.cancel()
            collector.join()
            withTimeout(5000) { while (unregistered.get() != 1) delay(10) }
            assertNull(listener.get())
            snapshots.close()
        }
    }

}
