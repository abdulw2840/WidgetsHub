package com.widgetshub.app.widgets

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import com.widgetshub.app.prefs.WidgetPrefs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared drawing primitives, cached Typefaces, reusable scratch objects, and surface tokens
 * across all WidgetsHub Canvas renderers. Supports Solid, Translucent, True Optical Liquid Glass,
 * and wallpaper-aware dynamic foreground contrast.
 */
object WidgetCanvasUtils {

    val SANS_MEDIUM_BOLD: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    val SANS_MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val SANS_REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    data class WallpaperVisualHint(
        val isLightWallpaper: Boolean,
        val luminance: Float,
        val tintArgb: Int,
    )

    data class SurfaceColors(
        val isDark: Boolean,
        val palette: WidgetMaterialYouPalette?,
        val surface: Int,
        val surfaceVariant: Int,
        val outline: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val isTranslucent: Boolean = false,
        val isLiquidGlass: Boolean = false,
        val surfaceAlphaRatio: Float = 1f,
        val wallpaperIsLight: Boolean = !isDark,
        val wallpaperTint: Int = Color.TRANSPARENT,
        val textOnLight: Boolean = !isDark,
        val textShadowRadiusDp: Float = 0f,
        val textShadowColor: Int = Color.TRANSPARENT,
    )

    class RenderScratch {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val rectA = RectF()
        val rectB = RectF()
        val rectC = RectF()
        val path = Path()
        val workPath = Path()
        val matrix = Matrix()
    }

    val PATH_BOLT: Path = parseEvenOdd(
        "M11,21h-1l1,-7H7.5c-0.88,0 -0.33,-0.75 -0.31,-0.78C8.48,10.94 10.42,7.54 13,3h1l-1,7h3.5c0.49,0 0.56,0.33 0.47,0.51l-0.07,0.15C12.96,17.55 11,21 11,21z",
    )
    val PATH_CPU_CHIP: Path = parseEvenOdd(
        "M9,3v2H7C5.9,5 5,5.9 5,7v2H3v2h2v2H3v2h2v2c0,1.1 0.9,2 2,2h2v2h2v-2h2v2h2v-2h2c1.1,0 2,-0.9 2,-2v-2h2v-2h-2v-2h2V9h-2V7c0,-1.1 -0.9,-2 -2,-2h-2V3h-2v2h-2V3H9zM15,9v6H9V9H15z",
    )
    val PATH_STORAGE: Path = parseEvenOdd(
        "M4,6c0,-1.1 0.9,-2 2,-2h12c1.1,0 2,0.9 2,2v12c0,1.1 -0.9,2 -2,2H6c-1.1,0 -2,-0.9 -2,-2V6zM7,8v2h10V8H7zM7,14v2h6v-2H7z",
    )
    val PATH_TORCH_BODY: Path = parseEvenOdd(
        "M7,5v2.2L9.2,10v9.5c0,1.38 1.12,2.5 2.5,2.5h0.6c1.38,0 2.5,-1.12 2.5,-2.5V10L17,7.2V5H7zM12,15.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z",
    )
    val PATH_CAFFEINE_CUP: Path = parseEvenOdd(
        "M18.5,8H6c-1.1,0 -2,0.9 -2,2v4.5c0,3.04 2.46,5.5 5.5,5.5h3c2.55,0 4.69,-1.74 5.31,-4.1H18.5c1.93,0 3.5,-1.57 3.5,-3.5S20.43,8 18.5,8zM18.5,14h-0.5v-4h0.5c1.1,0 2,0.9 2,2s-0.9,2 -2,2z",
    )
    val PATH_LOCK_CLOSED: Path = parseEvenOdd(
        "M18,8h-1V6c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6v2H6c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V10c0,-1.1 -0.9,-2 -2,-2zM9,6c0,-1.66 1.34,-3 3,-3s3,1.34 3,3v2H9V6zM12,17c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z",
    )
    val PATH_PLAY_ROUNDED: Path = parseEvenOdd(
        "M8.5,6.82v10.36c0,0.79 0.87,1.27 1.54,0.84l8.14,-5.18c0.62,-0.39 0.62,-1.29 0,-1.69L10.04,5.98C9.37,5.55 8.5,6.03 8.5,6.82z",
    )
    val PATH_RESET_ARROWS: Path = parseEvenOdd(
        "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z",
    )

    val PATH_SKIP_NEXT: Path = parseEvenOdd(
        "M6.5,17.1V6.9c0,-0.8 0.9,-1.28 1.56,-0.83l7.2,5.1c0.56,0.4 0.56,1.24 0,1.64l-7.2,5.1C7.4,18.38 6.5,17.9 6.5,17.1zM16.5,6h1c0.55,0 1,0.45 1,1v10c0,0.55 -0.45,1 -1,1h-1c-0.55,0 -1,-0.45 -1,-1V7C15.5,6.45 15.95,6 16.5,6z",
    )

    val PATH_BATTERY: Path = parseEvenOdd(
        "M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4z",
    )

    val PATH_THERMOSTAT: Path = parseEvenOdd(
        "M15,13V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v8c-1.21,0.91 -2,2.37 -2,4c0,2.76 2.24,5 5,5s5,-2.24 5,-5C17,15.37 16.21,13.91 15,13zM12,4c0.55,0 1,0.45 1,1v4h-2V5C11,4.45 11.45,4 12,4z",
    )

    @Volatile
    private var flexTypeface: Typeface? = null

    /** Google Sans Flex (bundled variable font) for Material 3 Expressive widget typography. */
    fun flex(context: Context): Typeface {
        flexTypeface?.let { return it }
        val loaded = runCatching {
            androidx.core.content.res.ResourcesCompat.getFont(
                context.applicationContext,
                com.widgetshub.app.R.font.googlesansflex_variable,
            )
        }.getOrNull() ?: SANS_MEDIUM_BOLD
        flexTypeface = loaded
        return loaded
    }

    /** Variable-font axes: weight plus fully rounded terminals (ignored where unsupported). */
    fun flexAxes(weight: Int): String = "'wght' $weight, 'ROND' 100"

    /**
     * Material 3 Expressive circular progress: flat track with a gap after the active arc,
     * and an optional wavy active indicator (used while something is running).
     */
    fun drawExpressiveRing(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        fraction: Float,
        activeColor: Int,
        trackColor: Int,
        strokeWidth: Float,
        wavy: Boolean,
        density: Float,
        scratch: RenderScratch = scratch(),
        startDeg: Float = -90f,
    ) {
        val f = fraction.coerceIn(0f, 1f)
        val p = scratch.strokePaint
        p.shader = null
        p.pathEffect = null
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = strokeWidth
        val arc = scratch.rectB.apply { set(cx - radius, cy - radius, cx + radius, cy + radius) }
        val activeSweep = 360f * f
        val gapDeg = Math.toDegrees(((strokeWidth + 3f * density) / radius).toDouble()).toFloat()

        if (f < 0.999f) {
            val hasActive = f > 0.004f
            val trackStart = startDeg + activeSweep + if (hasActive) gapDeg else 0f
            val trackSweep = 360f - activeSweep - if (hasActive) gapDeg * 2f else 0f
            if (trackSweep > 1f) {
                p.color = trackColor
                canvas.drawArc(arc, trackStart, trackSweep, false, p)
            }
        }
        if (f <= 0.004f) return
        p.color = activeColor
        if (!wavy || radius < 14f * density || activeSweep < 12f) {
            canvas.drawArc(arc, startDeg, activeSweep, false, p)
            return
        }
        val amp = (strokeWidth * 0.42f).coerceIn(1.1f * density, 2.6f * density)
        val wavelength = (radius * 0.42f).coerceIn(11f * density, 20f * density)
        val totalLen = (radius * Math.toRadians(activeSweep.toDouble())).toFloat()
        val steps = (activeSweep / 1.6f).toInt().coerceIn(24, 240)
        val path = scratch.workPath
        path.reset()
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val deg = startDeg + activeSweep * t
            val len = totalLen * t
            val taper = min(1f, min(len, totalLen - len) / (wavelength * 0.5f)).coerceAtLeast(0f)
            val rr = radius + amp * taper * sin(2.0 * Math.PI * len / wavelength).toFloat()
            val rad = Math.toRadians(deg.toDouble())
            val x = cx + rr * cos(rad).toFloat()
            val y = cy + rr * sin(rad).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, p)
    }

    /** Donut gauge: full track ring with the active arc on top (no seam at any value). */
    fun drawDonut(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        stroke: Float,
        fraction: Float,
        activeColor: Int,
        trackColor: Int,
        scratch: RenderScratch = scratch(),
    ) {
        val p = scratch.strokePaint
        p.shader = null
        p.pathEffect = null
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = stroke
        p.color = trackColor
        canvas.drawCircle(cx, cy, radius, p)
        val f = fraction.coerceIn(0f, 1f)
        if (f <= 0.005f) return
        p.color = activeColor
        if (f >= 0.995f) {
            canvas.drawCircle(cx, cy, radius, p)
            return
        }
        val arc = scratch.rectB.apply { set(cx - radius, cy - radius, cx + radius, cy + radius) }
        canvas.drawArc(arc, -90f, 360f * f, false, p)
    }

    private fun parseEvenOdd(data: String): Path {
        return PathParser.createPathFromPathData(data).apply {
            fillType = Path.FillType.EVEN_ODD
        }
    }

    private val threadScratch = object : ThreadLocal<RenderScratch>() {
        override fun initialValue(): RenderScratch = RenderScratch()
    }

    fun scratch(): RenderScratch = threadScratch.get()!!.apply {
        fillPaint.shader = null
        fillPaint.colorFilter = null
        fillPaint.alpha = 255
        strokePaint.shader = null
        strokePaint.pathEffect = null
        strokePaint.colorFilter = null
        strokePaint.alpha = 255
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND
        textPaint.clearShadowLayer()
        textPaint.shader = null
        textPaint.colorFilter = null
        textPaint.alpha = 255
        textPaint.typeface = SANS_REGULAR
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.fontVariationSettings = null
        textPaint.fontFeatureSettings = null
        textPaint.letterSpacing = 0f
        path.fillType = Path.FillType.WINDING
        workPath.fillType = Path.FillType.WINDING
    }

    @Volatile
    private var cachedWpHint: WallpaperVisualHint? = null

    @Volatile
    private var cachedWpHintElapsedMs: Long = 0L

    fun invalidateWallpaperHintCache() {
        cachedWpHint = null
        cachedWpHintElapsedMs = 0L
    }

    /** Samples system wallpaper luminance & primary hue without storage permission (API 27+), cached for 30s. */
    fun resolveWallpaperHint(
        context: Context,
        isDarkFallback: Boolean = WidgetMaterialYouPalette.isNightMode(context),
    ): WallpaperVisualHint {
        val defaultLum = if (isDarkFallback) 0.14f else 0.84f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            return WallpaperVisualHint(!isDarkFallback, defaultLum, Color.TRANSPARENT)
        }
        val nowMs = android.os.SystemClock.elapsedRealtime()
        cachedWpHint?.let { cached ->
            if (nowMs - cachedWpHintElapsedMs < 30_000L) return cached
        }
        val colors = runCatching {
            WallpaperManager.getInstance(context.applicationContext)
                ?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        }.getOrNull() ?: return WallpaperVisualHint(!isDarkFallback, defaultLum, Color.TRANSPARENT)

        val primaryArgb = colors.primaryColor.toArgb()
        val secondaryArgb = colors.secondaryColor?.toArgb()
        val lumPrimary = ColorUtils.calculateLuminance(primaryArgb).toFloat()
        val weightedLum = if (secondaryArgb != null) {
            lumPrimary * 0.68f + ColorUtils.calculateLuminance(secondaryArgb).toFloat() * 0.32f
        } else {
            lumPrimary
        }.coerceIn(0.06f, 0.94f)

        val supportsDarkText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
        } else {
            weightedLum > 0.48f
        }
        val effectiveLum = if (supportsDarkText) max(weightedLum, 0.66f) else weightedLum
        return WallpaperVisualHint(
            isLightWallpaper = supportsDarkText || effectiveLum > 0.48f,
            luminance = effectiveLum,
            tintArgb = primaryArgb,
        ).also {
            cachedWpHint = it
            cachedWpHintElapsedMs = nowMs
        }
    }

    /** Computes adaptive primary & secondary text colors for XML views like Google Sans Clock. */
    fun resolveWallpaperAdaptiveTextColors(
        context: Context,
        widgetId: Int,
        fallbackDarkText: Boolean,
    ): Pair<Int, Int> {
        val contrastPref = WidgetPrefs.getTextContrastMode(context, widgetId)
        val surfaceMode = WidgetPrefs.getRawSurfaceModeOverride(context, widgetId)
        val textOnLight = when (contrastPref) {
            WidgetPrefs.TEXT_CONTRAST_LIGHT -> false
            WidgetPrefs.TEXT_CONTRAST_DARK -> true
            else -> {
                val sc = resolveSurfaceColors(context, WidgetThemeStyle.LIQUID_GLASS, widgetId)
                sc.textOnLight || (surfaceMode == WidgetPrefs.SURFACE_MODE_DEFAULT && fallbackDarkText)
            }
        }
        val primary = if (textOnLight) Color.rgb(18, 20, 26) else Color.WHITE
        val secondary = if (textOnLight) Color.argb(228, 24, 28, 36) else Color.argb(236, 255, 255, 255)
        return primary to secondary
    }

    fun resolveSurfaceColors(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
    ): SurfaceColors {
        val isDark = WidgetMaterialYouPalette.isNightMode(context)
        val palette = if (themeStyle == WidgetThemeStyle.MATERIAL_YOU) {
            WidgetMaterialYouPalette.resolve(context, isDark)
        } else {
            null
        }
        val effectiveMode = WidgetPrefs.getEffectiveSurfaceMode(context, widgetId, themeStyle)
        val opacityPct = WidgetPrefs.getSurfaceOpacityPct(context, widgetId, effectiveMode)
        val isLiquidGlass = effectiveMode == WidgetPrefs.SURFACE_MODE_LIQUID_GLASS
        val isTranslucent =
            isLiquidGlass || effectiveMode == WidgetPrefs.SURFACE_MODE_TRANSLUCENT || opacityPct < 100
        val alphaRatio = if (!isTranslucent) 1f else (opacityPct / 100f).coerceIn(0f, 1f)

        val wpHint = if (isTranslucent) {
            resolveWallpaperHint(context, isDark)
        } else {
            WallpaperVisualHint(!isDark, if (isDark) 0.14f else 0.84f, Color.TRANSPARENT)
        }

        val glassCausticHue = when {
            wpHint.tintArgb != Color.TRANSPARENT -> wpHint.tintArgb
            isDark -> Color.rgb(118, 184, 255)
            else -> Color.rgb(160, 212, 255)
        }

        val baseSurface = when {
            palette != null -> palette.surface
            isLiquidGlass -> if (isDark) {
                ColorUtils.blendARGB(Color.rgb(18, 23, 34), glassCausticHue, 0.16f)
            } else {
                ColorUtils.blendARGB(Color.rgb(238, 245, 255), glassCausticHue, 0.14f)
            }
            isDark -> Color.rgb(24, 25, 29)
            else -> Color.rgb(244, 245, 247)
        }

        val baseCardLum = ColorUtils.calculateLuminance(baseSurface).toFloat()
        val effectiveBgLum = wpHint.luminance * (1f - alphaRatio) + baseCardLum * alphaRatio
        val textContrastPref = WidgetPrefs.getTextContrastMode(context, widgetId)
        val textOnLight = when (textContrastPref) {
            WidgetPrefs.TEXT_CONTRAST_LIGHT -> false
            WidgetPrefs.TEXT_CONTRAST_DARK -> true
            else -> if (!isTranslucent) !isDark else effectiveBgLum > 0.45f
        }

        val surface = if (!isTranslucent) {
            baseSurface
        } else {
            val bgAlpha = if (isLiquidGlass) {
                (16 + (alphaRatio * 204f).roundToInt()).coerceIn(0, 235)
            } else {
                (alphaRatio * 246f).roundToInt().coerceIn(0, 248)
            }
            ColorUtils.setAlphaComponent(baseSurface, bgAlpha)
        }

        val surfaceVariant = when {
            !isTranslucent -> when {
                palette != null -> palette.surfaceVariant
                isDark -> Color.rgb(34, 36, 41)
                else -> Color.rgb(233, 235, 239)
            }
            else -> {
                val slotBase = if (textOnLight) Color.rgb(16, 20, 28) else Color.rgb(246, 249, 255)
                val slotAlpha = if (isLiquidGlass) {
                    (34 + (alphaRatio * 72f).roundToInt()).coerceIn(28, 148)
                } else {
                    (28 + (alphaRatio * 102f).roundToInt()).coerceIn(24, 165)
                }
                ColorUtils.setAlphaComponent(slotBase, slotAlpha)
            }
        }

        val outline = when {
            !isTranslucent -> when {
                palette != null ->
                    ColorUtils.setAlphaComponent(palette.outline, if (isDark) 96 else 110)
                isDark -> Color.argb(46, 255, 255, 255)
                else -> Color.argb(30, 0, 0, 0)
            }
            isLiquidGlass -> Color.argb(if (textOnLight) 165 else 185, 255, 255, 255)
            opacityPct <= 4 -> Color.TRANSPARENT
            else -> ColorUtils.setAlphaComponent(
                if (textOnLight) Color.rgb(20, 24, 32) else Color.WHITE,
                (34 + (alphaRatio * 64f).roundToInt()).coerceIn(24, 118),
            )
        }

        val primaryText = when {
            !isTranslucent -> when {
                palette != null -> palette.onSurface
                isDark -> Color.rgb(240, 242, 246)
                else -> Color.rgb(24, 26, 30)
            }
            textOnLight -> Color.rgb(15, 18, 24)
            else -> Color.WHITE
        }

        val secondaryText = when {
            !isTranslucent -> when {
                palette != null -> palette.onSurfaceVariant
                isDark -> Color.rgb(174, 180, 192)
                else -> Color.rgb(92, 99, 112)
            }
            else -> {
                val subAlpha = (212f + (1f - alphaRatio) * 38f).roundToInt().coerceIn(210, 248)
                if (textOnLight) {
                    ColorUtils.setAlphaComponent(Color.rgb(24, 28, 36), subAlpha)
                } else {
                    ColorUtils.setAlphaComponent(Color.rgb(240, 244, 252), subAlpha)
                }
            }
        }

        val clarityBoost = if (!isTranslucent) 0f else (0.35f + (1f - alphaRatio) * 0.65f).coerceIn(0f, 1f)
        val shadowRadiusDp = if (!isTranslucent) 0f else (1.3f + 2.1f * clarityBoost)
        val shadowColor = if (!isTranslucent) {
            Color.TRANSPARENT
        } else if (textOnLight) {
            Color.argb((120f * clarityBoost).roundToInt().coerceIn(0, 255), 255, 255, 255)
        } else {
            Color.argb((175f * clarityBoost).roundToInt().coerceIn(0, 255), 0, 0, 0)
        }

        return SurfaceColors(
            isDark = isDark,
            palette = palette,
            surface = surface,
            surfaceVariant = surfaceVariant,
            outline = outline,
            primaryText = primaryText,
            secondaryText = secondaryText,
            isTranslucent = isTranslucent,
            isLiquidGlass = isLiquidGlass,
            surfaceAlphaRatio = alphaRatio,
            wallpaperIsLight = wpHint.isLightWallpaper,
            wallpaperTint = glassCausticHue,
            textOnLight = textOnLight,
            textShadowRadiusDp = shadowRadiusDp,
            textShadowColor = shadowColor,
        )
    }

    /** Applies soft contrast-protecting shadow on text when widgets are transparent or Liquid Glass. */
    fun applyReadableTextStyle(paint: Paint, colors: SurfaceColors, density: Float) {
        if (colors.textShadowRadiusDp > 0.1f && Color.alpha(colors.textShadowColor) > 0) {
            paint.setShadowLayer(
                colors.textShadowRadiusDp * density,
                0f,
                if (colors.textOnLight) 0.45f * density else 0.9f * density,
                colors.textShadowColor,
            )
        } else {
            paint.clearShadowLayer()
        }
    }

    fun computePillRect(
        w: Float,
        h: Float,
        d: Float,
        padH: Float = 4f * d,
        padV: Float = 4f * d,
        maxPillHDp: Float = 56f,
        maxWidthRatio: Float = 3.22f,
        minWidthRatio: Float = 2.55f,
        outRect: RectF = RectF(),
    ): RectF {
        val maxPillH = min(h - padV * 2f, maxPillHDp * d).coerceAtLeast(24f * d)
        val maxPillW = (w - padH * 2f).coerceAtLeast(32f * d)
        val pillH = min(maxPillH, maxPillW / 2.65f).coerceAtLeast(24f * d)
        val pillW = min(maxPillW, pillH * maxWidthRatio).coerceAtLeast(min(maxPillW, pillH * minWidthRatio))
        val left = (w - pillW) / 2f
        val top = (h - pillH) / 2f
        outRect.set(left, top, left + pillW, top + pillH)
        return outRect
    }

    fun drawRoundedSurface(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        colors: SurfaceColors,
        density: Float,
        scratch: RenderScratch = scratch(),
    ) {
        if (colors.isLiquidGlass) {
            drawLiquidGlassRoundedRect(canvas, rect, cornerRadius, colors, density, scratch)
            return
        }
        scratch.fillPaint.shader = null
        if (Color.alpha(colors.surface) > 0) {
            scratch.fillPaint.color = colors.surface
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.fillPaint)
        }
        if (Color.alpha(colors.outline) > 0) {
            scratch.strokePaint.shader = null
            scratch.strokePaint.pathEffect = null
            scratch.strokePaint.strokeWidth = 1f * density
            scratch.strokePaint.color = colors.outline
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.strokePaint)
        }
    }

    fun drawCircleSurface(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        colors: SurfaceColors,
        density: Float,
        scratch: RenderScratch = scratch(),
    ) {
        if (colors.isLiquidGlass) {
            val box = scratch.rectC.apply { set(cx - radius, cy - radius, cx + radius, cy + radius) }
            drawLiquidGlassRoundedRect(canvas, box, radius, colors, density, scratch)
            return
        }
        scratch.fillPaint.shader = null
        if (Color.alpha(colors.surface) > 0) {
            scratch.fillPaint.color = colors.surface
            canvas.drawCircle(cx, cy, radius, scratch.fillPaint)
        }
        if (Color.alpha(colors.outline) > 0) {
            scratch.strokePaint.shader = null
            scratch.strokePaint.pathEffect = null
            scratch.strokePaint.strokeWidth = 1f * density
            scratch.strokePaint.color = colors.outline
            canvas.drawCircle(cx, cy, radius, scratch.strokePaint)
        }
    }

    /** Delicate optical sheen + specular rim for nested tiles/slots in Liquid Glass widgets. */
    fun drawInnerGlassPill(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        fillColor: Int,
        colors: SurfaceColors,
        density: Float,
        scratch: RenderScratch = scratch(),
    ) {
        scratch.fillPaint.shader = null
        scratch.fillPaint.color = fillColor
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.fillPaint)
        if (!colors.isLiquidGlass) return

        scratch.fillPaint.shader = LinearGradient(
            rect.left,
            rect.top,
            rect.left,
            rect.centerY() + rect.height() * 0.25f,
            intArrayOf(
                Color.argb(if (colors.textOnLight) 72 else 46, 255, 255, 255),
                Color.TRANSPARENT,
            ),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.fillPaint)
        scratch.fillPaint.shader = null

        scratch.strokePaint.pathEffect = null
        scratch.strokePaint.strokeWidth = 0.85f * density
        scratch.strokePaint.shader = LinearGradient(
            rect.left,
            rect.top,
            rect.right,
            rect.bottom,
            intArrayOf(
                Color.argb(if (colors.textOnLight) 165 else 155, 255, 255, 255),
                Color.argb(28, 255, 255, 255),
                Color.argb(if (colors.textOnLight) 95 else 110, 255, 255, 255),
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.strokePaint)
        scratch.strokePaint.shader = null
    }

    /**
     * Renders an optical multi-layer Liquid Glass lens surface:
     * translucent base + diagonal chromatic refraction gradient + curved upper specular glint
     * + contrast edge ring + asymmetric 3D specular rim.
     */
    private fun drawLiquidGlassRoundedRect(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        colors: SurfaceColors,
        density: Float,
        scratch: RenderScratch,
    ) {
        val clipPath = scratch.path
        clipPath.reset()
        clipPath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(clipPath)

        // 1. Base translucent glass body
        scratch.fillPaint.shader = null
        if (Color.alpha(colors.surface) > 0) {
            scratch.fillPaint.color = colors.surface
            canvas.drawRect(rect, scratch.fillPaint)
        }

        // 2. Diagonal chromatic refraction gradient
        val topSpecAlpha = if (colors.textOnLight) 128 else 82
        val midAlpha = (14 + 28 * colors.surfaceAlphaRatio).roundToInt().coerceIn(8, 56)
        val botBounceAlpha = if (colors.textOnLight) 84 else 48
        val caustic = if (colors.wallpaperTint != Color.TRANSPARENT) {
            colors.wallpaperTint
        } else {
            Color.rgb(125, 200, 255)
        }
        scratch.fillPaint.shader = LinearGradient(
            rect.left,
            rect.top,
            rect.right,
            rect.bottom,
            intArrayOf(
                Color.argb(topSpecAlpha, 255, 255, 255),
                Color.argb(midAlpha, 226, 240, 255),
                ColorUtils.setAlphaComponent(caustic, if (colors.textOnLight) 34 else 44),
                Color.argb(botBounceAlpha, 255, 255, 255),
            ),
            floatArrayOf(0f, 0.36f, 0.74f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(rect, scratch.fillPaint)

        // 3. Curved upper lens catchlight
        val glintBottom = rect.top + rect.height() * 0.48f
        scratch.fillPaint.shader = LinearGradient(
            rect.centerX(),
            rect.top,
            rect.centerX(),
            glintBottom,
            intArrayOf(
                Color.argb(if (colors.textOnLight) 108 else 64, 255, 255, 255),
                Color.TRANSPARENT,
            ),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(rect.left, rect.top, rect.right, glintBottom, scratch.fillPaint)
        scratch.fillPaint.shader = null
        canvas.restore()

        // 4. Outer contrast hair-ring so glass edges stay sharp even over bright wallpapers
        scratch.strokePaint.shader = null
        scratch.strokePaint.pathEffect = null
        scratch.strokePaint.strokeWidth = 0.7f * density
        scratch.strokePaint.color = Color.argb(if (colors.textOnLight) 54 else 32, 0, 0, 0)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.strokePaint)

        // 5. 3D asymmetric specular glass rim
        scratch.strokePaint.strokeWidth = 1.25f * density
        scratch.strokePaint.shader = LinearGradient(
            rect.left,
            rect.top,
            rect.right,
            rect.bottom,
            intArrayOf(
                Color.argb(if (colors.textOnLight) 232 else 225, 255, 255, 255),
                Color.argb(38, 255, 255, 255),
                Color.argb(26, 255, 255, 255),
                ColorUtils.setAlphaComponent(caustic, 115),
                Color.argb(if (colors.textOnLight) 185 else 155, 255, 255, 255),
            ),
            floatArrayOf(0f, 0.30f, 0.55f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.strokePaint)
        scratch.strokePaint.shader = null
    }

    fun drawDotHalo(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        accentColor: Int,
        alpha: Int,
        density: Float,
        strokeWidth: Float = 1.6f * density,
        scratch: RenderScratch = scratch(),
    ) {
        if (alpha <= 2) return
        val p = scratch.strokePaint
        val oldEffect = p.pathEffect
        p.strokeWidth = strokeWidth
        p.color = ColorUtils.setAlphaComponent(accentColor, alpha.coerceIn(0, 255))
        p.pathEffect = DashPathEffect(floatArrayOf(2f * density, 3.2f * density), 0f)
        canvas.drawCircle(cx, cy, radius, p)
        p.pathEffect = oldEffect
    }

    fun computeFitTextSize(
        text: String,
        paint: Paint,
        maxWidth: Float,
        preferredSize: Float,
        minSize: Float,
    ): Float {
        if (text.isEmpty() || maxWidth <= 0f) return preferredSize
        paint.textSize = preferredSize
        val measured = paint.measureText(text)
        if (measured <= maxWidth) return preferredSize
        // Direct proportional guess followed by fine polish avoids slow linear loops.
        var size = (preferredSize * (maxWidth / measured) * 0.98f).coerceIn(minSize, preferredSize)
        paint.textSize = size
        while (size > minSize && paint.measureText(text) > maxWidth) {
            size = (size - 0.6f).coerceAtLeast(minSize)
            paint.textSize = size
        }
        return size
    }

    fun fitTextWithEllipsis(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 2f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "..."
        var low = 1
        var high = text.length
        var best = 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val candidate = text.substring(0, mid) + ellipsis
            if (paint.measureText(candidate) <= maxWidth) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return text.substring(0, best) + ellipsis
    }

    /** Draws a 24x24 viewport vector [srcPath] centered at ([cx], [cy]) with pixel box [sizePx]. */
    fun drawVectorIcon(
        canvas: Canvas,
        srcPath: Path,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        rotationDeg: Float = 0f,
        scratch: RenderScratch = scratch(),
    ) {
        val scale = sizePx / 24f
        val m = scratch.matrix
        m.reset()
        m.postTranslate(-12f, -12f)
        m.postScale(scale, scale)
        if (rotationDeg != 0f) {
            m.postRotate(rotationDeg)
        }
        m.postTranslate(cx, cy)

        scratch.workPath.reset()
        srcPath.transform(m, scratch.workPath)
        scratch.workPath.fillType = srcPath.fillType

        scratch.fillPaint.shader = null
        scratch.fillPaint.color = color
        canvas.drawPath(scratch.workPath, scratch.fillPaint)
    }

    /**
     * Draws a circular arc from [startDeg] spanning [sweepDeg] and places a tangent arrowhead
     * accurately at the *leading tip* ([startDeg] + [sweepDeg]) facing the travel direction.
     */
    fun drawArcWithArrowhead(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        startDeg: Float,
        sweepDeg: Float,
        arrowSize: Float,
        strokeWidth: Float,
        color: Int,
        scratch: RenderScratch = scratch(),
    ) {
        if (kotlin.math.abs(sweepDeg) < 4f) return
        val arc = scratch.rectB.apply {
            set(cx - radius, cy - radius, cx + radius, cy + radius)
        }
        val stroke = scratch.strokePaint
        stroke.pathEffect = null
        stroke.strokeWidth = strokeWidth
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = color
        canvas.drawArc(arc, startDeg, sweepDeg, false, stroke)

        val endRad = Math.toRadians((startDeg + sweepDeg).toDouble())
        val rx = cos(endRad).toFloat()
        val ry = sin(endRad).toFloat()
        val dir = if (sweepDeg >= 0f) 1f else -1f
        val tx = -ry * dir
        val ty = rx * dir

        val ax = cx + radius * rx
        val ay = cy + radius * ry
        val tipLen = arrowSize * 0.72f
        val backLen = arrowSize * 0.42f
        val wing = arrowSize * 0.54f

        val p = scratch.path
        p.reset()
        p.fillType = Path.FillType.WINDING
        p.moveTo(ax + tx * tipLen, ay + ty * tipLen)
        p.lineTo(ax - tx * backLen + rx * wing, ay - ty * backLen + ry * wing)
        p.lineTo(ax - tx * backLen - rx * wing, ay - ty * backLen - ry * wing)
        p.close()

        scratch.fillPaint.shader = null
        scratch.fillPaint.color = color
        canvas.drawPath(p, scratch.fillPaint)
    }

    /**
     * Draws an organic Material 3 Expressive scalloped shape (smooth flower/cookie contour)
     * centered at ([cx], [cy]) with [lobes] undulations.
     */
    fun drawExpressiveScallop(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        baseRadius: Float,
        fillColor: Int,
        lobes: Int = 8,
        amplitudeRatio: Float = 0.095f,
        rotationDeg: Float = 0f,
        scratch: RenderScratch = scratch(),
    ) {
        val steps = 64
        val p = scratch.path
        p.reset()
        p.fillType = Path.FillType.WINDING
        val amp = baseRadius * amplitudeRatio
        val rotRad = Math.toRadians(rotationDeg.toDouble())
        for (i in 0 until steps) {
            val theta = (i.toDouble() / steps.toDouble()) * (2.0 * kotlin.math.PI)
            val rad = baseRadius + amp * cos(lobes * theta).toFloat()
            val x = cx + rad * cos(theta + rotRad).toFloat()
            val y = cy + rad * sin(theta + rotRad).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()

        scratch.fillPaint.shader = null
        scratch.fillPaint.color = fillColor
        canvas.drawPath(p, scratch.fillPaint)
    }

    /**
     * Draws a Material 3 / Android 15 Linear Progress Bar with rounded active pill,
     * signature clean track gap, rounded inactive track, and end stop dot.
     */
    fun drawM3TrackProgressBar(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        height: Float,
        fraction: Float,
        activeColor: Int,
        trackColor: Int,
        density: Float,
        scratch: RenderScratch = scratch(),
    ) {
        val width = (right - left).coerceAtLeast(12f * density)
        val clamped = fraction.coerceIn(0f, 1f)
        val radius = height / 2f
        val gap = (3.0f * density).coerceAtMost(width * 0.08f)
        val activeW = (width * clamped).coerceAtLeast(height)
        val activeRight = (left + activeW).coerceAtMost(right)

        scratch.fillPaint.shader = null
        scratch.fillPaint.color = activeColor
        val actRect = scratch.rectB.apply { set(left, top, activeRight, top + height) }
        canvas.drawRoundRect(actRect, radius, radius, scratch.fillPaint)

        val trackLeft = activeRight + gap
        if (trackLeft + height * 0.8f < right) {
            scratch.fillPaint.color = trackColor
            val trkRect = scratch.rectC.apply { set(trackLeft, top, right, top + height) }
            canvas.drawRoundRect(trkRect, radius, radius, scratch.fillPaint)

            // Signature Material 3 active stop indicator dot at track end
            scratch.fillPaint.color = activeColor
            canvas.drawCircle(right - radius, top + radius, (height * 0.28f).coerceAtLeast(1.1f * density), scratch.fillPaint)
        }
    }
}
