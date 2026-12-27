package com.nikhil.niktv.ui

import androidx.media3.common.PlaybackException

internal fun canRecoverMultiLive(hasPlayed: Boolean, code: Int, status: Int?, stalledPlaylist: Boolean): Boolean {
    if (status != null) return recoverableLiveSourceFailure(true, hasPlayed, code, status)
    return recoverableLiveSourceFailure(true, hasPlayed, code, null, stalledPlaylist) ||
        code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
        code == PlaybackException.ERROR_CODE_TIMEOUT || code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ||
        code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
}

/** One budget per channel, retained across player recreation and full-screen transitions. */
internal class MultiLiveRecovery {
    enum class Action { WAIT, REJOIN, RENEW, STOP }
    var attempts = 0
        private set
    private var lastProgress = 0L
    private var healthySince: Long? = null
    private var lastPosition: Long? = null

    fun started(now: Long) {
        lastProgress = now
        lastPosition = null
        healthySince = null
    }

    fun check(now: Long, position: Long, playing: Boolean, stopped: Boolean, blocked: Boolean,
              returning: Boolean, providerPaused: Boolean): Action {
        if (blocked) {
            started(now)
            return Action.WAIT
        }
        val moving = playing && position != lastPosition
        lastPosition = position
        if (moving) {
            lastProgress = now
            val since = healthySince ?: now.also { healthySince = it }
            if (now - since >= 60_000) attempts = 0
            return Action.WAIT
        }
        healthySince = null
        val threshold = when {
            stopped -> if (attempts == 0) 2_000L else 6_000L
            returning -> 6_000L
            else -> 30_000L
        }
        if (now - lastProgress < threshold) return Action.WAIT
        if (attempts >= 2 || providerPaused) return Action.STOP
        started(now)
        return if (++attempts == 1) Action.REJOIN else Action.RENEW
    }
}

/** Called under the grid's resolver mutex. Don't burst link requests when several panes fail together. */
internal class MultiLiveRenewalGate {
    private var nextRenewal = 0L
    fun remaining(now: Long) = (nextRenewal - now).coerceAtLeast(0L)
    fun record(now: Long) { nextRenewal = now + 10_000L }
}
