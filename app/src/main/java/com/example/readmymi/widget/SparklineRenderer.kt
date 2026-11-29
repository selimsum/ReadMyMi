package com.example.readmymi.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders the widget trend chart into a Bitmap. Glance has no canvas primitive,
 * so the polyline is drawn once per update and handed to the widget as an image.
 */
object SparklineRenderer {

    fun render(
        values: List<Float>,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        lineColor: Int,
        fillColor: Int,
        gridColor: Int,
    ): Bitmap? {
        if (values.size < 2 || widthPx < 8 || heightPx < 8) return null

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val points = bucketAverage(values, widthPx)
        if (points.size < 2) return null

        val width = widthPx.toFloat()
        val height = heightPx.toFloat()
        val verticalPadding = 5f * density
        val plotHeight = height - verticalPadding * 2

        val min = points.min()
        val max = points.max()
        val span = max(max - min, 0.5f)

        fun yOf(value: Float) = verticalPadding + plotHeight * (1f - (value - min) / span)

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridColor
            strokeWidth = density
        }
        for (row in 0..2) {
            val y = verticalPadding + plotHeight * row / 2f
            canvas.drawLine(0f, y, width, y, gridPaint)
        }

        val linePath = Path()
        val step = width / (points.size - 1)
        points.forEachIndexed { index, value ->
            val x = index * step
            val y = yOf(value)
            if (index == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }

        val areaPath = Path(linePath).apply {
            lineTo(width, height)
            lineTo(0f, height)
            close()
        }
        val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, height,
                fillColor, fillColor and 0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(areaPath, areaPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawPath(linePath, linePaint)

        canvas.drawCircle((points.size - 1) * step, yOf(points.last()), 3.5f * density,
            linePaint.apply { style = Paint.Style.FILL })

        return bitmap
    }

    /** Averages samples into at most one point per 2px so peaks survive shrinking. */
    internal fun bucketAverage(values: List<Float>, maxPoints: Int): List<Float> {
        val limit = max(maxPoints / 2, 2)
        if (values.size <= limit) return values

        val bucketSize = values.size.toFloat() / limit
        return (0 until limit).map { index ->
            val from = (index * bucketSize).roundToInt().coerceIn(0, values.size - 1)
            val to = ((index + 1) * bucketSize).roundToInt().coerceIn(from + 1, values.size)
            var sum = 0f
            for (i in from until to) sum += values[i]
            sum / (to - from)
        }
    }
}
