package com.example.readmymi.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class WidgetFormatTest {

    @Test
    fun `temperature respects the selected unit`() {
        val default = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("21.4", WidgetFormat.temperature(21.42f, "C"))
            assertEquals("70.6", WidgetFormat.temperature(21.42f, "F"))
            assertEquals("°C", WidgetFormat.unitLabel("C"))
            assertEquals("°F", WidgetFormat.unitLabel("F"))
        } finally {
            Locale.setDefault(default)
        }
    }

    @Test
    fun `age stays glanceable and never negative`() {
        val now = 1_700_000_000_000L
        assertEquals("just now", WidgetFormat.age(now - 20_000, now))
        assertEquals("5m ago", WidgetFormat.age(now - 5 * 60_000, now))
        assertEquals("3h ago", WidgetFormat.age(now - 3 * 60 * 60_000, now))
        assertEquals("2d ago", WidgetFormat.age(now - 2 * 24 * 60 * 60_000, now))
        assertEquals("just now", WidgetFormat.age(now + 60_000, now))
    }

    @Test
    fun `trend downsampling keeps the sample count bounded`() {
        val values = (0 until 500).map { it.toFloat() }

        val bucketed = SparklineRenderer.bucketAverage(values, maxPoints = 100)

        assertEquals(50, bucketed.size)
        assertTrue(bucketed.first() in 0f..9f)
        assertTrue(bucketed.last() in 490f..499f)
        assertTrue(bucketed.zipWithNext().all { (older, newer) -> newer >= older })
        assertEquals(values, SparklineRenderer.bucketAverage(values, maxPoints = 1000))
    }
}
