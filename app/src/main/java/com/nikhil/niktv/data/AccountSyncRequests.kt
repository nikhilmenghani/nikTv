package com.nikhil.niktv.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A burst before a sync starts shares one pass. An edit made during that pass
 * requests one follow-up so a mutation saved after the upload snapshot is not stranded. */
internal class AccountSyncRequests(private val scope: CoroutineScope, private val sync: suspend (String) -> Unit) {
    private class Batch {
        var requested = true
        lateinit var job: Job
    }
    private val batches = mutableMapOf<String, Batch>()

    @Synchronized
    fun request(accountId: String): Job {
        batches[accountId]?.takeIf { it.job.isActive }?.let {
            it.requested = true
            return it.job
        }
        val batch = Batch()
        batch.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                while (takeRequest(accountId, batch)) sync(accountId)
            } finally {
                synchronized(this@AccountSyncRequests) {
                    if (batches[accountId] === batch) batches.remove(accountId)
                }
            }
        }
        batches[accountId] = batch
        batch.job.start()
        return batch.job
    }

    @Synchronized
    private fun takeRequest(accountId: String, batch: Batch): Boolean {
        if (batches[accountId] !== batch) return false
        if (batch.requested) {
            batch.requested = false
            return true
        }
        // Remove while holding the same lock used to enqueue a new request.
        batches.remove(accountId)
        return false
    }
}
