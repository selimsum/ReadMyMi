package com.example.readmymi.mqtt

import com.example.readmymi.SensorData
import java.util.concurrent.ConcurrentHashMap

class MqttPublishThrottler {
    private val lastAcceptedMs = ConcurrentHashMap<String, Long>()
    private val latestStateTs = ConcurrentHashMap<String, Long>()

    fun shouldAcceptForPublish(
        data: SensorData,
        intervalSeconds: Int,
        nowMs: Long = data.timestamp
    ): Boolean {
        if (data.isCachedReading) return false
        val mac = MqttPayloadSerializer.normalizeMac(data.macAddress)
        val minIntervalMs = intervalSeconds.coerceAtLeast(10) * 1000L
        var accepted = false
        lastAcceptedMs.compute(mac) { _, previous ->
            if (previous == null || nowMs - previous >= minIntervalMs) {
                accepted = true
                nowMs
            } else {
                previous
            }
        }
        return accepted
    }

    fun isNewerForState(mac: String, timestamp: Long): Boolean {
        val normalized = MqttPayloadSerializer.normalizeMac(mac)
        val lastTs = latestStateTs[normalized] ?: Long.MIN_VALUE
        return timestamp > lastTs
    }

    fun markStatePublished(mac: String, timestamp: Long) {
        val normalized = MqttPayloadSerializer.normalizeMac(mac)
        latestStateTs.compute(normalized) { _, previous ->
            if (previous == null || timestamp > previous) timestamp else previous
        }
    }

    fun resetPublishWindow() {
        lastAcceptedMs.clear()
    }

    fun reset() {
        lastAcceptedMs.clear()
        latestStateTs.clear()
    }
}
