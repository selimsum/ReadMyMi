package com.example.readmymi.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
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
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.readmymi.MainActivity
import com.example.readmymi.R

/**
 * Current-reading widget. Adapts between a square layout (2x2 … 4x4) and a
 * wide layout (4x2) so the same widget suits any launcher cell.
 */
class SensorWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_loading) {

    override val sizeMode = SizeMode.Responsive(
        setOf(
            DpSize(110.dp, 110.dp),
            DpSize(180.dp, 110.dp),
            DpSize(250.dp, 110.dp),
            DpSize(320.dp, 110.dp),
            DpSize(250.dp, 250.dp),
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadSnapshot(context, includeTrend = false)
        provideContent { SensorWidgetContent(snapshot) }
    }
}

class SensorWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SensorWidget()
}

@Composable
private fun SensorWidgetContent(snapshot: WidgetSnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val reading = snapshot.reading
    val short = size.height < 150.dp
    val contentPadding = if (short) 12.dp else 16.dp

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .padding(contentPadding)
            .clickable(actionStartActivity(MainActivity::class.java)),
    ) {
        when {
            reading == null -> EmptyState(
                title = context.getString(R.string.widget_no_sensor),
                message = context.getString(R.string.widget_no_sensor_hint),
            )

            size.width >= 200.dp && short -> WideReading(snapshot, reading)

            else -> SquareReading(snapshot, reading, short)
        }
    }
}

@Composable
private fun SquareReading(snapshot: WidgetSnapshot, reading: WidgetReading, short: Boolean) {
    val context = LocalContext.current
    val gap = if (short) 4.dp else 8.dp

    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = if (short) Alignment.Top else Alignment.CenterVertically,
    ) {
        DeviceNameRow(reading.displayName(), reading.isOnline)
        Spacer(GlanceModifier.height(gap))
        TemperatureValue(
            celsius = reading.temperatureC,
            unit = snapshot.tempUnit,
            fontSize = if (short) 28.sp else 42.sp,
        )
        Spacer(GlanceModifier.height(gap))
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HumidityMetric(reading.humidity)
            Spacer(GlanceModifier.width(14.dp))
            BatteryMetric(reading.battery)
        }
        if (!short) {
            Spacer(GlanceModifier.height(10.dp))
            Caption(statusLine(context, reading))
        }
    }
}

@Composable
private fun WideReading(snapshot: WidgetSnapshot, reading: WidgetReading) {
    Row(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            DeviceNameRow(reading.displayName(), reading.isOnline)
            Spacer(GlanceModifier.height(2.dp))
            TemperatureValue(
                celsius = reading.temperatureC,
                unit = snapshot.tempUnit,
                fontSize = 34.sp,
            )
        }
        Spacer(GlanceModifier.width(12.dp))
        Column {
            HumidityMetric(reading.humidity, valueSize = 14.sp)
            Spacer(GlanceModifier.height(6.dp))
            BatteryMetric(reading.battery, valueSize = 14.sp)
            Spacer(GlanceModifier.height(6.dp))
            Text(
                text = WidgetFormat.age(reading.timestamp),
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

internal fun WidgetReading.displayName(): String = deviceName.ifBlank { macAddress }
