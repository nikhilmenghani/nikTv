package com.nikhil.niktv.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Foreground clients and metadata workers share one rolling budget per upstream. */
internal class PortalRequestGatePool(private val create: () -> PortalRequestGate = { PortalRequestGate() }) {
    private val gates = ConcurrentHashMap<String, PortalRequestGate>()
    fun forEndpoint(endpoint: String): PortalRequestGate {
        val uri = URI(endpoint)
        val scheme = uri.scheme.orEmpty().lowercase(Locale.ROOT)
        val host = uri.host.orEmpty().lowercase(Locale.ROOT)
        val port = uri.port.takeIf { it >= 0 } ?: if (scheme == "https") 443 else 80
        return gates.getOrPut("$scheme://$host:$port", create)
    }
}

/** Keep provider traffic bounded while reserving capacity for user actions. */
internal class PortalRequestGate(
    private val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) }
) {
    private val mutex = Mutex()
    private val requests = ArrayDeque<Long>()
    private var lastRequestAt: Long? = null

    suspend fun <T> run(
        background: Boolean,
        minimumSpacingMillis: Long,
        checkAllowed: () -> Unit = {},
        onWait: (Long) -> Unit = {},
        requestMutex: Mutex? = null,
        block: suspend () -> T
    ): T {
        while (true) {
            var waitingForClient = false
            val wait = mutex.withLock {
                checkAllowed()
                val timestamp = now()
                while (requests.isNotEmpty() && timestamp - requests.first() >= 60_000L) {
                    requests.removeFirst()
                }
                // Cast4K issues a short-EPG request as focus changes and does
                // not impose an app-side minute limit. Keep a bounded ceiling
                // here, while reserving twelve slots for playback and other
                // user actions if a user moves rapidly through the channel row.
                val limit = if (background) 48 else 60
                val budgetWait = if (requests.size >= limit) {
                    (requests.elementAt(requests.size - limit) + 60_000L - timestamp).coerceAtLeast(0L)
                } else 0L
                val spacingWait = lastRequestAt?.let {
                    (it + minimumSpacingMillis - timestamp).coerceAtLeast(0L)
                } ?: 0L
                val waitMillis = maxOf(budgetWait, spacingWait)
                if (waitMillis == 0L) {
                    if (requestMutex != null && !requestMutex.tryLock()) {
                        waitingForClient = true
                        return@withLock 0L
                    }
                    requests.addLast(timestamp)
                    lastRequestAt = timestamp
                }
                waitMillis
            }
            if (waitingForClient) {
                // Do not reserve a request before this client's previous I/O finishes:
                // queued reservations could otherwise bunch up into a later burst.
                requestMutex!!.withLock { }
                continue
            }
            // Reserve a start under the shared lock; a slow metadata response
            // must not hold every client (including the foreground player) hostage.
            if (wait == 0L) try { return block() } finally { requestMutex?.unlock() }
            // Never hold the network mutex during a budget/spacing wait: a
            // background guide must not block an eligible playback request.
            onWait(wait)
            pause(wait)
        }
    }
}
