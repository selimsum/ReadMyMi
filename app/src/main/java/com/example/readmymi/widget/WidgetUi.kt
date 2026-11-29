package com.example.readmymi.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.readmymi.AppLogger
import com.example.readmymi.PercentFormatter
import com.example.readmymi.PrefsManager
import com.example.readmymi.R
import com.example.readmymi.TemperatureConverter
import java.util.Locale

/** Pure formatting helpers shared by both widgets. */
internal object WidgetFormat {

    fun temperature(celsius: Float, unit: String): String =
        String.format(Locale.getDefault(), "%.1f", TemperatureConverter.convert(celsius.toDouble(), unit))

    fun unitLabel(unit: String): String = if (unit == "F") "°F" else "°C"

    fun humidity(value: Float): String = PercentFormatter.format(value.toDouble())

    fun battery(value: Int): String = PercentFormatter.format(value)

    /** Compact "5m ago" style age, capped at days so the widget stays glanceable. */
    fun age(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val minutes = ((now - timestamp).coerceAtLeast(0L)) / 60_000L
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "${minutes}m ago"
            minutes < 60 * 24 -> "${minutes / 60}h ago"
            else -> "${minutes / (60 * 24)}d ago"
        }
    }
}

/** Loads a snapshot without ever letting a Room or BLE failure break the widget. */
internal suspend fun loadSnapshot(context: Context, includeTrend: Boolean): WidgetSnapshot =
    runCatching { WidgetSnapshotLoader.load(context, includeTrend) }
        .getOrElse {
            AppLogger.log("Widget", "Snapshot load failed: ${it.message}")
            WidgetSnapshot(null, PrefsManager(context).tempUnit, emptyList())
        }

@Composable
internal fun StatusDot(online: Boolean) {
    Box(
        modifier = GlanceModifier
            .size(8.dp)
            .background(if (online) GlanceTheme.colors.primary else GlanceTheme.colors.error)
            .cornerRadius(4.dp),
    ) {}
}

@Composable
internal fun DeviceNameRow(name: String, online: Boolean, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(online)
        Spacer(GlanceModifier.width(8.dp))
        Text(
            text = name,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
        if (trailing != null) {
            Spacer(GlanceModifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
internal fun TemperatureValue(celsius: Float, unit: String, fontSize: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = WidgetFormat.temperature(celsius, unit),
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(2.dp))
        Text(
            text = WidgetFormat.unitLabel(unit),
            style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = (fontSize.value / 2.4f).coerceAtLeast(11f).sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
internal fun Metric(
    iconRes: Int,
    value: String,
    contentDescription: String,
    tint: ColorProvider,
    iconSize: Dp = 16.dp,
    valueSize: TextUnit = 13.sp,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = contentDescription,
            modifier = GlanceModifier.size(iconSize),
            colorFilter = ColorFilter.tint(tint),
        )
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = value,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = valueSize,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
internal fun HumidityMetric(humidity: Float, iconSize: Dp = 16.dp, valueSize: TextUnit = 13.sp) {
    Metric(
        iconRes = R.drawable.ic_widget_humidity,
        value = WidgetFormat.humidity(humidity),
        contentDescription = "Humidity",
        tint = GlanceTheme.colors.primary,
        iconSize = iconSize,
        valueSize = valueSize,
    )
}

@Composable
internal fun BatteryMetric(battery: Int, iconSize: Dp = 16.dp, valueSize: TextUnit = 13.sp) {
    Metric(
        iconRes = R.drawable.ic_widget_battery,
        value = WidgetFormat.battery(battery),
        contentDescription = "Battery",
        tint = if (battery < 20) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant,
        iconSize = iconSize,
        valueSize = valueSize,
    )
}

@Composable
internal fun Caption(text: String) {
    Text(
        text = text,
        style = TextStyle(
            color = GlanceTheme.colors.onSurfaceVariant,
            fontSize = 11.sp,
        ),
        maxLines = 1,
    )
}

@Composable
internal fun HorizontalRule() {
    Box(
        modifier = GlanceModifier
            .fillMaxWidth()
            .height(1.dp)
            .background(GlanceTheme.colors.outline),
    ) {}
}

@Composable
internal fun EmptyState(title: String, message: String) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_app_logo_png),
            contentDescription = null,
            modifier = GlanceModifier.size(28.dp),
        )
        Spacer(GlanceModifier.height(8.dp))
        Text(
            text = title,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = message,
            style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            ),
            maxLines = 3,
        )
    }
}

/** Status line mirroring the dashboard: scanner state plus reading freshness. */
internal fun statusLine(context: Context, reading: WidgetReading): String {
    val age = WidgetFormat.age(reading.timestamp)
    return when {
        !reading.isScannerRunning -> context.getString(R.string.widget_status_scanner_off, age)
        reading.isOnline -> context.getString(R.string.widget_status_online, age)
        else -> context.getString(R.string.widget_status_offline, age)
    }
}
