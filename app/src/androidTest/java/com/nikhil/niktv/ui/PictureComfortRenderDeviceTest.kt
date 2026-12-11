package com.nikhil.niktv.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as Pixel
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.nikhil.niktv.discovery.*
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

/** Real shared overlays/header, local artwork only; never loads a provider or a player. */
class PictureComfortRenderDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private fun await(message: String, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        while (!test() && SystemClock.uptimeMillis() < end) SystemClock.sleep(40)
        assertTrue(message, test())
    }
    private fun fixture(test: (ComponentActivity) -> Unit) {
        check(ins.targetContext.packageName.endsWith(".regression"))
        val host = ins.startActivitySync(Intent(ins.targetContext, PortraitFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as ComponentActivity
        try { test(host) } finally { ins.runOnMainSync { host.finish() } }
    }
    private fun pixel(rect: Rect, y: Float = .5f): Int {
        val shot = requireNotNull(ins.uiAutomation.takeScreenshot())
        return try { shot.getPixel((rect.left + rect.width * .22f).toInt(), (rect.top + rect.height * y).toInt()) }
        finally { shot.recycle() }
    }
    private fun stableGlassPixels(rect: Rect): Pair<Int, Int> {
        var previous: Pair<Int, Int>? = null
        var consecutive = 0
        var current = 0 to 0
        await("Native header pixels have finished their activity transition") {
            current = pixel(rect, .3f) to pixel(rect, .7f)
            consecutive = if (current == previous) consecutive + 1 else 1
            previous = current
            consecutive >= 4
        }
        return current
    }
    @Test fun blueLightWarmsWhiteAndDimmingStillControlsTheFinalImage() = fixture { host ->
        val profile = mutableStateOf(recommendedVideoAppearanceProfiles().first { it.id == "custom" })
        val bounds = AtomicReference(Rect.Zero)
        ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
            Box(Modifier.fillMaxSize().background(Color.White).onGloballyPositioned { bounds.set(it.boundsInWindow()) }) {
                VideoAppearanceOverlay(profile.value)
            }
        } } }
        await("Unfiltered reference is white") { !bounds.get().isEmpty && Pixel.blue(pixel(bounds.get())) > 245 }
        ins.runOnMainSync { profile.value = profile.value.copy(blueLight = 1f) }
        await("Shared blue-light filter visibly reduces blue relative to red") {
            val p = pixel(bounds.get()); Pixel.red(p) > Pixel.green(p) && Pixel.green(p) > Pixel.blue(p) && Pixel.blue(p) < 190
        }
        NavigationAuditEvidence.capture("blue-light-filter-preview")
        ins.runOnMainSync { profile.value = profile.value.copy(dimming = 1f) }
        await("Full dimming remains black even with the filter enabled") { Pixel.red(pixel(bounds.get())) < 3 }
        ins.runOnMainSync { profile.value = profile.value.copy(blueLight = 0f, dimming = 0f) }
        await("Disabling controls restores the unfiltered picture") { Pixel.blue(pixel(bounds.get())) > 245 }
    }

    @Test fun phoneHeaderGlassDoesNotSplitWhenTheHeroEdgePassesThroughIt() = fixture { host ->
        val file = File(ins.targetContext.cacheDir, "glass-header-fixture.png")
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Pixel.MAGENTA)
            file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }; recycle()
        }
        val search = AtomicReference(Rect.Zero)
        val shift = mutableIntStateOf(0)
        val frames = AtomicInteger()
        ins.setInTouchMode(true)
        ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) {
            val moving = remember { { val b = search.get(); if (shift.intValue == 0) Rect(0f, 0f, 2000f, 3000f)
                else Rect(0f, -1000f, 2000f, b.center.y) } }
            Box(Modifier.fillMaxSize().background(Color.Black).drawWithContent {
                shift.intValue; drawContent(); frames.incrementAndGet()
            }) {
                CompositionLocalProvider(LocalMobileGlassArtwork provides file.absolutePath,
                    LocalMobileGlassMovingBounds provides moving) {
                    PortalPhoneHeader {
                        DiscoveryAction("Search", Icons.Default.Search, iconOnly = true,
                            modifier = Modifier.onGloballyPositioned { search.set(it.boundsInWindow()) }, onClick = {})
                        DiscoveryAction("Options", Icons.Default.MoreVert, iconOnly = true, onClick = {})
                    }
                }
            }
        } } }
        await("Production phone header is drawn") { !search.get().isEmpty && frames.get() > 0 }
        val (beforeTop, beforeBottom) = stableGlassPixels(search.get())
        NavigationAuditEvidence.capture("header-glass-before-scroll")
        val beforeFrame = frames.get()
        ins.runOnMainSync { shift.intValue = 1; host.window.decorView.postInvalidateOnAnimation() }
        await("Updated hero position is drawn") { frames.get() > beforeFrame }
        ins.waitForIdleSync()
        val (afterTop, afterBottom) = stableGlassPixels(search.get())
        assertEquals("Scrolling cannot introduce an artwork band in header glass", beforeTop, afterTop)
        assertEquals("Both halves retain the same neutral glass treatment", beforeBottom, afterBottom)
        NavigationAuditEvidence.capture("header-glass-after-scroll")
    }
}
