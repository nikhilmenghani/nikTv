package com.nikhil.niktv.data

import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** A session-owned loopback bridge lets native players read authenticated MP4/HLS streams.
 * Reuses the streaming relay: no media buffering, catalogue/auth calls or public proxy port.
 * Child HLS URLs are opaque authenticated routes, never arbitrary client-supplied URLs. */
internal class AlternateHeaderPlaybackLease private constructor(stream: AlternateStream) :
    NanoHTTPD("127.0.0.1", 0), AlternatePlaybackLease {
    private val root = "/${UUID.randomUUID()}/"
    private val relay = LanLoopbackRelay(stream.url, stream.headers, root, readTimeoutSeconds = 30)
    private val closed = AtomicBoolean()
    private val handlers = ConcurrentHashMap.newKeySet<ClientHandler>()
    private val executor = ThreadPoolExecutor(4, 4, 20, TimeUnit.SECONDS, ArrayBlockingQueue(8),
        { work -> Thread(work, "Alternate media bridge").apply { isDaemon = true } })
    override val sourceKey = stream.id
    override val url get() = "http://127.0.0.1:$listeningPort${root}video"
    init {
        executor.allowCoreThreadTimeOut(true)
        setAsyncRunner(object : AsyncRunner {
            override fun closeAll() { handlers.toList().forEach(ClientHandler::close); handlers.clear(); executor.shutdownNow() }
            override fun closed(handler: ClientHandler) { handlers.remove(handler) }
            override fun exec(handler: ClientHandler) {
                if (closed.get()) { handler.close(); return }
                handlers.add(handler)
                try { executor.execute(handler) } catch (_: java.util.concurrent.RejectedExecutionException) {
                    handlers.remove(handler); handler.close()
                }
            }
        })
        try { start(10_000, true) } catch (failure: Exception) { close(); throw failure }
    }
    override fun serve(session: IHTTPSession): Response {
        if (closed.get() || !session.uri.startsWith(root) || session.queryParameterString?.isNotBlank() == true)
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        if (session.method !in setOf(Method.GET, Method.HEAD))
            return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, MIME_PLAINTEXT, "Method not allowed")
        return try { relay.serve(session) } catch (_: Exception) {
            newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, MIME_PLAINTEXT, "Source unavailable")
        }
    }
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        PlaybackResourceCleanup.run {
            try { relay.close() } finally { stop() }
        }
    }
    companion object {
        suspend fun open(stream: AlternateStream): AlternatePlaybackLease = withContext(Dispatchers.IO) {
            require(stream.url.startsWith("https://") || stream.url.startsWith("http://"))
            require(stream.headers.all { (name, value) -> name.isNotBlank() &&
                (name + value).none { it == '\r' || it == '\n' || it == '\u0000' } })
            AlternateHeaderPlaybackLease(stream)
        }
    }
}
