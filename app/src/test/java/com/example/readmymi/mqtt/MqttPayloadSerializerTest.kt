package com.example.readmymi.mqtt

import com.example.readmymi.SensorData
import com.example.readmymi.data.MqttOutboxEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttPayloadSerializerTest {

    @Test
    fun `normalizePrefix trims slashes and whitespace and defaults blank`() {
        assertEquals("readmymi", MqttPayloadSerializer.normalizePrefix(""))
        assertEquals("readmymi", MqttPayloadSerializer.normalizePrefix("  /  "))
        assertEquals("readmymi", MqttPayloadSerializer.normalizePrefix(" /readmymi/ "))
        assertEquals("home/sensors", MqttPayloadSerializer.normalizePrefix("/home/sensors/"))
    }

    @Test
    fun `topic builders uppercase mac and apply prefix`() {
        assertEquals(
            "readmymi/AA:BB:CC:DD:EE:FF/state",
            MqttPayloadSerializer.stateTopic("readmymi", "aa:bb:cc:dd:ee:ff")
        )
        assertEquals(
            "home/AA:BB:CC:DD:EE:FF/history",
            MqttPayloadSerializer.historyTopic("/home/", "aa:bb:cc:dd:ee:ff")
        )
        assertEquals(
            "readmymi/status",
            MqttPayloadSerializer.statusTopic("")
        )
    }

    @Test
    fun `serializeState matches exact wire contract and rounds to 2 decimals`() {
        val data = SensorData(
            macAddress = "aa:bb:cc:dd:ee:ff",
            deviceName = "Living Room",
            temperature = 22.354,
            humidity = 43.2f.toDouble(),
            battery = 87,
            timestamp = 1733760000000L,
            isCachedReading = false
        )

        val json = MqttPayloadSerializer.serializeState(data)
        assertEquals(
            "{\"mac\":\"AA:BB:CC:DD:EE:FF\",\"temp_c\":22.35,\"hum\":43.2,\"batt\":87,\"ts\":1733760000000,\"cached\":false}",
            json
        )
    }

    @Test
    fun `serializeState handles negative zero, trailing zero, battery clamp, and cached true`() {
        val data = SensorData(
            macAddress = "11:22:33:44:55:66",
            temperature = -0.001,
            humidity = 50.00,
            battery = 150,
            timestamp = 1733760005000L,
            isCachedReading = true
        )

        val json = MqttPayloadSerializer.serializeState(data)
        assertEquals(
            "{\"mac\":\"11:22:33:44:55:66\",\"temp_c\":0,\"hum\":50,\"batt\":100,\"ts\":1733760005000,\"cached\":true}",
            json
        )
    }

    @Test
    fun `serializeStatus payloads match exact wire contract`() {
        assertEquals(
            "{\"online\":true,\"ts\":1733760000000}",
            MqttPayloadSerializer.serializeStatusOnline(1733760000000L)
        )
        assertEquals(
            "{\"online\":false,\"ts\":1733760001000}",
            MqttPayloadSerializer.serializeStatusOffline(1733760001000L, isLwt = false)
        )
        assertEquals(
            "{\"online\":false,\"ts\":1733760001000,\"lwt\":true}",
            MqttPayloadSerializer.serializeStatusOffline(1733760001000L, isLwt = true)
        )
    }

    @Test
    fun `chunkHistoryEntries sorts chronologically and respects maxBytes`() {
        val entries = listOf(
            MqttOutboxEntity(id = 3, macAddress = "AA:BB:CC:DD:EE:FF", temperature = 22.3, humidity = 44.0, battery = 85, timestamp = 3000L),
            MqttOutboxEntity(id = 1, macAddress = "AA:BB:CC:DD:EE:FF", temperature = 22.1, humidity = 42.0, battery = 87, timestamp = 1000L),
            MqttOutboxEntity(id = 2, macAddress = "AA:BB:CC:DD:EE:FF", temperature = 22.2, humidity = 43.0, battery = 86, timestamp = 2000L)
        )

        // Single chunk containing all 3 sorted chronologically
        val singleChunk = MqttPayloadSerializer.chunkHistoryEntries(entries, maxBytes = 10_000)
        assertEquals(1, singleChunk.size)
        assertEquals(listOf(1L, 2L, 3L), singleChunk[0].ids)
        assertEquals(3000L, singleChunk[0].newestEntry.timestamp)
        assertEquals(
            "[{\"ts\":1000,\"temp_c\":22.1,\"hum\":42,\"batt\":87}," +
                "{\"ts\":2000,\"temp_c\":22.2,\"hum\":43,\"batt\":86}," +
                "{\"ts\":3000,\"temp_c\":22.3,\"hum\":44,\"batt\":85}]",
            singleChunk[0].payload
        )

        // Small maxBytes forces splitting while keeping every chunk <= maxBytes
        val limit = 60
        val splitChunks = MqttPayloadSerializer.chunkHistoryEntries(entries, maxBytes = limit)
        assertEquals(3, splitChunks.size)
        splitChunks.forEach { chunk ->
            assertTrue(chunk.payload.toByteArray(Charsets.UTF_8).size <= limit)
            assertTrue(chunk.payload.startsWith("[") && chunk.payload.endsWith("]"))
        }
        assertEquals(listOf(1L), splitChunks[0].ids)
        assertEquals(listOf(2L), splitChunks[1].ids)
        assertEquals(listOf(3L), splitChunks[2].ids)
    }
}
