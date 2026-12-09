package com.example.readmymi.mqtt

import kotlin.math.pow
import kotlin.math.roundToLong

class ReconnectBackoff(
    private val initialDelayMs: Long = 2_000L,
    private val maxDelayMs: Long = 300_000L,
    private val multiplier: Double = 2.0,
    private val jitterFactor: Double = 0.25,
    private val randomDouble: () -> Double = { Math.random() }
) {
    fun nextDelayMs(attempt: Int): Long {
        val exp = (attempt - 1).coerceAtLeast(0).coerceAtMost(30)
        val raw = (initialDelayMs.toDouble() * multiplier.pow(exp.toDouble()))
            .coerceAtMost(maxDelayMs.toDouble())
        val rand = randomDouble().coerceIn(0.0, 1.0)
        val jitterOffset = raw * jitterFactor * (2.0 * rand - 1.0)
        return (raw + jitterOffset).roundToLong().coerceIn(500L, maxDelayMs)
    }
}
