package com.nikhil.niktv.torrent

import android.app.Application
import android.app.Notification
import androidx.core.app.NotificationCompat
import com.nikhil.niktv.data.UserScope
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE, qualifiers = "en-rUS")
class TorrentDownloadNotificationTest {
    private val total = 4_790_000_000L

    private val first = TorrentDownloadJob("a", "movie", "Fixture", "source-a", 0, "movie.mkv", total,
        UserScope("account", "profile"), createdAtMillis = 1_700_000_000_000L)

    private fun notification(bytes: Long?, size: Long = total, waiting: Boolean = false,
        job: TorrentDownloadJob = first): Notification {
        val context = RuntimeEnvironment.getApplication()
        return NotificationCompat.Builder(context, "test")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .torrentDownloadProgress(context, job.copy(sizeBytes = size), bytes, waiting, seeders = 8, leechers = 3)
            .build()
    }

    @Test fun concurrentSourcesKeepTheirQueueOrderAcrossAlternatingUpdates() {
        val second = first.copy(id = "b", source = "source-b", createdAtMillis = first.createdAtMillis + 1)
        val a = notification(null, waiting = true)
        val b = notification(null, waiting = true, job = second)
        assertTrue(b.sortKey < a.sortKey)
        for (job in listOf(first, second, first, second)) {
            val updated = notification(if (job == first) total / 2 else total / 4, job = job)
            assertEquals(job.createdAtMillis, updated.`when`)
            assertEquals(if (job == first) a.sortKey else b.sortKey, updated.sortKey)
            assertEquals(if (job == first) 5000 else 2500, updated.extras.getInt(Notification.EXTRA_PROGRESS))
        }
        assertNotEquals(a.sortKey, notification(0, job = second.copy(createdAtMillis = first.createdAtMillis)).sortKey)
    }

    @Test fun onlyPendingOrUnknownSizeUsesMovingIndicator() {
        for (pending in listOf(notification(null), notification(0, waiting = true), notification(0, size = 0))) {
            assertTrue(pending.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        }
        val started = notification(0).extras
        assertFalse(started.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals(0, started.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test fun subPercentTransferUsesByteProgressInCollapsedAndExpandedNotification() {
        val extras = notification(5_250_000).extras
        assertFalse(extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals(10_000, extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(11, extras.getInt(Notification.EXTRA_PROGRESS))
        val status = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(status, status.endsWith("0.11%"))
        val expanded = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        assertTrue(expanded, expanded.startsWith(status) && expanded.contains("8 seeders · 3 leechers"))
    }

    @Test fun resumedTransferUsesSavedBytesAndDoesNotRoundUpToCompletion() {
        for ((bytes, level) in listOf(1L to 1, total * 46 / 100 to 4600, total - 1 to 9999, total to 10000)) {
            val extras = notification(bytes).extras
            assertEquals(level, extras.getInt(Notification.EXTRA_PROGRESS))
            assertFalse(extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        }
    }
}
