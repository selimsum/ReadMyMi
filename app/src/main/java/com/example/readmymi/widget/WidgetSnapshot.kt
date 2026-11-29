package com.example.readmymi.widget

import android.content.Context
import com.example.readmymi.PrefsManager
import com.example.readmymi.SensorForegroundService
import com.example.readmymi.data.SensorDatabase
import kotlinx.coroutines.flow.first

/**
 * Reading shown by the widgets. Temperatures stay in Celsius; conversion to the
 * user's unit happens at render time so a unit change needs no data reload.
 */
data class WidgetReading(
    val macAddress: String,
    val temperatureC: Float,
    val humidity: Float,
    val battery: Int,
    val timestamp: Long,
    val deviceName: String = "",
    val isOnline: Boolean = false,
    val isScannerRunning: Boolean = false,
)

data class TrendSample(val timestamp: Long, val temperatureC: Float)

data class WidgetSnapshot(
    val reading: WidgetReading?,
    val tempUnit: String,
    val trend: List<TrendSample>,
) {
    companion object {
        const val TREND_WINDOW_MS = 24 * 60 * 60 * 1000L
    }
}

object WidgetSnapshotLoader {

    suspend fun load(context: Context, includeTrend: Boolean): WidgetSnapshot {
        val prefs = PrefsManager(context)
        val unit = prefs.tempUnit
        val mac = prefs.lastMac
        if (mac.isEmpty()) return WidgetSnapshot(null, unit, emptyList())

        val dao = SensorDatabase.getDatabase(context).sensorDao()

        // Live in-memory reading wins when it is newer than the last row persisted
        // to Room: writes are bucketed to 10-minute intervals, so the DB can lag.
        val live = SensorForegroundService.liveSensorData.value
            ?.takeIf { it.macAddress == mac }
            ?.let {
                WidgetReading(
                    macAddress = mac,
                    temperatureC = it.temperature.toFloat(),
                    humidity = it.humidity.toFloat(),
                    battery = it.battery,
                    timestamp = it.timestamp,
                )
            }
        val stored = dao.getLatest(mac).first()
            ?.let {
                WidgetReading(
                    macAddress = mac,
                    temperatureC = it.temperature,
                    humidity = it.humidity,
                    battery = it.battery,
                    timestamp = it.timestamp,
                )
            }

        val newest = listOfNotNull(live, stored).maxByOrNull { it.timestamp }
            ?: return WidgetSnapshot(null, unit, emptyList())

        val scannerRunning = SensorForegroundService.isServiceRunning
        val isFresh = System.currentTimeMillis() - newest.timestamp <=
            prefs.effectiveOfflineTimeoutMinutes * 60_000L

        val reading = newest.copy(
            deviceName = prefs.getDeviceName(mac),
            isOnline = scannerRunning && isFresh && !prefs.getWasOffline(mac),
            isScannerRunning = scannerRunning,
        )

        val trend = if (includeTrend) {
            val end = System.currentTimeMillis()
            dao.getHistory(mac, end - WidgetSnapshot.TREND_WINDOW_MS, end).first()
                .map { TrendSample(it.timestamp, it.temperature) }
        } else {
            emptyList()
        }

        return WidgetSnapshot(reading, unit, trend)
    }
}
