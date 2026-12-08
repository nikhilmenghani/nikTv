package com.nikhil.niktv.data

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class PlaybackCleanupDeviceTest {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun androidBackFromAlternatePlayerReturnsToDetailsWithoutFinishingActivity() = kotlinx.coroutines.runBlocking {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        check(context.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        com.nikhil.niktv.ui.PlaybackEngineFixtureTest().FixtureServer().use { server ->
            val source = AlternateStream("back-fixture", "Fixture", "${server.base}/movie.mp4",
                mapOf("Cookie" to "guest=fixture", "Origin" to "https://catalogue.invalid"), "mp4", 1080)
            val lease = AlternateHeaderPlaybackLease.open(source)
            val host = ins.startActivitySync(android.content.Intent(context, com.nikhil.niktv.ui.PlaybackFixtureHostActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)) as com.nikhil.niktv.ui.PlaybackFixtureHostActivity
            val frames = AtomicInteger()
            val returned = java.util.concurrent.atomic.AtomicBoolean()
            try {
                ins.runOnMainSync { host.setContent {
                    androidx.compose.material3.MaterialTheme(colorScheme = com.nikhil.niktv.ui.NikColors) {
                        var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
                        if (open) com.nikhil.niktv.ui.PlayerScreen(
                            com.nikhil.niktv.model.PlayingMedia(com.nikhil.niktv.model.MediaItem("back", "Back fixture", null, null),
                                lease.url, com.nikhil.niktv.model.CatalogType.MOVIES, playWhenReady = false, playbackFormat = "mp4"),
                            { lease.close(); returned.set(true); open = false }, {}, {}, {}, {}, {}, { _, _, _ -> },
                            playbackEngine = com.nikhil.niktv.model.PlaybackEngine.MEDIA3,
                            onVideoFrameRendered = { frames.incrementAndGet() }, controlsTimeoutSeconds = 0, startFullscreen = true)
                        else androidx.compose.material3.Text("Returned to media details")
                    }
                } }
                val deadline = android.os.SystemClock.uptimeMillis() + 12_000
                while (frames.get() == 0 && android.os.SystemClock.uptimeMillis() < deadline) Thread.sleep(40)
                assertTrue("Local alternate media renders", frames.get() > 0)
                repeat(2) {
                    if (!returned.get()) {
                        ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                        Thread.sleep(250)
                    }
                }
                assertTrue("Android Back returns to the caller", returned.get())
                assertFalse("Activity is not finished", host.isFinishing)
            } finally { lease.close(); ins.runOnMainSync { host.finish() } }
        }
    }
    @Test fun closingAlternatePlaybackOnBackNeverClosesNetworkOnMainOrWaitsForIt() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val started = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val thread = AtomicReference<Thread>()
        val closes = AtomicInteger()
        val network = object : AbibliHttp {
            override fun guest(video: String, client: String): AbibliGuest = error("No provider calls permitted")
            override fun get(url: HttpUrl, client: String, range: String?, head: Boolean): AbibliResponse = error("No provider calls permitted")
            override fun close() {
                thread.set(Thread.currentThread()); closes.incrementAndGet(); started.countDown()
                allowFinish.await(3, TimeUnit.SECONDS); finished.countDown()
            }
        }
        val lease = AbibliPlaybackLease(AbibliPlaybackSpec("ABC123"), "fixture",
            AbibliGuest("$ABIBLI_API/master.txt".toHttpUrl(), Long.MAX_VALUE), network, System::currentTimeMillis)
        try {
            ins.runOnMainSync { lease.close(); lease.close() }
            assertTrue("Cleanup begins", started.await(2, TimeUnit.SECONDS))
            assertNotSame("HTTPS cleanup cannot run on UI thread", Looper.getMainLooper().thread, thread.get())
            assertEquals("Closing twice is safe", 1, closes.get())
            assertEquals("Back returns before blocked network cleanup", 1L, finished.count)
        } finally { allowFinish.countDown(); lease.close() }
        assertTrue("Cleanup survives the navigation callback", finished.await(2, TimeUnit.SECONDS))
    }
}
