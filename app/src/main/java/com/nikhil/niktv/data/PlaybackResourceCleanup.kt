package com.nikhil.niktv.data

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Socket/body shutdown may write TLS close-notify packets, even when no media is read. */
internal object PlaybackResourceCleanup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun run(cleanup: () -> Unit) {
        if (Thread.currentThread() === Looper.getMainLooper().thread) {
            // Independent of the player/ViewModel job: leaving the screen must
            // not cancel cleanup, and a slow socket must not block navigation.
            scope.launch { safely(cleanup) }
        } else safely(cleanup)
    }
    private fun safely(cleanup: () -> Unit) {
        try { cleanup() } catch (failure: Exception) {
            android.util.Log.w("PlaybackCleanup", "Resource cleanup failed: ${failure.javaClass.simpleName}")
        }
    }
}
