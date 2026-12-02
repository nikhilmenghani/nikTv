package com.nikhil.niktv.sports

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal object FlixQuestLiveBrowserHost { var activity = java.lang.ref.WeakReference<android.app.Activity>(null) }

internal const val FLIXQUEST_DLHD_USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"

internal fun parseFlixQuestDlhdConfig(html: String, page: String): FlixQuestDlhdConfig? {
    fun constant(name: String) = Regex("""const\s+$name\s*=\s*[\'\"]([^\'\"]+)[\'\"]""").find(html)?.groupValues?.get(1).orEmpty()
    val source = constant("SRC").toHttpUrlOrNull() ?: return null
    val edge = constant("EDGE").toHttpUrlOrNull() ?: return null
    val channel = constant("CHANNEL")
    return if (sportsSameOrigin(source.toString(), edge.toString()) && channel.isNotBlank()) FlixQuestDlhdConfig(source, channel, "", page) else null
}

internal data class FlixQuestDlhdConfig(val source: HttpUrl, val channel: String, val ticket: String, val page: String)

/** Read the page's own loader state; requests and short-lived tokens remain on this device. */
internal suspend fun flixQuestDlhdConfig(context: Context, stream: SportsStream): FlixQuestDlhdConfig =
    withContext(Dispatchers.Main.immediate) {
        var web: WebView? = null
        val handler = Handler(Looper.getMainLooper())
        try {
            withTimeout(24_000) {
                suspendCancellableCoroutine { continuation ->
                    val activity = FlixQuestLiveBrowserHost.activity.get()
                    val view = WebView(activity ?: context); web = view
                    view.alpha = .01f
                    view.isFocusable = false
                    view.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    (activity?.window?.decorView as? android.view.ViewGroup)?.addView(view, android.view.ViewGroup.LayoutParams(1, 1))
                    view.settings.apply {
                        javaScriptEnabled = true; domStorageEnabled = true
                        allowFileAccess = false; allowContentAccess = false
                        javaScriptCanOpenWindowsAutomatically = false
                        userAgentString = FLIXQUEST_DLHD_USER_AGENT
                    }
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest) =
                            request.url.scheme !in setOf("http", "https")
                    }
                    val started = android.os.SystemClock.elapsedRealtime()
                    val poll = object : Runnable {
                        override fun run() {
                            if (!continuation.isActive) return
                            view.evaluateJavascript("""(function(){try{if(!window.TICKET && typeof window.fetchPageTicket==='function' && !window.__nikLiveTicket){window.__nikLiveTicket=true;Promise.resolve(window.fetchPageTicket()).then(function(t){if(typeof t==='string')window.TICKET=t;});}return JSON.stringify({src:typeof SRC==='undefined'?'':SRC,edge:typeof EDGE==='undefined'?'':EDGE,channel:typeof CHANNEL==='undefined'?'':CHANNEL,ticket:window.TICKET||'',page:location.href});}catch(e){return '{}';}})()""") { result ->
                                val config = runCatching {
                                    val raw = Json.parseToJsonElement(result).jsonPrimitive.content
                                    val obj = Json.parseToJsonElement(raw).jsonObject
                                    val source = obj.text("src").toHttpUrlOrNull() ?: return@runCatching null
                                    val edge = obj.text("edge").toHttpUrlOrNull() ?: return@runCatching null
                                    if (!sportsSameOrigin(source.toString(), edge.toString()) || obj.text("channel").isBlank()) return@runCatching null
                                    FlixQuestDlhdConfig(source, obj.text("channel"), obj.text("ticket"), obj.text("page"))
                                }.getOrNull()
                                if (config != null && (config.ticket.isNotBlank() || android.os.SystemClock.elapsedRealtime() - started > 12_000)) {
                                    if (continuation.isActive) continuation.resume(config)
                                } else if (continuation.isActive) handler.postDelayed(this, 350)
                            }
                        }
                    }
                    view.loadUrl(stream.link, stream.headers)
                    handler.postDelayed(poll, 350)
                }
            }
        } catch (_: TimeoutCancellationException) {
            throw SportsException("Awash could not prepare this channel. Choose another player or refresh.")
        } finally {
            handler.removeCallbacksAndMessages(null)
            web?.apply { stopLoading(); (parent as? android.view.ViewGroup)?.removeView(this); webViewClient = WebViewClient(); destroy() }
        }
    }

/** Session-owned, loopback-only HLS relay; unwraps DLHD's transport before the native demuxer. */
internal class FlixQuestDlhdPlayback(private val config: FlixQuestDlhdConfig) : NanoHTTPD("127.0.0.1", 0), Closeable {
    private data class Resource(val url: HttpUrl, val playlist: Boolean, val segment: Boolean)
    private data class Token(val value: String, val key: ByteArray?, val renew: Long)
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()
    private val root = "/${UUID.randomUUID()}/"
    private val resources = ConcurrentHashMap<String, Resource>()
    private val paths = LinkedHashMap<Resource, String>(32, .75f, true)
    @Volatile private var token: Token? = null
    private val origin = config.page.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}${if (it.port == 443 || it.port == 80) "" else ":${it.port}"}" }
        ?: "https://dlhd.st"
    val url get() = "http://127.0.0.1:$listeningPort${root}index.m3u8"
    init { resources[root + "index.m3u8"] = Resource(config.source, true, false) }
    fun probe() { playlist(config.source) }
    fun open(): FlixQuestDlhdPlayback { start(SOCKET_READ_TIMEOUT, true); return this }
    override fun close() { stop(); resources.clear(); synchronized(paths) { paths.clear() }; client.dispatcher.cancelAll(); client.connectionPool.evictAll() }
    private fun request(url: HttpUrl): Pair<Int, ByteArray> {
        val req = Request.Builder().url(url).header("User-Agent", FLIXQUEST_DLHD_USER_AGENT)
            .header("Referer", config.page).header("Origin", origin).header("Cache-Control", "no-cache").build()
        return client.newCall(req).execute().use { response ->
            val body = response.body ?: throw IOException("Empty live response")
            val source = body.source(); source.request(24L * 1024 * 1024 + 1)
            if (source.buffer.size > 24L * 1024 * 1024) throw IOException("Live response too large")
            response.code to source.buffer.readByteArray()
        }
    }
    @Synchronized private fun authorize(force: Boolean = false): Token {
        token?.takeIf { !force && System.currentTimeMillis() < it.renew }?.let { return it }
        val api = config.source.resolve("/api/playlist-token")!!.newBuilder().addQueryParameter("slug", config.channel)
            .apply { if (config.ticket.isNotBlank()) addQueryParameter("tk", config.ticket) }.build()
        val (code, bytes) = request(api)
        if (code !in 200..299) throw IOException("Live authorization failed ($code)")
        val obj = Json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
        val value = obj.text("token").takeIf { it.isNotBlank() } ?: throw IOException("Missing live token")
        val key = obj.text("k").takeIf { it.isNotBlank() }?.let { Base64.getUrlDecoder().decode(it) }
        if (key != null && key.size !in setOf(16, 24, 32)) throw IOException("Invalid live transport key")
        return Token(value, key, System.currentTimeMillis() + (obj.text("ttl").toLongOrNull() ?: 120).coerceIn(1, 3600) * 500).also { token = it }
    }
    private fun playlist(url: HttpUrl): String {
        repeat(2) { attempt ->
            val auth = authorize(attempt > 0)
            val signed = url.newBuilder().setQueryParameter("t", auth.value).setQueryParameter("_", System.currentTimeMillis().toString()).build()
            val (code, bytes) = request(signed)
            if (code == 403 && attempt == 0) return@repeat
            if (code !in 200..299) throw IOException("Live playlist unavailable")
            val body = String(bytes, Charsets.UTF_8)
            val plain = if (auth.key != null && !body.contains("://")) decryptFlixQuestDlhdPlaylist(body, auth.key) else body
            if (!plain.trimStart().startsWith("#EXTM3U")) throw IOException("Invalid live playlist")
            return plain
        }
        throw IOException("Live authorization expired")
    }
    @Synchronized private fun register(resource: Resource): String {
        synchronized(paths) {
            paths[resource]?.let { return it }
            val path = root + UUID.randomUUID() + if (resource.playlist) ".m3u8" else ".bin"
            paths[resource] = path; resources[path] = resource
            while (paths.size > 2048) { val oldest = paths.entries.iterator(); val row = oldest.next(); resources.remove(row.value); oldest.remove() }
            return path
        }
    }
    private fun rewrite(body: String, base: HttpUrl): String {
        var child = false
        var encrypted = false
        return body.lineSequence().joinToString("\n") { line ->
            val text = line.trim()
            if (text.startsWith('#')) {
                if (text.startsWith("#EXT-X-KEY:")) encrypted = !text.contains("METHOD=NONE")
                if (text.startsWith("#EXT-X-STREAM-INF:")) child = true
                val isPlaylist = text.startsWith("#EXT-X-MEDIA:") || text.startsWith("#EXT-X-I-FRAME-STREAM-INF:") || text.startsWith("#EXT-X-RENDITION-REPORT:")
                val segment = text.startsWith("#EXT-X-PART:") || text.startsWith("#EXT-X-PRELOAD-HINT:")
                Regex("""URI="([^"]+)"""").replace(line) { match ->
                    val remote = base.resolve(match.groupValues[1]) ?: throw IOException("Invalid live URI")
                    "URI=\"${register(Resource(remote, isPlaylist, segment && !encrypted))}\""
                }
            } else if (text.isBlank()) line else {
                val remote = base.resolve(text) ?: throw IOException("Invalid live segment")
                val isPlaylist = child || remote.encodedPath.endsWith(".m3u8"); child = false
                register(Resource(remote, isPlaylist, !isPlaylist && !encrypted))
            }
        }
    }
    override fun serve(request: IHTTPSession): Response {
        if (request.method !in setOf(Method.GET, Method.HEAD)) return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, "text/plain", "")
        val resource = resources[request.uri] ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "")
        return try {
            val bytes = if (resource.playlist) rewrite(playlist(resource.url), resource.url).toByteArray() else {
                val (code, body) = request(resource.url)
                if (code !in 200..299) throw IOException("Live media unavailable")
                if (resource.segment) unwrapFlixQuestDlhdSegment(body) else body
            }
            newFixedLengthResponse(Response.Status.OK, if (resource.playlist) "application/vnd.apple.mpegurl" else "application/octet-stream",
                ByteArrayInputStream(bytes), bytes.size.toLong()).apply { addHeader("Cache-Control", "no-store") }
        } catch (failure: Exception) { android.util.Log.w("FlixQuestLive", "Awash media: ${failure.javaClass.simpleName}"); newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "Live media unavailable") }
    }
}

internal fun decryptFlixQuestDlhdPlaylist(body: String, key: ByteArray): String {
    var sequence = 0L
    return body.lineSequence().filter { it.isNotBlank() }.joinToString("\n", postfix = "\n") { line ->
        val text = line.trim()
        if (text.startsWith('#')) {
            if (text.startsWith("#EXT-X-MEDIA-SEQUENCE:")) sequence = text.substringAfter(':').trim().toLong()
            text
        } else {
            val counter = ByteBuffer.allocate(16).putLong(0).putLong(sequence++).array()
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(counter))
            String(cipher.doFinal(Base64.getUrlDecoder().decode(text)), Charsets.UTF_8)
        }
    }
}

internal fun unwrapFlixQuestDlhdSegment(bytes: ByteArray): ByteArray {
    fun ts(offset: Int) = offset >= 0 && offset + 188 < bytes.size && bytes[offset] == 0x47.toByte() && bytes[offset + 188] == 0x47.toByte()
    fun checked(payload: ByteArray): ByteArray {
        if (payload.size < 189 || payload[0] != 0x47.toByte() || payload[188] != 0x47.toByte()) throw IOException("Invalid live segment")
        return payload
    }
    fun tag(offset: Int, size: Int) = String(bytes, offset, size, Charsets.US_ASCII)
    if (ts(0)) return bytes
    if (bytes.size >= 12 && tag(0,4) == "RIFF" && tag(8,4) == "WEBP") {
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val name = tag(offset,4); val size = ByteBuffer.wrap(bytes, offset + 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int; offset += 8
            if (size < 0 || size > bytes.size - offset) break
            if (name == "EXIF") return checked(bytes.copyOfRange(offset, offset + size))
            offset += size + (size and 1)
        }
    }
    if (bytes.size >= 8 && bytes[0] == 137.toByte() && tag(1,3) == "PNG") {
        var offset = 8
        while (offset + 12 <= bytes.size) {
            val size = ByteBuffer.wrap(bytes, offset, 4).int
            if (size < 0 || size > bytes.size - offset - 12) break
            val name = tag(offset + 4, 4); offset += size + 12
            if (name == "IEND" && ts(offset)) return checked(bytes.copyOfRange(offset, bytes.size))
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth.toLong() * options.outHeight !in 1..12_000_000) throw IOException("Invalid live image size")
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("Invalid live image")
        try {
            val rgb = ByteArray(bitmap.width * bitmap.height * 3); var at = 0
            val pixels = IntArray(bitmap.width * bitmap.height); bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            for (pixel in pixels) { rgb[at++] = (pixel shr 16).toByte(); rgb[at++] = (pixel shr 8).toByte(); rgb[at++] = pixel.toByte() }
            if (rgb.size >= 12 && String(rgb,0,8,Charsets.US_ASCII) == "TIKTIKPX") {
                val size = ByteBuffer.wrap(rgb,8,4).int
                if (size in 0..rgb.size-12) return checked(boundedFlixQuestGunzip(rgb.copyOfRange(12,12+size)))
            }
        } finally { bitmap.recycle() }
    }
    for (marker in listOf("TIKTIKRAW", "TIKTIKTSGZ")) {
        val raw = marker.toByteArray(); val start = bytes.indices.firstOrNull { i -> i + raw.size <= bytes.size && raw.indices.all { bytes[i+it] == raw[it] } }
        if (start != null) { val payload = bytes.copyOfRange(start + raw.size, bytes.size); return checked(if (marker == "TIKTIKRAW") payload else boundedFlixQuestGunzip(payload)) }
    }
    for (offset in 0 until (bytes.size - 188).coerceAtLeast(0)) if (ts(offset)) return bytes.copyOfRange(offset, bytes.size)
    throw IOException("Invalid live transport")
}
private fun boundedFlixQuestGunzip(bytes: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(bytes)).use {
    val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
    while (true) { val count = it.read(buffer); if (count < 0) break; if (output.size() + count > 24 * 1024 * 1024) throw IOException("Live segment too large"); output.write(buffer,0,count) }
    output.toByteArray()
}
