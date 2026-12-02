package com.nikhil.niktv.sports

import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.ui.NikColors
import com.nikhil.niktv.ui.PlaybackFixtureHostActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

/** Opt-in real-provider smoke test. Never included in release validation. */
class FlixQuestLiveDeviceTest {
    @Test fun catalogueAndFirstVideoFrames() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(InstrumentationRegistry.getArguments().getString("allowLiveProviders") == "true")
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".debug") || context.packageName.endsWith(".regression"))
        val repo = FlixQuestLiveRepository(playlist = { context.assets.open("flixquest-live/ganga.m3u").bufferedReader().use { it.readText() } })
        val activity = instrumentation.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PlaybackFixtureHostActivity
        val webResolver = SportsWebResolver(context, "flixquest_live")
        FlixQuestLiveBrowserHost.activity = java.lang.ref.WeakReference(activity)
        val resolver = SportsStreamResolver(repo.transport, webResolver::resolve)
        val outcomes = mutableListOf<String>()
        var rendered = 0
        try {
            for (source in (InstrumentationRegistry.getArguments().getString("sources")?.split(",") ?: listOf("ganga", "abay", "kaveri", "awash"))) {
                try {
                    val channels = repo.channels(SportsCategory(source, source), false)
                    val chosen = when (source) {
                        "ganga" -> channels.firstOrNull { it.title.contains("India Today", true) } ?: channels.first()
                        "abay" -> channels.firstOrNull { it.title.contains("Canal 9", true) } ?: channels.first()
                        "awash" -> channels.firstOrNull { it.title == "ABC USA" } ?: channels.first()
                        else -> channels.first()
                    }
                    val streams = repo.detail(chosen.slug).streams
                    var frame = false
                    var problem = "no frame"
                    for (input in streams.take(2)) {
                        val stream = try { resolver.resolve(input) }
                            catch (_: kotlinx.coroutines.TimeoutCancellationException) { problem = "player resolution timed out"; continue }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { problem = "player resolution failed"; continue }
                        val latch = CountDownLatch(1)
                        instrumentation.runOnMainSync { activity.setContent { MaterialTheme(colorScheme = NikColors) {
                            SportsPlayer(stream, chosen.title, onBack = {}, source = SportsCatalogueSource.FLIXQUEST_LIVE,
                                onVideoFrameRendered = { frame = true; latch.countDown() })
                        } } }
                        latch.await(22, TimeUnit.SECONDS)
                        if (frame) { SystemClock.sleep(1500); break }
                        instrumentation.runOnMainSync { activity.setContent { Text("Checking next feed") } }
                    }
                    if (frame) rendered++
                    outcomes += "$source: ${channels.size} channels; ${chosen.title}; ${if (frame) "VIDEO FRAME RENDERED" else problem}"
                } catch (cancelled: CancellationException) { throw cancelled }
                  catch (failure: Exception) { outcomes += "$source: failed (${failure.javaClass.simpleName})" }
                context.filesDir.resolve("flixquest-live-smoke.txt").writeText(outcomes.joinToString("\n"))
                android.util.Log.i("FlixQuestLiveTest", outcomes.last())
                webResolver.closeLiveRelays()
                instrumentation.runOnMainSync { activity.setContent { Text("Checking Live TV") } }
            }
            val report = outcomes.joinToString("\n")
            context.filesDir.resolve("flixquest-live-smoke.txt").writeText(report)
            android.util.Log.i("FlixQuestLiveTest", report)
            assertTrue(report, rendered > 0)
        } finally { FlixQuestLiveBrowserHost.activity.clear(); webResolver.closeLiveRelays(); instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun openConfiguredLivePortal() = runBlocking {
        check(InstrumentationRegistry.getArguments().getString("allowLiveProviders") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.startActivitySync(Intent(context, com.nikhil.niktv.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val owner = kotlinx.coroutines.withTimeout(30_000) { com.nikhil.niktv.data.UserSyncStore.get(context).selectedScope.first { it != null } }
            ?: error("Choose a viewing profile first")
        com.nikhil.niktv.data.ProfilePortalAccess.setAllowed(context, owner, com.nikhil.niktv.data.ProfilePortalAccess.FLIXQUEST_LIVE, true)
        instrumentation.startActivitySync(Intent(context, FlixQuestLiveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Unit
    }
}
