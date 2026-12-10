package com.example.readmymi.mqtt

import com.example.readmymi.SensorData
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttPublishThrottlerTest {

    @Test
    fun `throttles rapid readings per mac and allows independent macs`() {
        val throttler = MqttPublishThrottler()
        val macA = "AA:BB:CC:DD:EE:01"
        val macB = "AA:BB:CC:DD:EE:02"

        assertTrue(throttler.shouldAcceptForPublish(SensorData(macA, temperature = 21.0, humidity = 45.0, battery = 90, timestamp = 100_000L), intervalSeconds = 60, nowMs = 100_000L))
        // Within 60s window for macA -> rejected
        assertFalse(throttler.shouldAcceptForPublish(SensorData(macA, temperature = 21.1, humidity = 45.1, battery = 90, timestamp = 130_000L), intervalSeconds = 60, nowMs = 130_000L))
        // Different macB within same time -> accepted
        assertTrue(throttler.shouldAcceptForPublish(SensorData(macB, temperature = 20.0, humidity = 50.0, battery = 88, timestamp = 130_000L), intervalSeconds = 60, nowMs = 130_000L))
        // After 60s window elapsed for macA -> accepted
        assertTrue(throttler.shouldAcceptForPublish(SensorData(macA, temperature = 21.2, humidity = 45.2, battery = 90, timestamp = 160_000L), intervalSeconds = 60, nowMs = 160_000L))
    }

    @Test
    fun `cached readings are always rejected without advancing throttle window`() {
        val throttler = MqttPublishThrottler()
        val mac = "AA:BB:CC:DD:EE:01"

        val cached = SensorData(mac, temperature = 21.0, humidity = 45.0, battery = 90, timestamp = 100_000L, isCachedReading = true)
        assertFalse(throttler.shouldAcceptForPublish(cached, intervalSeconds = 60, nowMs = 100_000L))

        val live = SensorData(mac, temperature = 21.5, humidity = 46.0, battery = 90, timestamp = 105_000L, isCachedReading = false)
        assertTrue(throttler.shouldAcceptForPublish(live, intervalSeconds = 60, nowMs = 105_000L))
    }

    @Test
    fun `isNewerForState rejects older or equal timestamps`() {
        val throttler = MqttPublishThrottler()
        val mac = "aa:bb:cc:dd:ee:ff"

        assertTrue(throttler.isNewerForState(mac, 1000L))
        throttler.markStatePublished("AA:BB:CC:DD:EE:FF", 1000L)

        assertFalse(throttler.isNewerForState(mac, 1000L))
        assertFalse(throttler.isNewerForState(mac, 999L))
        assertTrue(throttler.isNewerForState(mac, 1001L))
    }

    @Test
    fun `resetPublishWindow reopens immediate publishing while preserving monotonic state timestamps`() {
        val throttler = MqttPublishThrottler()
        val mac = "AA:BB:CC:DD:EE:01"

        assertTrue(throttler.shouldAcceptForPublish(SensorData(mac, temperature = 21.0, humidity = 45.0, battery = 90, timestamp = 100_000L), intervalSeconds = 900, nowMs = 100_000L))
        throttler.markStatePublished(mac, 100_000L)
        assertFalse(throttler.shouldAcceptForPublish(SensorData(mac, temperature = 21.1, humidity = 45.0, battery = 90, timestamp = 105_000L), intervalSeconds = 900, nowMs = 105_000L))

        throttler.resetPublishWindow()

        // Next scan cycle reading (even <900s later) is accepted immediately
        assertTrue(throttler.shouldAcceptForPublish(SensorData(mac, temperature = 21.2, humidity = 45.0, battery = 90, timestamp = 200_000L), intervalSeconds = 900, nowMs = 200_000L))
        // Monotonic state timestamp guard stays intact
        assertFalse(throttler.isNewerForState(mac, 100_000L))
        assertTrue(throttler.isNewerForState(mac, 200_000L))
    }
}
