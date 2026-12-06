package com.nikhil.niktv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveGuideRetryPolicyTest {
    @Test fun emptyChannelWaitsFiveMinutesWithoutBlockingOthers() {
        val policy = LiveGuideRetryPolicy()
        policy.record("wio", "1", false, 1000)
        assertEquals(301_000L, policy.retryAt("wio", "1"))
        assertEquals(0L, policy.retryAt("wio", "2"))
    }
    @Test fun threeEmptyChannelsDoNotHideGuidesOnOtherChannels() {
        val policy = LiveGuideRetryPolicy()
        (1..3).forEach { policy.record("wio", "$it", false, 1000) }
        assertEquals(0L, policy.retryAt("wio", "4"))
        assertEquals(301_000L, policy.retryAt("wio", "1"))
        assertEquals(0L, policy.retryAt("nikhil", "4"))
    }
    @Test fun threeRequestFailuresStillPauseOnlyTheirProfile() {
        val policy = LiveGuideRetryPolicy()
        (1..3).forEach { policy.recordFailure("wio", "$it", 1000) }
        assertEquals(301_000L, policy.retryAt("wio", "4"))
        assertEquals(0L, policy.retryAt("nikhil", "4"))
    }
    @Test fun successfulForcedFetchClearsProfilePause() {
        val policy = LiveGuideRetryPolicy()
        (1..3).forEach { policy.recordFailure("wio", "$it", 1000) }
        policy.record("wio", "4", true, 2000)
        assertEquals(0L, policy.retryAt("wio", "4"))
        assertEquals(301_000L, policy.retryAt("wio", "1"))
    }
    @Test fun validResponseWithoutGuideResetsConsecutiveRequestFailures() {
        val policy = LiveGuideRetryPolicy()
        (1..2).forEach { policy.recordFailure("wio", "$it", 1000) }
        policy.record("wio", "3", false, 2000)
        policy.recordFailure("wio", "4", 3000)
        assertEquals(0L, policy.retryAt("wio", "5"))
    }
    @Test fun continuingFailuresProgressivelyBackOffAcrossRetryBoundaries() {
        val policy = LiveGuideRetryPolicy()
        policy.recordFailure("wio", "1", 0)
        assertEquals(300_000L, policy.retryAt("wio", "1"))
        policy.recordFailure("wio", "1", 301_000L)
        assertEquals(901_000L, policy.retryAt("wio", "1"))
        policy.recordFailure("wio", "1", 902_000L)
        assertEquals(2_102_000L, policy.retryAt("wio", "1"))
        assertEquals(1_202_000L, policy.retryAt("wio", "other"))
        policy.recordFailure("wio", "other", 1_203_000L)
        assertEquals(1_803_000L, policy.retryAt("wio", "third"))
        assertEquals(0L, policy.retryAt("another portal", "1"))
    }
    @Test fun authenticationDenialImmediatelyQuietsOtherChannelsAndHonoursProviderDeadline() {
        val policy = LiveGuideRetryPolicy()
        policy.recordFailure("wio", "1", 1000, authenticationRejected = true)
        assertEquals(301_000L, policy.retryAt("wio", "newly scrolled channel"))
        policy.recordFailure("wio", "2", 302_000L, authenticationRejected = true, providerRetryAt = 3_902_000L)
        assertEquals(3_902_000L, policy.retryAt("wio", "3"))
    }
    @Test fun longFailureStreakIsBoundedAndAHealthyGuideResetsIt() {
        val policy = LiveGuideRetryPolicy()
        repeat(12) { policy.recordFailure("wio", "1", it * 3_600_001L, authenticationRejected = true) }
        val now = 11 * 3_600_001L
        assertEquals(now + 3_600_000L, policy.retryAt("wio", "new"))
        policy.record("wio", "1", true, now + 1)
        assertEquals(0L, policy.retryAt("wio", "1"))
        policy.recordFailure("wio", "1", now + 2, authenticationRejected = true)
        assertEquals(now + 2 + 300_000L, policy.retryAt("wio", "1"))
    }
}
