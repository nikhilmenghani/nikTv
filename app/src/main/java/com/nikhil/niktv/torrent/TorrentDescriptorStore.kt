package com.nikhil.niktv.torrent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.frostwire.jlibtorrent.TorrentInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Keep granted descriptors locally so retries never depend on another app's temporary URI grant. */
internal object TorrentDescriptorStore {
    const val MAX_BYTES = 8 * 1024 * 1024
    private val name = Regex("[a-f0-9]{64}\\.torrent")
    private fun root(context: Context) = File(context.filesDir, "torrent_descriptors").canonicalFile

    fun incoming(intent: Intent): Uri? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        else -> null
    }?.takeIf { it.scheme?.lowercase() in setOf("content", "file") }

    suspend fun import(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        require(uri.scheme?.lowercase() in setOf("content", "file")) { "Choose a downloaded .torrent file." }
        if (uri.scheme == "file") {
            val input = File(requireNotNull(uri.path)).canonicalFile
            require(input.path.startsWith("/storage/") || input.path.startsWith("/mnt/media_rw/")) {
                "Open the torrent using your file explorer's Share or Open with action."
            }
        }
        val bytes = requireNotNull(context.contentResolver.openInputStream(uri)) { "The torrent file could not be opened. Choose it again." }.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_BYTES) { "The torrent file is too large (maximum 8 MB)." }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        require(bytes.isNotEmpty()) { "This torrent file is empty." }
        // Parsing metadata does not start discovery or contact trackers/peers.
        require(runCatching {
            val metadata = TorrentInfo(bytes)
            synchronized(metadata) { metadata.files().numFiles() > 0 }
        }.getOrDefault(false)) { "This is not a valid .torrent file." }
        currentCoroutineContext().ensureActive()
        val directory = root(context).apply { mkdirs() }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val destination = File(directory, "$hash.torrent")
        if (!destination.isFile) {
            val temporary = File.createTempFile("import-", ".tmp", directory)
            try {
                temporary.writeBytes(bytes)
                currentCoroutineContext().ensureActive()
                check(temporary.renameTo(destination) || destination.isFile) { "Could not save the torrent file. Check available storage." }
            } finally { temporary.delete() }
        }
        destination.toURI().toString()
    }

    fun owns(context: Context, source: String): Boolean = runCatching {
        val uri = Uri.parse(source)
        if (uri.scheme != "file") return false
        val file = File(requireNotNull(uri.path)).canonicalFile
        file.parentFile == root(context) && name.matches(file.name) && file.isFile
    }.getOrDefault(false)
}
