package com.nikhil.niktv.torrent

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TorrentNativeLifecycleTest {
    @Test fun sessionLifecycleIsExclusiveWithoutSerializingTransfers() {
        val pool = Executors.newFixedThreadPool(2)
        val activeLifecycle = AtomicInteger()
        val maximumLifecycle = AtomicInteger()
        val transfersReady = CountDownLatch(2)
        val finishTransfers = CountDownLatch(1)
        try {
            val jobs = (1..2).map { pool.submit(Callable {
                TorrentNativeLifecycle.serialized {
                    maximumLifecycle.accumulateAndGet(activeLifecycle.incrementAndGet(), ::maxOf)
                    Thread.sleep(20)
                    activeLifecycle.decrementAndGet()
                }
                transfersReady.countDown()
                check(finishTransfers.await(2, TimeUnit.SECONDS))
                TorrentNativeLifecycle.serialized {
                    maximumLifecycle.accumulateAndGet(activeLifecycle.incrementAndGet(), ::maxOf)
                    Thread.sleep(20)
                    activeLifecycle.decrementAndGet()
                }
            }) }
            assertTrue("Both transfers run outside the lifecycle gate", transfersReady.await(2, TimeUnit.SECONDS))
            finishTransfers.countDown()
            jobs.forEach { it.get(2, TimeUnit.SECONDS) }
            assertEquals(1, maximumLifecycle.get())
        } finally { finishTransfers.countDown(); pool.shutdownNow() }
    }

    @Test fun startupFailureDoesNotKeepTheLifecycleGateLocked() {
        assertTrue(runCatching { TorrentNativeLifecycle.serialized { error("Synthetic startup failure") } }.isFailure)
        assertEquals("next start", TorrentNativeLifecycle.serialized { "next start" })
    }
}
