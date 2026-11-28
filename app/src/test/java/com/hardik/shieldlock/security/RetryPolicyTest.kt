package com.hardik.shieldlock.security

import org.junit.Assert.assertEquals
import org.junit.Test

class RetryPolicyTest {
    @Test fun noDelayBeforeFifthFailure() {
        assertEquals(0L, RetryPolicy.delayMillis(0))
        assertEquals(0L, RetryPolicy.delayMillis(4))
    }

    @Test fun delayIncreasesAcrossFailureTiers() {
        assertEquals(15_000L, RetryPolicy.delayMillis(5))
        assertEquals(15_000L, RetryPolicy.delayMillis(6))
        assertEquals(30_000L, RetryPolicy.delayMillis(7))
        assertEquals(30_000L, RetryPolicy.delayMillis(9))
        assertEquals(60_000L, RetryPolicy.delayMillis(10))
        assertEquals(60_000L, RetryPolicy.delayMillis(12))
    }

    @Test fun delayIsCappedAtFiveMinutes() {
        assertEquals(300_000L, RetryPolicy.delayMillis(13))
        assertEquals(300_000L, RetryPolicy.delayMillis(100))
    }
}
