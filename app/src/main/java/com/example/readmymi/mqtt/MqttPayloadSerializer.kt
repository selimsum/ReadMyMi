package com.example.readmymi.mqtt

import com.example.readmymi.SensorData
import com.example.readmymi.data.MqttOutboxEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class HistoryChunk(
    val ids: List<Long>,
    val payload: String,
    val newestEntry: MqttOutboxEntity
)

object MqttPayloadSerializer {
    const val DEFAULT_TOPIC_PREFIX = "readmymi"
    const val MAX_HISTORY_PAYLOAD_BYTES = 950_000

    fun normalizePrefix(prefix: String): String {
        val cleaned = prefix.trim().trim('/')
        return cleaned.ifEmpty { DEFAULT_TOPIC_PREFIX }
    }

    fun normalizeMac(mac: String): String {
        return mac.trim().uppercase(Locale.US)
    }

    fun stateTopic(prefix: String, mac: String): String {
        return "${normalizePrefix(prefix)}/${normalizeMac(mac)}/state"
    }

    fun historyTopic(prefix: String, mac: String): String {
        return "${normalizePrefix(prefix)}/${normalizeMac(mac)}/history"
    }

    fun statusTopic(prefix: String): String {
        return "${normalizePrefix(prefix)}/status"
    }

    fun formatRoundedNumber(value: Double, decimals: Int = 2): String {
        if (!value.isFinite()) return "0"
        val bd = BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP)
        if (bd.compareTo(BigDecimal.ZERO) == 0) {
            return "0"
        }
        return bd.stripTrailingZeros().toPlainString()
    }

    fun serializeState(data: SensorData): String {
        val mac = escapeJson(normalizeMac(data.macAddress))
        val tempStr = formatRoundedNumber(data.temperature, 2)
        val humStr = formatRoundedNumber(data.humidity, 2)
        val batt = data.battery.coerceIn(0, 100)
        return "{\"mac\":\"$mac\",\"temp_c\":$tempStr,\"hum\":$humStr,\"batt\":$batt,\"ts\":${data.timestamp},\"cached\":${data.isCachedReading}}"
    }

    fun serializeHistoryItem(
        ts: Long,
        tempC: Double,
        hum: Double,
        batt: Int
    ): String {
        val tempStr = formatRoundedNumber(tempC, 2)
        val humStr = formatRoundedNumber(hum, 2)
        val clampedBatt = batt.coerceIn(0, 100)
        return "{\"ts\":$ts,\"temp_c\":$tempStr,\"hum\":$humStr,\"batt\":$clampedBatt}"
    }

    fun chunkHistoryEntries(
        entries: List<MqttOutboxEntity>,
        maxBytes: Int = MAX_HISTORY_PAYLOAD_BYTES
    ): List<HistoryChunk> {
        if (entries.isEmpty()) return emptyList()
        val sorted = entries.sortedWith(compareBy<MqttOutboxEntity>({ it.timestamp }, { it.id }))
        val chunks = mutableListOf<HistoryChunk>()

        var currentBuilder = StringBuilder("[")
        var currentBytes = 2 // '[' + ']'
        var currentIds = mutableListOf<Long>()
        var currentNewest: MqttOutboxEntity? = null

        for (entry in sorted) {
            val itemJson = serializeHistoryItem(
                ts = entry.timestamp,
                tempC = entry.temperature,
                hum = entry.humidity,
                batt = entry.battery
            )
            val itemBytes = itemJson.toByteArray(Charsets.UTF_8).size
            val separatorBytes = if (currentIds.isEmpty()) 0 else 1

            if (currentIds.isNotEmpty() && currentBytes + separatorBytes + itemBytes > maxBytes) {
                currentBuilder.append(']')
                chunks.add(
                    HistoryChunk(
                        ids = currentIds,
                        payload = currentBuilder.toString(),
                        newestEntry = currentNewest!!
                    )
                )
                currentBuilder = StringBuilder("[")
                currentBytes = 2
                currentIds = mutableListOf()
                currentNewest = null
            }

            if (currentIds.isNotEmpty()) {
                currentBuilder.append(',')
                currentBytes += 1
            }
            currentBuilder.append(itemJson)
            currentBytes += itemBytes
            currentIds.add(entry.id)
            currentNewest = entry
        }

        if (currentIds.isNotEmpty()) {
            currentBuilder.append(']')
            chunks.add(
                HistoryChunk(
                    ids = currentIds,
                    payload = currentBuilder.toString(),
                    newestEntry = currentNewest!!
                )
            )
        }

        return chunks
    }

    fun serializeStatusOnline(ts: Long): String {
        return "{\"online\":true,\"ts\":$ts}"
    }

    fun serializeStatusOffline(ts: Long, isLwt: Boolean = false): String {
        return if (isLwt) {
            "{\"online\":false,\"ts\":$ts,\"lwt\":true}"
        } else {
            "{\"online\":false,\"ts\":$ts}"
        }
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }
}
