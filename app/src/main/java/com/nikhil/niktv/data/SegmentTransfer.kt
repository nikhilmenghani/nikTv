package com.nikhil.niktv.data

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl

/** A private, per-transfer cache keeps VOD segments through process death and cancellation.
 * Only use the exact URL as a cache key. Never share signed segments between accounts. */
@UnstableApi
internal object SegmentTransfer {
    fun directory(output: File) = File(output.path + ".segments")
    suspend fun export(context: Context, url: String, headers: Map<String, String>, mime: String,
        output: File, parallelism: () -> Int, transcode: Boolean = false, highlightDuration: String? = null,
        progress: (Int, Long) -> Unit) = withContext(Dispatchers.IO) {
        val cache = SimpleCache(directory(output), NoOpCacheEvictor())
        try {
            val factory = CacheDataSource.Factory().setCache(cache)
                .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE)
                .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory()
                    .setConnectTimeoutMs(15000).setReadTimeoutMs(30000).setDefaultRequestProperties(headers))
            fun playlist(source: String): List<String> {
                val input = DataSourceInputStream(factory.createDataSource(), DataSpec(Uri.parse(source)))
                return input.bufferedReader().use { reader ->
                    val lines = mutableListOf<String>()
                    var size = 0
                    reader.forEachLine {
                        size += it.length + 1
                        require(size < 8 * 1024 * 1024) { "Playlist too large" }
                        lines.add(it.trim())
                    }
                    require(lines.firstOrNull() == "#EXTM3U")
                    lines
                }
            }
            var source = url
            var prefetched = false
            if (mime.contains("mpegurl", true)) {
                val master = playlist(url)
                val variants = master.mapIndexedNotNull { index, line ->
                    if (!line.startsWith("#EXT-X-STREAM-INF:")) return@mapIndexedNotNull null
                    val bandwidth = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    master.getOrNull(index + 1)?.let { url.toHttpUrl().resolve(it) }?.let { bandwidth to it.toString() }
                }
                // Preserve external audio/subtitle renditions and byte ranges in Media3.
                val simple = master.none { it.startsWith("#EXT-X-MEDIA:") || it.startsWith("#EXT-X-SESSION-KEY") }
                val variant = variants.maxByOrNull { it.first }?.second ?: url
                require(!url.toHttpUrl().isHttps || variant.toHttpUrl().isHttps)
                if (simple) source = variant
                val lines = if (variant == url || !simple && highlightDuration == null) master else playlist(variant)
                if (highlightDuration != null) {
                    com.nikhil.niktv.sports.verifyCricketDuration(highlightDuration, lines.joinToString("\n"))
                    require((master + lines).none { it.startsWith("#EXT-X-SESSION-KEY") ||
                        it.startsWith("#EXT-X-KEY:") && !it.contains("METHOD=NONE") }) { "Protected video cannot be saved" }
                }
                if (simple && "#EXT-X-ENDLIST" in lines && lines.none {
                        it.startsWith("#EXT-X-KEY") || it.startsWith("#EXT-X-BYTERANGE") || it.startsWith("#EXT-X-GAP")
                    }) {
                    val segments = lines.filter { it.isNotBlank() && !it.startsWith("#") }
                    val base = source.toHttpUrl()
                    val lock = Any()
                    var next = 0
                    var done = 0
                    coroutineScope {
                        repeat(parallelism().coerceIn(1,4)) { lane ->
                            launch {
                                while (isActive) {
                                    if (lane >= parallelism().coerceAtLeast(1)) break
                                    val segment = synchronized(lock) { segments.getOrNull(next++) } ?: break
                                    val resolved = requireNotNull(base.resolve(segment))
                                    require(!base.isHttps || resolved.isHttps)
                                    runInterruptible {
                                        CacheWriter(factory.createDataSource(), DataSpec(Uri.parse(resolved.toString())),
                                            null, null).cache()
                                    }
                                    synchronized(lock) { progress(++done * 90 / segments.size, cache.cacheSpace) }
                                }
                            }
                        }
                    }
                    prefetched = true
                }
            }
            suspend fun convert(encode: Boolean) {
                if (output.exists()) check(output.delete())
                OfflineHlsExporter.export(context, source, output, headers, mime, factory, encode) { pct, size ->
                    progress(if (prefetched) 90 + pct / 10 else pct, maxOf(size, cache.cacheSpace))
                }
                SeriesDownloadFiles.verifyVideo(output)
            }
            // Known TS providers with malformed H.264 metadata require the compatibility path.
            try { convert(transcode) }
            catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (transcode || generateSequence<Throwable>(failure) { it.cause }.any { it is IOException }) throw failure
                convert(true)
            }
        } finally { cache.release() }
    }
}
