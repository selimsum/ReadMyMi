package com.example.readmymi.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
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
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import com.example.readmymi.MainActivity
import com.example.readmymi.R
import kotlin.math.roundToInt

/**
 * Reading + 24-hour temperature trend. Intended for 4x2 and larger; the chart
 * height and footer grow with the available space.
 */
class TrendWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_loading) {

    override val sizeMode = SizeMode.Responsive(
        setOf(
            DpSize(250.dp, 110.dp),
            DpSize(320.dp, 110.dp),
            DpSize(250.dp, 180.dp),
            DpSize(320.dp, 180.dp),
            DpSize(250.dp, 250.dp),
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadSnapshot(context, includeTrend = true)
        provideContent { TrendWidgetContent(snapshot) }
    }
}

class TrendWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrendWidget()
}

@Composable
private fun TrendWidgetContent(snapshot: WidgetSnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val reading = snapshot.reading
    val short = size.height < 150.dp
    val contentPadding = if (short) 12.dp else 16.dp
    val chartHeight = when {
        short -> 30.dp
        size.height >= 220.dp -> 92.dp
        else -> 56.dp
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .padding(contentPadding)
            .clickable(actionStartActivity(MainActivity::class.java)),
    ) {
        if (reading == null) {
            EmptyState(
                title = context.getString(R.string.widget_no_sensor),
                message = context.getString(R.string.widget_no_sensor_hint),
            )
        } else {
            Column(
                modifier = GlanceModifier.fillMaxSize(),
                verticalAlignment = if (short) Alignment.Top else Alignment.CenterVertically,
            ) {
                DeviceNameRow(reading.displayName(), reading.isOnline) {
                    Caption(context.getString(R.string.widget_trend_window))
                }
                Spacer(GlanceModifier.height(if (short) 4.dp else 8.dp))
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        TemperatureValue(
                            celsius = reading.temperatureC,
                            unit = snapshot.tempUnit,
                            fontSize = if (short) 26.sp else 32.sp,
                        )
                    }
                    HumidityMetric(reading.humidity, valueSize = 14.sp)
                    Spacer(GlanceModifier.width(14.dp))
                    BatteryMetric(reading.battery, valueSize = 14.sp)
                }
                Spacer(GlanceModifier.height(if (short) 4.dp else 8.dp))
                TrendChart(snapshot, chartHeight, contentPadding)
                if (!short) {
                    Spacer(GlanceModifier.height(8.dp))
                    Caption(statusLine(context, reading))
                }
            }
        }
    }
}

@Composable
private fun TrendChart(snapshot: WidgetSnapshot, chartHeight: Dp, contentPadding: Dp) {
    val context = LocalContext.current
    val size = LocalSize.current
    val values = snapshot.trend.map { it.temperatureC }

    if (values.size < 2) {
        Box(
            modifier = GlanceModifier.fillMaxWidth().height(chartHeight),
            contentAlignment = Alignment.Center,
        ) {
            Caption(context.getString(R.string.widget_no_trend))
        }
        return
    }

    val density = context.resources.displayMetrics.density
    val widthPx = ((size.width - contentPadding * 2).value * density).roundToInt()
    val heightPx = (chartHeight.value * density).roundToInt()
    val lineColor = GlanceTheme.colors.primary.getColor(context).toArgb()
    val fillColor = (lineColor and 0x00FFFFFF) or 0x40000000
    val gridColor = (GlanceTheme.colors.outline.getColor(context).toArgb() and 0x00FFFFFF) or 0x33000000

    val bitmap = remember(values, widthPx, heightPx, lineColor) {
        SparklineRenderer.render(values, widthPx, heightPx, density, lineColor, fillColor, gridColor)
    }
    if (bitmap != null) {
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = context.getString(R.string.widget_trend_chart_description),
            modifier = GlanceModifier.fillMaxWidth().height(chartHeight),
            contentScale = ContentScale.FillBounds,
        )
    }
}
