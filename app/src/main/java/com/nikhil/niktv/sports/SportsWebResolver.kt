package com.nikhil.niktv.sports

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.coroutines.resume

internal class SportsWebResolver(private val context: Context, private val namespace: String = "sports") {
    private val liveRelays = java.util.concurrent.CopyOnWriteArrayList<FlixQuestDlhdPlayback>()
    fun closeLiveRelays() {
        val closing = liveRelays.toList(); liveRelays.removeAll(closing.toSet())
        if (closing.isNotEmpty()) relayCleanup.launch { closing.forEach { it.close() } }
    }
    private val extractionScript by lazy { context.assets.open("sports/extract-media.js").bufferedReader().use { it.readText() } }

    suspend fun resolve(stream: SportsStream): SportsStream {
        if (stream.contentId == "flixquest-dlhd") {
            val direct = try {
                val page = SportsHttpTransport().get(stream.link, stream.headers + ("User-Agent" to FLIXQUEST_DLHD_USER_AGENT))
                parseFlixQuestDlhdConfig(page.body, page.url).also { if (it == null) android.util.Log.w("FlixQuestLive", "Awash: no loader configuration in HTTP page") }?.let { config -> withContext(Dispatchers.IO) {
                    val relay = FlixQuestDlhdPlayback(config)
                    try { relay.probe(); relay.open() } catch (failure: Exception) { android.util.Log.w("FlixQuestLive", "Awash HTTP preparation: ${failure.message}"); relay.close(); null }
                } }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
              catch (failure: Exception) { android.util.Log.w("FlixQuestLive", "Awash HTTP page: ${failure.message}"); null }
            val relay = direct ?: flixQuestDlhdConfig(context, stream).let { config ->
                withContext(Dispatchers.IO) { FlixQuestDlhdPlayback(config).open() }
            }
            try { kotlinx.coroutines.currentCoroutineContext().ensureActive(); liveRelays += relay }
            catch (failure: Throwable) { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { relay.close() }; throw failure }
            return stream.copy(link = relay.url, type = 0, headers = emptyMap(), playbackFormat = "HLS")
        }
        return resolve(stream, SportsResolverPreferences(context, namespace).read())
    }

    internal suspend fun resolve(stream: SportsStream, mode: SportsResolverMode): SportsStream {
        if (stream.link.toHttpUrlOrNull()?.let { it.username.isEmpty() && it.password.isEmpty() } != true) {
            throw SportsException("This source returned an invalid web-player address.")
        }
        val tokenAware = mode == SportsResolverMode.TOKEN_AWARE
        if (tokenAware) {
            val direct = stream.link.toHttpUrlOrNull()!!
            if (direct.encodedPath.endsWith(".m3u8", true) &&
                stream.api.toHttpUrlOrNull()?.encodedPath?.endsWith("/api/playlist-token") == true &&
                sportsSameOrigin(stream.link, stream.api)) return stream.copy(edgeTokenApi = stream.api)
            val response = try { SportsHttpTransport().get(stream.link, sportsWebHeaders(stream, stream.link)) }
                catch (_: java.io.IOException) { null }
            response?.let { page -> sportsEdgePlayer(page.body, page.url)?.let { edge ->
                val headers = sportsWebHeaders(stream, page.url, edge.manifest)
                    .filterKeys { !it.equals("Origin", true) && !it.equals("Referer", true) } +
                    mapOf("Origin" to edge.origin, "Referer" to "${edge.origin}/")
                return stream.copy(link = edge.manifest, edgeTokenApi = edge.tokenApi, headers = headers)
            } }
        }
        val script = withContext(Dispatchers.IO) { "window.__nikTvTokenAware = $tokenAware;\n$extractionScript" }
        return withContext(Dispatchers.Main.immediate) { withTimeout(15_000) {
            var view: WebView? = null
            val handler = Handler(Looper.getMainLooper())
            try {
                suspendCancellableCoroutine { continuation ->
                    val web = WebView(context)
                    view = web
                    val visited = linkedSetOf(stream.link)
                    val nested = ArrayDeque<String>()
                    var page = stream.link
                    var polls = 0
                    var pageFinished = false
                    var runningScript = false
                    fun complete(url: String, referringPage: String = page, requestHeaders: Map<String, String> = emptyMap()) {
                        if (continuation.isActive && url.toHttpUrlOrNull()?.let { it.username.isEmpty() && it.password.isEmpty() } == true) {
                            // CookieManager scopes this value to the media URL; never
                            // copy a page's cookies onto an unrelated CDN origin.
                            val captured = requestHeaders.toMutableMap()
                            CookieManager.getInstance().getCookie(url)?.takeIf(String::isNotBlank)?.let { cookie ->
                                if (captured.keys.none { it.equals("Cookie", true) }) captured["Cookie"] = cookie
                            }
                            continuation.resume(stream.copy(link = url,
                                headers = sportsWebHeaders(stream, referringPage, url, captured)))
                        }
                    }
                    web.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        javaScriptCanOpenWindowsAutomatically = false
                        allowFileAccess = false
                        allowContentAccess = false
                        userAgentString = sportsWebHeaders(stream, page).getValue("User-Agent")
                    }
                    web.webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { page = url; pageFinished = false; polls = 0 }
                        override fun onPageFinished(view: WebView, url: String) { page = url; pageFinished = true }
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.url.scheme !in setOf("https", "http")
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val url = request.url.toString()
                            if ((!tokenAware || request.method == "GET") && sportsMediaRequest(url)) {
                                val captured = request.requestHeaders.toMap()
                                val referringPage = captured.entries.firstOrNull { it.key.equals("Referer", true) }?.value ?: page
                                handler.post { complete(url, referringPage, captured) }
                            }
                            return null
                        }
                    }
                    val poll = object : Runnable {
                        override fun run() {
                            if (!continuation.isActive) return
                            if (!runningScript) {
                                runningScript = true
                                web.evaluateJavascript(script) { value ->
                                    runningScript = false
                                    if (!continuation.isActive) return@evaluateJavascript
                                    val found = sportsWebCandidates(value)
                                    if (found.media.isNotEmpty()) { complete(found.media.first()); return@evaluateJavascript }
                                    found.frames.filter { it !in visited && it !in nested }.forEach { nested.add(it) }
                                    if (!found.tokenProtected && pageFinished && ++polls >= 3 && nested.isNotEmpty() && visited.size < 5) {
                                        val next = nested.removeFirst()
                                        val referringPage = page
                                        visited.add(next)
                                        page = next
                                        polls = 0
                                        pageFinished = false
                                        web.loadUrl(next, sportsWebHeaders(stream, referringPage, next))
                                    }
                                }
                            }
                            handler.postDelayed(this, 400)
                        }
                    }
                    web.loadUrl(stream.link, sportsWebHeaders(stream, page))
                    handler.postDelayed(poll, 300)
                }
            } finally {
                handler.removeCallbacksAndMessages(null)
                view?.apply { stopLoading(); webViewClient = WebViewClient(); destroy() }
            }
        } }
    }
}

private val relayCleanup = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
