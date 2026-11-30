package com.example.readmymi.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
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
import androidx.glance.layout.padding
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
internal fun StatusDot(online: Boolean, size: Dp = 8.dp) {
    Box(
        modifier = GlanceModifier
            .size(size)
            .background(if (online) GlanceTheme.colors.primary else GlanceTheme.colors.error)
            .cornerRadius(size / 2),
    ) {}
}

/** Quiet state chip for layouts wide enough to spell the state out. */
@Composable
internal fun StatusPill(online: Boolean, label: String) {
    val context = LocalContext.current
    val tint = if (online) GlanceTheme.colors.primary else GlanceTheme.colors.error
    val fill = remember(context) {
        Glass.translucent(context, R.color.widget_on_surface, dayAlpha = 0.07f, nightAlpha = 0.12f)
    }
    Box(
        modifier = GlanceModifier
            .cornerRadius(10.dp)
            .background(fill)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(online, size = 6.dp)
            Spacer(GlanceModifier.width(5.dp))
            Text(
                text = label,
                style = TextStyle(color = tint, fontSize = 10.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun DeviceNameRow(name: String, online: Boolean, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(online, size = 7.dp)
        Spacer(GlanceModifier.width(7.dp))
        Text(
            text = name,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = 12.sp,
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
        Spacer(GlanceModifier.width(3.dp))
        Text(
            text = WidgetFormat.unitLabel(unit),
            style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = (fontSize.value / 2.7f).coerceAtLeast(11f).sp,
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
    iconSize: Dp = 15.dp,
    valueSize: TextUnit = 13.sp,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = contentDescription,
            modifier = GlanceModifier.size(iconSize),
            colorFilter = ColorFilter.tint(tint),
        )
        Spacer(GlanceModifier.width(5.dp))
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
internal fun HumidityMetric(humidity: Float, iconSize: Dp = 15.dp, valueSize: TextUnit = 13.sp) {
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
internal fun BatteryMetric(battery: Int, iconSize: Dp = 15.dp, valueSize: TextUnit = 13.sp) {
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
internal fun VerticalRule(height: Dp = 14.dp) {
    Box(
        modifier = GlanceModifier
            .width(1.dp)
            .height(height)
            .background(Glass.hairline()),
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
            modifier = GlanceModifier.size(26.dp),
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
        Spacer(GlanceModifier.height(3.dp))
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

/** Short state word for the chip, without the freshness suffix. */
internal fun stateLabel(context: Context, reading: WidgetReading): String = when {
    !reading.isScannerRunning -> context.getString(R.string.widget_state_scanner_off)
    reading.isOnline -> context.getString(R.string.widget_state_online)
    else -> context.getString(R.string.widget_state_offline)
}