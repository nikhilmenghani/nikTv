package com.nikhil.niktv.ui

/** A missing channel guide is not an outage. Only repeated request failures quiet the profile. */
internal class LiveGuideRetryPolicy {
    private val channelUntil = LinkedHashMap<Pair<String, String>, Long>()
    private val profileUntil = mutableMapOf<String, Long>()
    private data class FailureStreak(val count: Int, val lastAt: Long)
    private val failureCounts = mutableMapOf<String, FailureStreak>()
    private val channelFailures = LinkedHashMap<Pair<String, String>, FailureStreak>()
    fun retryAt(profile: String, channel: String): Long =
        maxOf(channelUntil[profile to channel] ?: 0L, profileUntil[profile] ?: 0L)
    fun record(profile: String, channel: String, hasProgramme: Boolean, now: Long) {
        profileUntil.remove(profile)
        failureCounts.remove(profile)
        channelFailures.remove(profile to channel)
        if (hasProgramme) {
            channelUntil.remove(profile to channel)
        } else {
            channelUntil[profile to channel] = now + 5 * 60_000L
        }
        trim()
    }

    fun recordFailure(profile: String, channel: String, now: Long,
        authenticationRejected: Boolean = false, providerRetryAt: Long = 0L) {
        val key = profile to channel
        val channelCount = (channelFailures[key]?.takeIf { now - it.lastAt in 0 until 6 * 60 * 60_000L }?.count ?: 0) + 1
        channelFailures[key] = FailureStreak(channelCount.coerceAtMost(8), now)
        channelUntil[key] = maxOf(now + backoff(channelCount), providerRetryAt)
        // Retain the streak across the retry boundary. Resetting it at five
        // minutes made an outage repeat the same burst indefinitely.
        val previous = failureCounts[profile]?.takeIf { now - it.lastAt in 0 until 6 * 60 * 60_000L }
        val count = (previous?.count ?: 0) + 1
        failureCounts[profile] = FailureStreak(count.coerceAtMost(10), now)
        if (authenticationRejected || count >= 3 || providerRetryAt > now) {
            val delay = backoff(if (authenticationRejected) count else count - 2)
            profileUntil[profile] = maxOf(profileUntil[profile] ?: 0L, now + delay, providerRetryAt)
        }
        trim()
    }

    private fun backoff(count: Int): Long =
        (5 * 60_000L * (1L shl (count - 1).coerceIn(0, 4))).coerceAtMost(60 * 60_000L)

    private fun trim() {
        while (channelUntil.size > 512) {
            val key = channelUntil.keys.first()
            channelUntil.remove(key)
            channelFailures.remove(key)
        }
    }
}
