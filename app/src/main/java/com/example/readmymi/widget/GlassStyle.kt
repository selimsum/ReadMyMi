package com.example.readmymi.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.annotation.ColorRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider as dayNightColors
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.unit.ColorProvider
import com.example.readmymi.MainActivity
import com.example.readmymi.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Glass treatment shared by both widgets: a translucent body that lets the wallpaper
 * through, a hairline rim, and a rendered sheen for depth.
 *
 * Backgrounds must be a [ColorProvider] Glance recognises — it silently drops anything
 * else — so tinted translucency is resolved into explicit day/night pairs here and left
 * for the launcher to choose between.
 */
internal object Glass {

    /** Resolves a themed token under both night modes and applies a per-mode alpha. */
    fun translucent(
        context: Context,
        @ColorRes resId: Int,
        dayAlpha: Float,
        nightAlpha: Float,
    ): ColorProvider {
        fun resolve(night: Boolean, alpha: Float): Color {
            val config = Configuration(context.resources.configuration)
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            val base = context.createConfigurationContext(config).getColor(resId)
            return Color(base).copy(alpha = alpha)
        }
        return dayNightColors(day = resolve(false, dayAlpha), night = resolve(true, nightAlpha))
    }

    fun rim(): ColorProvider = dayNightColors(
        day = Color.White.copy(alpha = 0.55f),
        night = Color.White.copy(alpha = 0.16f),
    )

    fun hairline(): ColorProvider = dayNightColors(
        day = Color.Black.copy(alpha = 0.12f),
        night = Color.White.copy(alpha = 0.14f),
    )
}

/**
 * Paints the light that makes a flat translucent panel read as glass. Only soft gradients
 * are drawn, so the bitmap can be stretched to any widget size without visible artefacts.
 */
internal object GlassSheen {

    private const val MAX_EDGE_PX = 360

    fun render(widthPx: Int, heightPx: Int, primary: Int, tertiary: Int, surface: Int): Bitmap? {
        if (widthPx < 8 || heightPx < 8) return null

        val scale = min(1f, MAX_EDGE_PX / max(widthPx, heightPx).toFloat())
        val w = max(8, (widthPx * scale).roundToInt())
        val h = max(8, (heightPx * scale).roundToInt())
        val width = w.toFloat()
        val height = h.toFloat()
        val reach = max(width, height)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.shader = LinearGradient(
            0f, 0f, width, height,
            intArrayOf(alpha(primary, 0.15f), 0x00000000, alpha(tertiary, 0.13f)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = RadialGradient(
            width * 0.88f, height * 0.04f, reach * 0.92f,
            alpha(primary, 0.22f), 0x00000000, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = RadialGradient(
            width * 0.04f, height * 0.98f, reach * 0.78f,
            alpha(tertiary, 0.14f), 0x00000000, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = LinearGradient(
            0f, 0f, 0f, height * 0.28f,
            0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width, height * 0.28f, paint)

        // Grounds the footer so captions stay legible over a busy wallpaper.
        paint.shader = LinearGradient(
            0f, height * 0.45f, 0f, height,
            0x00000000, alpha(surface, 0.26f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, height * 0.45f, width, height, paint)

        return bitmap
    }

    private fun alpha(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or ((alpha * 255f).roundToInt().coerceIn(0, 255) shl 24)
}

/** Translucent panel with a hairline rim; clips its contents to the system widget radius. */
@Composable
internal fun GlassPanel(contentPadding: Dp, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val size = LocalSize.current
    val density = context.resources.displayMetrics.density
    val widthPx = (size.width.value * density).roundToInt()
    val heightPx = (size.height.value * density).roundToInt()

    val primary = GlanceTheme.colors.primary.getColor(context).toArgb()
    val tertiary = GlanceTheme.colors.tertiary.getColor(context).toArgb()
    val surface = GlanceTheme.colors.surface.getColor(context).toArgb()

    val sheen = remember(widthPx, heightPx, primary, tertiary, surface) {
        GlassSheen.render(widthPx, heightPx, primary, tertiary, surface)
    }
    val body = remember(context) {
        Glass.translucent(context, R.color.widget_surface_container, dayAlpha = 0.72f, nightAlpha = 0.60f)
    }
    val rim = remember { Glass.rim() }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(android.R.dimen.system_app_widget_background_radius)
            .background(rim)
            .padding(1.dp)
            .clickable(actionStartActivity(MainActivity::class.java)),
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                .background(body),
        ) {
            if (sheen != null) {
                Image(
                    provider = ImageProvider(sheen),
                    contentDescription = null,
                    modifier = GlanceModifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                )
            }
            Box(modifier = GlanceModifier.fillMaxSize().padding(contentPadding)) {
                content()
            }
        }
    }
}