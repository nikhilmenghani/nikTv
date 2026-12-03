package com.nikhil.niktv.torrent

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.ui.NikColors
import com.nikhil.niktv.ui.PlaybackFixtureHostActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TorrentDescriptorDeviceTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext
    private fun descriptor(): ByteArray {
        fun b(value: Any): ByteArray = when (value) {
            is String -> "${value.toByteArray().size}:$value".toByteArray()
            is Long -> "i${value}e".toByteArray()
            is ByteArray -> "${value.size}:".toByteArray() + value
            is List<*> -> "l".toByteArray() + value.fold(byteArrayOf()) { out, item -> out + b(item!!) } + "e".toByteArray()
            is Map<*, *> -> "d".toByteArray() + value.entries.sortedBy { it.key.toString() }.fold(byteArrayOf()) { out, row -> out + b(row.key!!) + b(row.value!!) } + "e".toByteArray()
            else -> error("Invalid fixture")
        }
        return b(mapOf("info" to mapOf("name" to "Fixture", "piece length" to 16384L, "pieces" to ByteArray(20),
            "files" to listOf(mapOf("length" to 20L, "path" to listOf("episode1.mp4")), mapOf("length" to 20L, "path" to listOf("episode2.mkv"))))))
    }
    @Test fun contentFileImportsOnceAndFeedsProductionDescriptorPathWithoutTrackers() = runBlocking {
        check(context.packageName.endsWith(".regression"))
        val directory = File(context.filesDir, "torrent_downloads").apply { mkdirs() }
        val original = File(directory, "import-test.torrent").apply { writeBytes(descriptor()) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", original)
        val incoming = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/x-bittorrent")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertEquals(uri, TorrentDescriptorStore.incoming(incoming))
        val handlers = context.packageManager.queryIntentActivities(incoming.setPackage(context.packageName), 0)
        assertTrue("File explorer can resolve NikTV for torrent files", handlers.any { it.activityInfo.name == TorrentActivity::class.java.name })
        val source = TorrentDescriptorStore.import(context, uri)
        assertEquals(source, TorrentDescriptorStore.import(context, uri))
        assertTrue(TorrentDescriptorStore.owns(context, source))
        original.delete()
        val engine = TorrentStreamEngine(context, TorrentEngineOptions(discovery = false))
        try {
            val files = engine.prepare(source)
            assertEquals(listOf("episode1.mp4", "episode2.mkv"), files.map { it.name.substringAfterLast('/') })
        } finally { engine.closeAndAwait() }
    }
    @Test fun invalidContentAndUnownedLocalFilesAreRejected() = runBlocking {
        val directory = File(context.filesDir, "torrent_downloads").apply { mkdirs() }
        val wrong = File(directory, "invalid.torrent").apply { writeText("Not torrent metadata") }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", wrong)
        try { TorrentDescriptorStore.import(context, uri); fail("Invalid file must fail before discovery") }
        catch (expected: IllegalArgumentException) { assertTrue(expected.message!!.contains("valid .torrent")) }
        wrong.writeBytes(ByteArray(TorrentDescriptorStore.MAX_BYTES + 1))
        try { TorrentDescriptorStore.import(context, uri); fail("Oversized descriptors must be rejected") }
        catch (expected: IllegalArgumentException) { assertTrue(expected.message!!.contains("too large")) }
        wrong.writeText("Not torrent metadata")
        assertNull(TorrentDescriptorStore.incoming(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://fixture.invalid/movie.torrent"))))
        assertFalse(TorrentDescriptorStore.owns(context, wrong.toURI().toString()))
        val engine = TorrentStreamEngine(context, TorrentEngineOptions(discovery = false))
        try { engine.prepare(wrong.toURI().toString()); fail("Unowned private paths must not be accepted") }
        catch (expected: java.io.IOException) { assertTrue(expected.message!!.contains("Browse file")) }
        finally { engine.closeAndAwait(); wrong.delete() }
    }
    @Test fun browseActionHasStableDpadFocusAndDoesNotOpenKeyboard() {
        check(context.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host = ins.startActivitySync(Intent(context, PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        var browsed = 0
        fun find(n: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
            return null
        }
        fun focused(): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            return generateSequence(find(ins.uiAutomation.rootInActiveWindow, "Browse file")) { it.parent }.any { it.isFocused }
        }
        try {
            ins.runOnMainSync { host.setContent { MaterialTheme(colorScheme = NikColors) { TorrentOpenDialog({}, { browsed++ }, {}) } } }
            val until = SystemClock.uptimeMillis() + 6000
            while (!focused() && SystemClock.uptimeMillis() < until) SystemClock.sleep(40)
            assertTrue("Browse is initial D-pad target", focused())
            var imeVisible = false
            ins.runOnMainSync { imeVisible = androidx.core.view.ViewCompat.getRootWindowInsets(host.window.decorView)
                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true }
            assertFalse("Opening the torrent dialog does not activate the keyboard", imeVisible)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER); ins.waitForIdleSync()
            assertEquals(1, browsed); assertTrue("Picker cancellation leaves Browse mounted", focused())
            val bitmap = checkNotNull(ins.uiAutomation.takeScreenshot())
            File(context.getExternalFilesDir(null), "torrent-open-file-focus.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        } finally { ins.runOnMainSync { host.finish() } }
    }
}
