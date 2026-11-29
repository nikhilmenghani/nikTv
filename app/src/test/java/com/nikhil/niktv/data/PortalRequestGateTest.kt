package com.nikhil.niktv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.*
import org.junit.Test

class PortalRequestGateTest {
    @Test fun slowResponseDoesNotHoldTheSharedBudgetLockAfterItsStartIsReserved() = runBlocking {
        var now = 0L
        val gate = PortalRequestGate(now = { now })
        val finish = CompletableDeferred<Unit>()
        val slow = launch(start = CoroutineStart.UNDISPATCHED) { gate.run(true, 0) { finish.await() } }
        now = 150L
        var played = false
        gate.run(false, 150L) { played = true }
        assertTrue(played)
        finish.complete(Unit)
        slow.join()
    }
    @Test fun waitingSharedBudgetDoesNotHoldAClientsNetworkPermit() = runBlocking {
        val gate = PortalRequestGate(now = { 0L }, pause = { kotlinx.coroutines.awaitCancellation() })
        val client = Mutex()
        repeat(48) { gate.run(true, 0, requestMutex = client) {} }
        val guide = launch(start = CoroutineStart.UNDISPATCHED) { gate.run(true, 0, requestMutex = client) { fail("must wait") } }
        var played = false
        gate.run(false, 0, requestMutex = client) { played = true }
        assertTrue(played)
        guide.cancelAndJoin()
    }

    @Test fun busyClientDoesNotReserveTrafficOrBlockAnotherClientsPlayback() = runBlocking {
        val gate = PortalRequestGate(now = { 0L }, pause = { kotlinx.coroutines.awaitCancellation() })
        val client = Mutex()
        val finish = CompletableDeferred<Unit>()
        val slow = launch(start = CoroutineStart.UNDISPATCHED) { gate.run(true, 0, requestMutex = client) { finish.await() } }
        val queued = launch(start = CoroutineStart.UNDISPATCHED) { gate.run(true, 0, requestMutex = client) { fail("still busy") } }
        // Only the actual slow request counts. Fifty-nine other foreground requests can start.
        repeat(59) { gate.run(false, 0) {} }
        queued.cancelAndJoin()
        finish.complete(Unit)
        slow.join()
        assertFalse(client.isLocked)
    }
    @Test fun clientsOnTheSameUpstreamShareTheirBudgetAndOtherUpstreamsRemainIndependent() = runBlocking {
        val pool = PortalRequestGatePool { PortalRequestGate(now = { 0L }, pause = { kotlinx.coroutines.awaitCancellation() }) }
        val a = pool.forEndpoint("https://fixture.invalid/server/load.php")
        val b = pool.forEndpoint("https://FIXTURE.invalid:443/other.php")
        assertSame(a, b)
        repeat(30) { a.run(false, 0) {} ; b.run(false, 0) {} }
        var started = false
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { b.run(false, 0) { started = true } }
        assertFalse(started)
        pool.forEndpoint("https://other.invalid/portal").run(false, 0) { started = true }
        assertTrue(started)
        pending.cancelAndJoin()
    }
    @Test fun waitingGuideLeavesCapacityAndLockAvailableForPlayback() = runBlocking {
        val resume = CompletableDeferred<Unit>()
        val waits = mutableListOf<Long>()
        val gate = PortalRequestGate(now = { 0L }, pause = { waits += it; resume.await() })
        repeat(48) { gate.run(background = true, minimumSpacingMillis = 0L) {} }
        var guideStarted = false
        val guide = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run(background = true, minimumSpacingMillis = 0L) { guideStarted = true }
        }
        assertEquals(listOf(60_000L), waits)
        var played = false
        gate.run(background = false, minimumSpacingMillis = 0L) { played = true }
        assertTrue(played)
        assertFalse(guideStarted)
        guide.cancelAndJoin()
    }

    @Test fun totalTrafficStillCannotExceedSixtyRequestsPerMinute() = runBlocking {
        var now = 0L
        val resume = CompletableDeferred<Unit>()
        val gate = PortalRequestGate(now = { now }, pause = { resume.await() })
        repeat(60) { gate.run(background = false, minimumSpacingMillis = 0L) {} }
        var started = false
        val pending = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run(background = false, minimumSpacingMillis = 0L) { started = true }
        }
        assertFalse(started)
        now = 60_000L
        resume.complete(Unit)
        pending.join()
        assertTrue(started)
    }

    @Test fun guideSpacingDoesNotForcePlaybackToWaitAFullSecond() = runBlocking {
        var now = 0L
        val resume = CompletableDeferred<Unit>()
        val gate = PortalRequestGate(now = { now }, pause = { resume.await() })
        gate.run(background = false, minimumSpacingMillis = 0L) {}
        val guide = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.run(background = true, minimumSpacingMillis = 1_000L) { fail("Guide should still wait") }
        }
        now = 150L
        var played = false
        gate.run(background = false, minimumSpacingMillis = 150L) { played = true }
        assertTrue(played)
        guide.cancelAndJoin()
    }
}
