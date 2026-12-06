package com.nikhil.niktv.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceLookupControlTest {
    @Test fun pausedTimeDoesNotConsumeTheLookupBudgetAndResumeDoesNotReplayFinishedWork() = runTest {
        val control = SourceLookupControl { testScheduler.currentTime * 1_000_000L }
        var requests = 0
        val work = async(control) { sourceLookupTimeoutOrNull(1000) {
            awaitSourceLookupReady(); requests++
            delay(200)
            awaitSourceLookupReady(); requests++
            delay(200)
            "ready"
        } }
        runCurrent(); assertEquals(1, requests)
        control.pause(); advanceTimeBy(60_000); runCurrent()
        assertEquals(1, requests); assertFalse(work.isCompleted)
        control.resume(); advanceUntilIdle()
        assertEquals("ready", work.await()); assertEquals(2, requests)
    }

    @Test fun timeoutNeverRunsTheBlockAgainAndCancellationIsNotSwallowed() = runTest {
        val control = SourceLookupControl { testScheduler.currentTime * 1_000_000L }
        var calls = 0
        val work = async(control) { sourceLookupTimeoutOrNull(200) { calls++; delay(1000); "late" } }
        advanceUntilIdle()
        assertNull(work.await()); assertEquals(1, calls)
        control.pause()
        val cancelled = async(control) { sourceLookupTimeoutOrNull(5000) { awaitSourceLookupReady(); calls++; "wrong" } }
        runCurrent(); cancelled.cancelAndJoin(); control.resume(); runCurrent()
        assertTrue(cancelled.isCancelled); assertEquals(1, calls)
    }
}
