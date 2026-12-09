package com.example.readmymi.mqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectBackoffTest {

    @Test
    fun `exponential growth with zero jitter matches exact powers of two`() {
        val backoff = ReconnectBackoff(
            initialDelayMs = 2_000L,
            maxDelayMs = 300_000L,
            multiplier = 2.0,
            jitterFactor = 0.25,
            randomDouble = { 0.5 } // 2*0.5 - 1 = 0 -> zero jitter
        )

        assertEquals(2_000L, backoff.nextDelayMs(1))
        assertEquals(4_000L, backoff.nextDelayMs(2))
        assertEquals(8_000L, backoff.nextDelayMs(3))
        assertEquals(16_000L, backoff.nextDelayMs(4))
        assertEquals(300_000L, backoff.nextDelayMs(10))
        assertEquals(300_000L, backoff.nextDelayMs(100))
    }

    @Test
    fun `jitter stays within configured 25 percent bounds and never exceeds maxDelayMs`() {
        val minBackoff = ReconnectBackoff(
            initialDelayMs = 2_000L,
            maxDelayMs = 300_000L,
            multiplier = 2.0,
            jitterFactor = 0.25,
            randomDouble = { 0.0 }
        )
        val maxBackoff = ReconnectBackoff(
            initialDelayMs = 2_000L,
            maxDelayMs = 300_000L,
            multiplier = 2.0,
            jitterFactor = 0.25,
            randomDouble = { 1.0 }
        )

        assertEquals(1_500L, minBackoff.nextDelayMs(1))
        assertEquals(2_500L, maxBackoff.nextDelayMs(1))
        assertEquals(225_000L, minBackoff.nextDelayMs(20))
        assertTrue(maxBackoff.nextDelayMs(20) <= 300_000L)
    }
}
