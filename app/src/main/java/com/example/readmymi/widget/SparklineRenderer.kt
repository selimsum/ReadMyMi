package com.example.readmymi.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the widget trend chart into a Bitmap. Glance has no canvas primitive,
 * so the curve is drawn once per update and handed to the widget as an image.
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
        val verticalPadding = 6f * density
        val horizontalPadding = 4f * density
        val plotHeight = height - verticalPadding * 2
        val plotWidth = width - horizontalPadding * 2

        val min = points.min()
        val max = points.max()
        val span = max(max - min, 0.5f)

        fun yOf(value: Float) = verticalPadding + plotHeight * (1f - (value - min) / span)

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridColor
            strokeWidth = density
            pathEffect = DashPathEffect(floatArrayOf(2f * density, 4f * density), 0f)
        }
        for (row in 1..2) {
            val y = verticalPadding + plotHeight * row / 3f
            canvas.drawLine(0f, y, width, y, gridPaint)
        }

        val step = plotWidth / (points.size - 1)
        val coords = points.mapIndexed { index, value ->
            (horizontalPadding + index * step) to yOf(value)
        }
        val linePath = smoothPath(coords, verticalPadding, height - verticalPadding)

        val areaPath = Path(linePath).apply {
            lineTo(coords.last().first, height)
            lineTo(coords.first().first, height)
            close()
        }
        val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, verticalPadding, 0f, height,
                fillColor, fillColor and 0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(areaPath, areaPaint)

        val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 5f * density
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            alpha = 34
        }
        canvas.drawPath(linePath, bloomPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 1.75f * density
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawPath(linePath, linePaint)

        val lastX = coords.last().first
        val lastY = coords.last().second
        val haloRadius = 9f * density
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                lastX, lastY, haloRadius,
                (lineColor and 0x00FFFFFF) or 0x59000000, 0x00000000,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(lastX, lastY, haloRadius, haloPaint)
        canvas.drawCircle(lastX, lastY, 3f * density,
            linePaint.apply { style = Paint.Style.FILL })

        return bitmap
    }

    /** Catmull-Rom spline through the samples, with control points clamped to the plot. */
    private fun smoothPath(points: List<Pair<Float, Float>>, top: Float, bottom: Float): Path {
        val path = Path()
        path.moveTo(points.first().first, points.first().second)
        for (i in 0 until points.size - 1) {
            val p0 = points[max(i - 1, 0)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[min(i + 2, points.size - 1)]
            path.cubicTo(
                p1.first + (p2.first - p0.first) / 6f,
                (p1.second + (p2.second - p0.second) / 6f).coerceIn(top, bottom),
                p2.first - (p3.first - p1.first) / 6f,
                (p2.second - (p3.second - p1.second) / 6f).coerceIn(top, bottom),
                p2.first,
                p2.second,
            )
        }
        return path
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