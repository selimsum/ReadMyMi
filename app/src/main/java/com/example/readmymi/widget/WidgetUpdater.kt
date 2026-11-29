package com.example.readmymi.widget

import android.os.SystemClock
import com.example.readmymi.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import android.content.Context
import androidx.glance.appwidget.updateAll

/**
 * Pushes widget refreshes from the scanner and from settings changes.
 *
 * Advertisements can arrive several times per second, so updates are coalesced:
 * a state change passes [force] to refresh immediately, readings are throttled.
 */
object WidgetUpdater {

    private const val MIN_INTERVAL_MS = 10_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lastUpdateAt = AtomicLong(0L)

    fun requestUpdate(context: Context, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val previous = lastUpdateAt.get()
        if (!force && now - previous < MIN_INTERVAL_MS) return
        if (!lastUpdateAt.compareAndSet(previous, now)) return

        val appContext = context.applicationContext
        scope.launch {
            refresh("Sensor") { SensorWidget().updateAll(appContext) }
            refresh("Trend") { TrendWidget().updateAll(appContext) }
        }
    }

    private suspend fun refresh(name: String, block: suspend () -> Unit) {
        runCatching { block() }
            .onFailure { AppLogger.log("Widget", "$name widget update failed: ${it.message}") }
    }
}
