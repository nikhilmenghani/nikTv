package com.nikhil.niktv.data

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Cooperatively stop dispatching requests. In-flight HTTP calls may finish normally. */
internal class SourceLookupControl(private val clock: () -> Long = System::nanoTime) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<SourceLookupControl>
    private val paused = MutableStateFlow(false)
    private var pauseStarted = 0L
    private var pausedNanos = 0L
    @Synchronized fun pause() {
        if (!paused.value) { pauseStarted = clock(); paused.value = true }
    }
    @Synchronized fun resume() {
        if (paused.value) { pausedNanos += clock() - pauseStarted; paused.value = false }
    }
    @Synchronized fun activeNanos(): Long {
        val now = clock()
        return now - pausedNanos - if (paused.value) now - pauseStarted else 0L
    }
    suspend fun awaitReady() { paused.first { !it }; currentCoroutineContext().ensureActive() }

    /** Paused wall time must not exhaust the resolver's overall or queued-server budget. */
    suspend fun <T> timed(millis: Long, block: suspend () -> T): T? = coroutineScope {
        val start = activeNanos()
        var timedOut = false
        val work = async { block() }
        val timer = launch {
            while (isActive && !work.isCompleted) {
                awaitReady()
                val remaining = millis - (activeNanos() - start) / 1_000_000L
                if (remaining <= 0) { timedOut = true; work.cancel(); break }
                delay(minOf(remaining, 100L))
            }
        }
        try { work.await() }
        catch (cancelled: CancellationException) { if (timedOut) null else throw cancelled }
        finally { timer.cancel() }
    }
}

internal suspend fun awaitSourceLookupReady() { currentCoroutineContext()[SourceLookupControl]?.awaitReady() }
internal suspend fun sourceLookupClockNanos(): Long = currentCoroutineContext()[SourceLookupControl]?.activeNanos() ?: System.nanoTime()
internal suspend fun <T> sourceLookupTimeoutOrNull(millis: Long, block: suspend () -> T): T? {
    val control = currentCoroutineContext()[SourceLookupControl]
    return if (control != null) control.timed(millis, block) else withTimeoutOrNull(millis) { block() }
}
