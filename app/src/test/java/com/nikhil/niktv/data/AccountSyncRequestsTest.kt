package com.nikhil.niktv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountSyncRequestsTest {
    @Test fun editsDuringAnUploadTriggerOneFollowUpForTheSameAccount() = runTest {
        val releaseUpload = CompletableDeferred<Unit>()
        val snapshots = mutableListOf<Int>()
        var localVersion = 1
        val requests = AccountSyncRequests(this) {
            snapshots.add(localVersion)
            if (snapshots.size == 1) releaseUpload.await()
        }
        val original = requests.request("first")
        repeat(12) { assertSame(original, requests.request("first")) }
        runCurrent()
        assertEquals(listOf(1), snapshots)
        repeat(12) {
            localVersion++
            assertSame(original, requests.request("first"))
        }
        releaseUpload.complete(Unit)
        original.join()
        assertEquals(listOf(1, 13), snapshots)
        requests.request("first").join()
        assertEquals(listOf(1, 13, 13), snapshots)
    }

    @Test fun aNewAccountOrACancelledPassGetsItsOwnJob() = runTest {
        val calls = mutableListOf<String>()
        val requests = AccountSyncRequests(this) { calls += it }
        val old = requests.request("old")
        val current = requests.request("new")
        assertNotSame(old, current)
        old.cancel()
        val retry = requests.request("old")
        assertNotSame(old, retry)
        current.join()
        retry.join()
        assertEquals(listOf("new", "old"), calls)
    }

    @Test fun retryNeverWakesEarlierThanGithubRequested() {
        assertEquals(30_000L, accountSyncRetryDelay(0, 5_000))
        assertEquals(30_000L, accountSyncRetryDelay(10_000, 5_000))
        assertEquals(3_600_000L, accountSyncRetryDelay(3_605_000, 5_000))
    }
}
