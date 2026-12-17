package com.nikhil.niktv.torrent

import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** App-private stream pieces, separate from permanent offline videos and worker partials. */
internal object TorrentStreamCache {
    private const val QUOTA = 2L * 1024 * 1024 * 1024
    private const val MAX_AGE = 7L * 24 * 60 * 60 * 1000
    private val lock = Any()
    private val active = mutableSetOf<String>()
    private val entryName = Regex("[0-9a-f]{64}_(v1_[0-9a-f]{40}|v2_[0-9a-f]{64})")

    internal class Lease internal constructor(val directory: File, internal val manifest: File, internal val key: String) {
        internal var discard = false
    }

    internal data class Entry(val id: String, val names: List<String>, val bytes: Long, val inUse: Boolean)

    private fun ownerHash(owner: String) = MessageDigest.getInstance("SHA-256")
        .digest(owner.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Only a person's own hash-prefixed directories are visible or eligible for cleanup. */
    fun entries(context: Context, owner: String): List<Entry> = synchronized(lock) {
        val root = File(context.filesDir, "torrent_stream_cache").canonicalFile
        val prefix = ownerHash(owner) + "_"
        root.listFiles().orEmpty().filter {
            it.isDirectory && it.name.startsWith(prefix) && entryName.matches(it.name) &&
                it.canonicalFile.parentFile == root && it.canonicalFile.name == it.name
        }.sortedByDescending { it.lastModified() }.map { directory ->
            val files = read(File(root, "${directory.name}.json"))?.optJSONObject("files")
            Entry(directory.name, files?.keys()?.asSequence()?.map { it.substringAfterLast('/').substringAfterLast('\\') }?.toList().orEmpty(),
                allocatedBytes(directory), directory.canonicalPath in active)
        }
    }

    // Only move an inactive payload to a worker. A live reader always keeps
    // its own path and the explicitly requested download gets a verified copy.
    fun cachedFile(context: Context, job: TorrentDownloadJob, take: Boolean = false): File? = synchronized(lock) {
        val id = job.streamCacheKey ?: return null
        val owner = "${job.owner.accountId}|${job.owner.profileId}"
        require(entryName.matches(id) && id.startsWith(ownerHash(owner) + "_"))
        val root = File(context.filesDir, "torrent_stream_cache").canonicalFile
        val dir = File(root, id).canonicalFile
        require(dir.parentFile == root && dir.name == id)
        val file = File(dir, job.fileName).canonicalFile
        require(file.path.startsWith(dir.path + File.separator))
        if (!file.isFile) return null
        if (!take) return file
        check(dir.path !in active) { "This stream is still open." }
        val partial = File(context.filesDir, "torrent_partial/${job.id}").canonicalFile
        val target = File(partial, job.fileName).canonicalFile
        require(target.path.startsWith(partial.path + File.separator))
        target.parentFile?.mkdirs()
        check(!target.exists() && file.renameTo(target))
        target
    }

    // Keep the native reader's path stable until shutdown. Journal the transfer
    // first so eviction after a process restart can finish the same atomic move.
    private val outputPattern = Regex("[0-9a-f-]{36}[.][a-z0-9]{1,12}")

    fun promote(context: Context, job: TorrentDownloadJob, verified: File) = synchronized(lock) {
        require(verified.canonicalFile == cachedFile(context, job) && verified.length() == job.sizeBytes)
        require(outputPattern.matches(job.outputName))
        val root = File(context.filesDir, "torrent_stream_cache")
        val manifest = File(root, "${job.streamCacheKey}.json")
        val metadata = checkNotNull(read(manifest))
        val pending = metadata.optJSONObject("pending") ?: JSONObject()
        check(pending.optString(job.fileName, job.outputName) == job.outputName)
        metadata.put("pending", pending.put(job.fileName, job.outputName))
        write(manifest, metadata)
        check(read(manifest)?.optJSONObject("pending")?.optString(job.fileName) == job.outputName)
        val dir = File(root, requireNotNull(job.streamCacheKey))
        if (dir.canonicalPath !in active) finishPromotions(dir)
    }

    fun cancelPromotion(context: Context, job: TorrentDownloadJob) = synchronized(lock) {
        val key = job.streamCacheKey ?: return@synchronized
        require(entryName.matches(key))
        val manifest = File(context.filesDir, "torrent_stream_cache/$key.json")
        val metadata = read(manifest) ?: return@synchronized
        val pending = metadata.optJSONObject("pending") ?: return@synchronized
        if (pending.optString(job.fileName) == job.outputName) {
            pending.remove(job.fileName)
            write(manifest, metadata)
            check(read(manifest)?.optJSONObject("pending")?.has(job.fileName) != true)
        }
    }

    fun offlineFile(context: Context, job: TorrentDownloadJob): File? = synchronized(lock) {
        val output = File(context.filesDir, "torrent_downloads/${job.outputName}")
        fun complete() = output.takeIf { it.isFile && it.length() == job.sizeBytes }
        complete()?.let { return it }
        val cached = cachedFile(context, job) ?: return null
        val dir = File(context.filesDir, "torrent_stream_cache/${job.streamCacheKey}")
        val metadata = read(File(dir.parentFile, "${dir.name}.json"))
        if (metadata?.optJSONObject("pending")?.optString(job.fileName) != job.outputName) return null
        if (dir.canonicalPath !in active && finishPromotions(dir)) return complete()
        cached.takeIf { it.length() == job.sizeBytes }
    }

    // False protects an outstanding move from cleanup and new native writers.
    private fun finishPromotions(dir: File): Boolean {
        val manifest = File(dir.parentFile, "${dir.name}.json")
        val metadata = read(manifest) ?: return true
        val pending = metadata.optJSONObject("pending") ?: return true
        if (pending.length() == 0) return true
        val downloads = File(requireNotNull(dir.parentFile?.parentFile), "torrent_downloads")
        downloads.mkdirs()
        for (name in pending.keys().asSequence().toList()) {
            val outputName = pending.optString(name)
            if (!outputPattern.matches(outputName)) continue
            val target = File(downloads, outputName)
            val source = File(dir, name).canonicalFile
            if (!source.path.startsWith(dir.canonicalPath + File.separator)) continue
            val size = metadata.optJSONObject("files")?.optLong(name, -1) ?: -1
            if (size <= 0) continue
            if (source.isFile && source.length() == size && !target.exists()) source.renameTo(target)
            if (target.isFile && target.length() == size) pending.remove(name)
        }
        write(manifest, metadata)
        return pending.length() == 0
    }

    /** Older builds retained only the swarm and leaf name. Never delete an
     * entire season pack for one episode or guess between ambiguous names. */
    fun clearPlayedFile(context: Context, owner: String, hash: String, name: String, size: Long) = synchronized(lock) {
        val version = when (hash.length) { 40 -> "v1"; 64 -> "v2"; else -> return@synchronized }
        val key = "${ownerHash(owner)}_${version}_$hash"
        if (!entryName.matches(key)) return@synchronized
        val root = File(context.filesDir, "torrent_stream_cache").canonicalFile
        val dir = File(root, key).canonicalFile
        if (dir.parentFile != root || dir.name != key || dir.path in active || !finishPromotions(dir)) return@synchronized
        val manifest = File(root, "$key.json")
        val metadata = read(manifest) ?: return@synchronized
        val files = metadata.optJSONObject("files") ?: return@synchronized
        val path = files.keys().asSequence().filter { files.optLong(it) == size &&
            (it == name || it.substringAfterLast('/') == name) }.singleOrNull() ?: return@synchronized
        val video = File(dir, path).canonicalFile
        if (!video.path.startsWith(dir.path + File.separator)) return@synchronized
        check(!video.exists() || (video.isFile && video.delete())) { "Unable to remove the cached video." }
        files.remove(path)
        if (files.length() == 0) clearEntry(context, owner, key) else write(manifest, metadata)
        Unit
    }

    fun clearEntry(context: Context, owner: String, id: String): Boolean = synchronized(lock) {
        require(entryName.matches(id) && id.startsWith(ownerHash(owner) + "_")) { "This stream belongs to another profile." }
        val root = File(context.filesDir, "torrent_stream_cache").canonicalFile
        val directory = File(root, id).canonicalFile
        require(directory.parentFile == root && directory.name == id) { "Unsafe stream cache path." }
        if (directory.path in active || !finishPromotions(directory)) return false
        check(!directory.exists() || deleteCacheTree(directory)) { "Could not clear this stream." }
        File(root, "$id.json").delete()
        true
    }

    fun acquire(context: Context, owner: String, nativeHash: String): Lease? = synchronized(lock) {
        require(owner.isNotBlank() && owner.length <= 4096)
        require(Regex("v1_[0-9a-f]{40}|v2_[0-9a-f]{64}").matches(nativeHash))
        val ownerHash = ownerHash(owner)
        val root = File(context.filesDir, "torrent_stream_cache").apply { mkdirs() }.canonicalFile
        val key = "${ownerHash}_$nativeHash"
        prune(root, key)
        val directory = File(root, key).canonicalFile
        check(directory.parentFile == root)
        if (directory.path in active || !finishPromotions(directory)) return null // A second engine must never mutate a live directory.
        val manifest = File(root, "$key.json")
        val saved = read(manifest)
        if (directory.exists() && saved?.optString("key") != key) {
            directory.deleteRecursively()
            manifest.delete()
        }
        check(directory.isDirectory || directory.mkdir()) { "Could not create stream cache" }
        active.add(directory.path)
        write(manifest, saved?.takeIf { it.optString("key") == key } ?: JSONObject().put("key", key))
        directory.setLastModified(System.currentTimeMillis())
        Lease(directory, manifest, key)
    }

    /** Native infohash verification is authoritative; this also rejects stale file metadata. */
    fun select(lease: Lease, video: TorrentVideoFile) = synchronized(lock) {
        val metadata = read(lease.manifest) ?: JSONObject().put("key", lease.key)
        val files = metadata.optJSONObject("files") ?: JSONObject()
        if (files.has(video.name) && files.optLong(video.name) != video.sizeBytes) {
            lease.discard = true
            throw java.io.IOException("Saved stream cache does not match this video. Please play it again.")
        }
        while (files.length() >= 32 && !files.has(video.name)) files.remove(files.keys().next())
        metadata.put("files", files.put(video.name, video.sizeBytes))
        write(lease.manifest, metadata)
    }

    /** Called only after the owning native session and disk workers have stopped. */
    fun release(lease: Lease) = synchronized(lock) {
        active.remove(lease.directory.path)
        if (!finishPromotions(lease.directory)) return@synchronized
        if (lease.discard) {
            lease.directory.deleteRecursively(); lease.manifest.delete()
        } else {
            lease.directory.setLastModified(System.currentTimeMillis())
        }
        prune(requireNotNull(lease.directory.parentFile), lease.key)
    }

    fun clearInactive(context: Context): Long = synchronized(lock) {
        val root = File(context.filesDir, "torrent_stream_cache").canonicalFile
        var removed = 0L
        root.listFiles().orEmpty().filter { it.isDirectory && entryName.matches(it.name) && it.canonicalFile.parentFile == root }
            .filter { it.canonicalPath !in active && finishPromotions(it) }.forEach { entry ->
                val bytes = allocatedBytes(entry)
                if (entry.deleteRecursively()) { removed += bytes; File(root, "${entry.name}.json").delete() }
            }
        removed
    }

    // Keep a single recent stream playable even when it alone exceeds the cache
    // budget. An empty lease (e.g. metadata lookup) must not evict that stream.
    internal fun shouldEvict(total: Long, age: Long, retained: Boolean) =
        age > MAX_AGE || (!retained && total > QUOTA)

    private fun prune(root: File, preferredKey: String) {
        val now = System.currentTimeMillis()
        val entries = root.listFiles().orEmpty().filter {
            it.isDirectory && entryName.matches(it.name) && it.canonicalFile.parentFile == root
        }.filter { it.canonicalPath in active || finishPromotions(it) }.sortedBy { it.lastModified() }
        val sizes = entries.associateWith(::allocatedBytes)
        val retained = entries.firstOrNull { it.name == preferredKey && sizes.getValue(it) > 0 }
            ?: entries.lastOrNull { it.canonicalPath !in active && sizes.getValue(it) > 0 }
        var total = sizes.values.sum()
        for (entry in entries) {
            if (entry.canonicalPath in active) continue
            if (!shouldEvict(total, now - entry.lastModified(), entry == retained)) continue
            val bytes = sizes.getValue(entry)
            if (entry.deleteRecursively()) {
                File(root, "${entry.name}.json").delete()
                total = (total - bytes).coerceAtLeast(0)
            }
        }
    }

    private fun read(file: File): JSONObject? = runCatching {
        if (!file.isFile || file.length() > 512 * 1024) return null
        JSONObject(AtomicFile(file).openRead().bufferedReader().use { it.readText() })
    }.getOrNull()

    private fun write(file: File, value: JSONObject) {
        // A cache index is optional when storage is low; native verified bytes
        // remain authoritative and playback may still be attempted.
        runCatching {
            val atomic = AtomicFile(file)
            val output = atomic.startWrite()
            try { output.write(value.toString().toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
            catch (failure: Throwable) { atomic.failWrite(output); throw failure }
        }
    }

    /** Sparse video length is not disk consumption. Never follow cached symlinks. */
    fun allocatedBytes(file: File): Long {
        if (!file.exists() || runCatching { OsConstants.S_ISLNK(Os.lstat(file.path).st_mode) }.getOrDefault(false)) return 0
        return if (file.isDirectory) file.listFiles().orEmpty().sumOf(::allocatedBytes)
        else runCatching { Os.stat(file.path).st_blocks * 512L }.getOrDefault(file.length()).coerceAtLeast(0)
    }

    private fun deleteCacheTree(file: File): Boolean {
        if (runCatching { OsConstants.S_ISLNK(Os.lstat(file.path).st_mode) }.getOrDefault(false)) return file.delete()
        if (file.isDirectory && !file.listFiles().orEmpty().map(::deleteCacheTree).all { it }) return false
        return file.delete()
    }
}

internal data class TorrentVerifiedRange(val startBytes: Long, val endExclusiveBytes: Long)
internal data class TorrentStoragePolicy(val blocked: Boolean, val warning: String?)

internal fun torrentStoragePolicy(freeBytes: Long, selectedBytes: Long, verifiedBytes: Long,
    otherReservedBytes: Long, explicitDownload: Boolean): TorrentStoragePolicy {
    val remaining = (selectedBytes - verifiedBytes).coerceAtLeast(0)
    val reserve = otherReservedBytes.coerceIn(0, Long.MAX_VALUE - 128L * 1024 * 1024) + 128L * 1024 * 1024
    val required = if (remaining > Long.MAX_VALUE - reserve) Long.MAX_VALUE else remaining + reserve
    return if (explicitDownload) TorrentStoragePolicy(freeBytes < required, null)
    else TorrentStoragePolicy(false, if (freeBytes < required) "Storage is low: ${(freeBytes.coerceAtLeast(0) / 1048576)} MB free. Playback or the next episode download may stop if storage fills. Free space in Settings → Library & backup." else null)
}

internal fun verifiedTorrentRanges(pieces: java.util.BitSet, selectedOffset: Long, size: Long, pieceLength: Int): List<TorrentVerifiedRange> {
    if (pieceLength <= 0 || size <= 0) return emptyList()
    val first = (selectedOffset / pieceLength).toInt()
    val lastExclusive = ((selectedOffset + size + pieceLength - 1) / pieceLength).toInt()
    val ranges = mutableListOf<TorrentVerifiedRange>()
    var next = pieces.nextSetBit(first)
    while (next >= first && next < lastExclusive) {
        val end = pieces.nextClearBit(next).coerceAtMost(lastExclusive)
        ranges += TorrentVerifiedRange((next.toLong() * pieceLength - selectedOffset).coerceAtLeast(0),
            (end.toLong() * pieceLength - selectedOffset).coerceAtMost(size))
        next = pieces.nextSetBit(end)
    }
    return ranges
}
