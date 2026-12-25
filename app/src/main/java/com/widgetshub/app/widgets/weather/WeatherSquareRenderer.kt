package com.widgetshub.app.widgets.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.format.DateFormat
import androidx.core.graphics.ColorUtils
import com.widgetshub.app.R
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetMaterialYouPalette
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Weather forecast "sky scene" (Material 3 Expressive).
 * A large weather illustration made of expressive shapes bleeds off the corner behind a giant
 * temperature. Wider cards add a smooth hourly temperature curve; taller ones add daily range bars.
 */
object WeatherSquareRenderer {

    private class Ink(
        val primary: Int,
        val secondary: Int,
        val track: Int,
        val chip: Int,
        val accent: Int,
        val rain: Int,
        val sun: Int,
        val sunCore: Int,
        val cloud: Int,
        val cloudShade: Int,
        val curve: Int,
        val barCool: Int,
        val barWarm: Int,
        val glyphOnDark: Boolean,
        val forceLight: Boolean,
    )

    private class Ctx(
        val context: Context,
        val canvas: Canvas,
        val d: Float,
        val style: WidgetThemeStyle,
        val surface: WidgetCanvasUtils.SurfaceColors,
        val palette: WidgetMaterialYouPalette?,
        val ink: Ink,
        val data: WeatherData,
        val scratch: WidgetCanvasUtils.RenderScratch,
        val animT: Float,
        val isRefreshing: Boolean,
    ) {
        val flex = WidgetCanvasUtils.flex(context)
        val arc = RectF()
        val path = Path()
        val path2 = Path()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun paint(weight: Int, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT): Paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = flex
                fontVariationSettings = WidgetCanvasUtils.flexAxes(weight)
                textSize = size
                this.color = color
                textAlign = align
                WidgetCanvasUtils.applyReadableTextStyle(this, surface, d)
            }

        fun glyph(cx: Float, cy: Float, r: Float, code: Int, isDay: Boolean) {
            WeatherCanvasRenderer.drawWeatherGlyph(
                canvas = canvas, cx = cx, cy = cy, r = r, wmoCode = code, isDay = isDay,
                themeStyle = style, isDark = ink.glyphOnDark, palette = palette, animT = 1f, density = d,
                iconFillPaint = scratch.fillPaint, iconStrokePaint = scratch.strokePaint,
                arcRect = arc, shapePath = path, forceLightOnDarkBg = ink.forceLight,
            )
        }
    }

    fun render(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        boxWidthDp: Float,
        boxHeightDp: Float,
        isRefreshing: Boolean = false,
        animT: Float = 1f,
        refreshAngle: Float = 0f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
        data: WeatherData? = null,
    ): Bitmap {
        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            minWidthDp = 110f,
            minHeightDp = 110f,
            maxDimPx = maxDimPx,
        )
        val w = bounds.widthPx.toFloat()
        val h = bounds.heightPx.toFloat()
        val d = bounds.density
        val bitmap = Bitmap.createBitmap(bounds.widthPx, bounds.heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val wd = data ?: WeatherData.fromPrefs(context)
        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val sky = themeStyle == WidgetThemeStyle.COLOR && !surface.isTranslucent
        val ink = resolveInk(themeStyle, surface, surface.palette, sky, wd.isDay || !wd.hasData)
        val c = Ctx(context, canvas, d, themeStyle, surface, surface.palette, ink, wd, WidgetCanvasUtils.scratch(), animT, isRefreshing)

        val pad = 4f * d
        val card = RectF(pad, pad, w - pad, h - pad)
        val cw = card.width()
        val ch = card.height()
        val corner = (min(cw, ch) * 0.15f).coerceAtMost(30f * d)
        val inner = (min(cw, ch) * 0.085f).coerceIn(12f * d, 18f * d)
        val wide = cw >= 240f * d && cw >= ch * 1.5f
        val tall = !wide && ch >= 230f * d

        canvas.save()
        canvas.scale(pressScale, pressScale, card.centerX(), card.centerY())
        drawBackground(c, card, corner, sky)

        // Art: clipped to the card so it can bleed off the corner.
        c.path2.reset()
        c.path2.addRoundRect(card, corner, corner, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(c.path2)
        val sceneW = if (wide) cw * 0.48f else cw
        val sceneH = if (tall) (ch * 0.40f).coerceAtLeast(112f * d) else ch
        val artR = when {
            wide -> min(sceneW, ch) * 0.25f
            tall -> min(cw, sceneH) * 0.30f
            else -> min(cw, ch) * 0.27f
        }
        val artCx = card.left + sceneW - artR * (if (wide) 1.05f else 0.80f)
        val artCy = card.top + artR * 0.86f
        drawArt(c, artCx, artCy, artR, if (wd.hasData) wd.code else 2, wd.isDay || !wd.hasData)
        canvas.restore()
        // Text never runs under the illustration.
        val avoid = RectF(artCx - artR * 1.15f, card.top, card.left + sceneW, artCy + artR * 0.95f)

        // Header: city on the left, small refresh mark on the right.
        val cityPaint = c.paint(620, (min(cw, ch) * 0.075f).coerceIn(10.5f * d, 14f * d), ink.primary)
        val cfm = cityPaint.fontMetrics
        val headerCy = card.top + inner + (cfm.descent - cfm.ascent) / 2f
        val city = if (wd.hasCity) wd.city else context.getString(R.string.weather_widget_tap_to_set_city)
        val cityMax = (avoid.left - card.left - inner - 6f * d).coerceAtLeast(50f * d)
        canvas.drawText(
            WidgetCanvasUtils.fitTextWithEllipsis(city, cityPaint, cityMax),
            card.left + inner,
            headerCy - (cfm.ascent + cfm.descent) / 2f,
            cityPaint,
        )
        val refreshR = 11f * d
        val rcx = card.right - inner * 0.6f - refreshR
        val rcy = card.top + inner * 0.6f + refreshR
        if (isRefreshing || !wide) {
            c.fill.color = ColorUtils.setAlphaComponent(ink.chip, 200)
            canvas.drawCircle(rcx, rcy, refreshR, c.fill)
            drawRefreshGlyph(c, rcx, rcy, refreshR * 0.52f, ink.primary, refreshAngle)
        }

        // Hero text block (temperature, condition, high/low) in the scene's lower-left.
        val heroBottom = card.top + sceneH - inner
        val heroRect = RectF(card.left + inner, headerCy + 10f * d, card.left + sceneW - inner * 0.5f, heroBottom)
        val bottomStrip = !wide && !tall && ch >= 150f * d && wd.hasData && wd.days.size >= 2
        val heroArea = if (bottomStrip) RectF(heroRect.left, heroRect.top, heroRect.right, card.bottom - inner - 30f * d) else heroRect
        drawHero(c, heroArea, avoid)

        when {
            wide -> {
                val right = RectF(card.left + sceneW + inner * 0.3f, card.top + inner, card.right - inner, card.bottom - inner)
                if (wd.hasData && wd.hours.size >= 3) drawCurve(c, right) else if (wd.hasData && wd.days.isNotEmpty()) drawDailyRows(c, right, 4) else drawHint(c, right)
            }
            tall -> {
                var y = card.top + sceneH + 2f * d
                val rect = RectF(card.left + inner, y, card.right - inner, card.bottom - inner)
                if (!wd.hasData) {
                    drawHint(c, rect)
                } else {
                    if (wd.hours.size >= 3) {
                        val curveH = (rect.height() * 0.48f).coerceIn(70f * d, 120f * d)
                        drawCurve(c, RectF(rect.left, y, rect.right, y + curveH))
                        y += curveH + 8f * d
                    }
                    if (wd.days.isNotEmpty() && rect.bottom - y >= 36f * d) {
                        drawDailyRows(c, RectF(rect.left, y, rect.right, rect.bottom), 4)
                    }
                }
            }
            bottomStrip -> drawDayChips(c, RectF(card.left + inner, card.bottom - inner - 24f * d, card.right - inner, card.bottom - inner))
            !wd.hasData && ch >= 140f * d -> drawHint(c, RectF(card.left + inner, card.bottom - inner - 26f * d, card.right - inner, card.bottom - inner))
        }
        canvas.restore()
        return bitmap
    }

    // -----------------------------------------------------------------------------------------
    // Hero
    // -----------------------------------------------------------------------------------------

    private fun drawHero(c: Ctx, rect: RectF, avoid: RectF) {
        val d = c.d
        val data = c.data
        val temp = if (data.hasData) data.temp.removeSuffix("C").removeSuffix("F") else "--°"
        val cond = when {
            c.isRefreshing -> c.context.getString(R.string.weather_widget_updating)
            !data.hasCity -> c.context.getString(R.string.weather_widget_tap_to_set)
            !data.hasData -> c.context.getString(R.string.weather_widget_tap_refresh)
            else -> data.condition
        }
        val meta = if (data.hasData && data.high.isNotEmpty()) {
            c.context.getString(R.string.weather_high_low, data.high, data.low)
        } else {
            ""
        }
        val condPaint = c.paint(620, (rect.height() * 0.13f).coerceIn(10.5f * d, 16f * d), c.ink.primary)
        val metaPaint = c.paint(520, (rect.height() * 0.11f).coerceIn(9.5f * d, 13.5f * d), c.ink.secondary)
        val cfm = condPaint.fontMetrics
        val mfm = metaPaint.fontMetrics
        val condH = cfm.descent - cfm.ascent
        val metaH = if (meta.isEmpty()) 0f else mfm.descent - mfm.ascent
        val tempMaxH = (rect.height() - condH - metaH).coerceAtLeast(20f * d)
        val tempPaint = c.paint(400, tempMaxH * 1.05f, c.ink.primary)
        val prefSize = (tempMaxH * 1.05f).coerceAtMost(96f * d)
        tempPaint.textSize = WidgetCanvasUtils.computeFitTextSize(temp, tempPaint, rect.width(), prefSize, 18f * d)
        // Digits are ~0.72 of the text size tall; keep them clear of the illustration.
        val baseline0 = rect.bottom - metaH - condH
        if (baseline0 - tempPaint.textSize * 0.74f < avoid.bottom) {
            // Either sit beside the art or below it — whichever allows bigger digits.
            val fullFit = tempPaint.textSize
            val freeW = (avoid.left - rect.left - 4f * d).coerceAtLeast(40f * d)
            val besideArt = WidgetCanvasUtils.computeFitTextSize(temp, tempPaint, freeW, fullFit, 18f * d)
            val belowArt = ((baseline0 - avoid.bottom - 2f * d) / 0.74f).coerceAtMost(fullFit)
            tempPaint.textSize = max(besideArt, belowArt).coerceAtLeast(18f * d)
        }
        val tfm = tempPaint.fontMetrics
        // Digits have no descender: sit them on the baseline right above the condition line.
        var y = rect.bottom - metaH - condH
        c.canvas.drawText(temp, rect.left - tempPaint.textSize * 0.04f, y - tfm.descent * 0.35f, tempPaint)
        val condW = if (y < avoid.bottom) avoid.left - rect.left - 4f * d else rect.width()
        c.canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(cond, condPaint, condW), rect.left, y - cfm.ascent, condPaint)
        y += condH
        if (meta.isNotEmpty()) {
            val extra = buildList {
                if (data.feelsLike.isNotEmpty()) add(c.context.getString(R.string.weather_feels, data.feelsLike))
                if (data.precipToday >= 10) add(c.context.getString(R.string.weather_rain_chance, data.precipToday))
            }.joinToString(" · ")
            val full = if (extra.isEmpty()) meta else "$meta · $extra"
            val text = if (metaPaint.measureText(full) <= rect.width()) full else meta
            c.canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(text, metaPaint, rect.width()), rect.left, y - mfm.ascent, metaPaint)
        }
    }

    // -----------------------------------------------------------------------------------------
    // Weather art from expressive shapes
    // -----------------------------------------------------------------------------------------

    private fun drawArt(c: Ctx, cx: Float, cy: Float, r: Float, code: Int, day: Boolean) {
        when (code) {
            0 -> if (day) drawSun(c, cx, cy, r) else drawMoon(c, cx, cy, r * 0.9f)
            1, 2 -> {
                if (day) drawSun(c, cx + r * 0.22f, cy - r * 0.18f, r * 0.78f) else drawMoon(c, cx + r * 0.22f, cy - r * 0.18f, r * 0.66f)
                drawCloud(c, cx - r * 0.30f, cy + r * 0.38f, r * 0.86f)
            }
            3 -> {
                drawCloud(c, cx + r * 0.20f, cy - r * 0.15f, r * 0.80f, shade = true)
                drawCloud(c, cx - r * 0.25f, cy + r * 0.32f, r * 0.92f)
            }
            45, 48 -> {
                drawCloud(c, cx, cy - r * 0.05f, r * 0.9f, shade = true)
                c.fill.color = c.ink.cloud
                for (i in 0..2) {
                    val y = cy + r * (0.42f + i * 0.24f)
                    val inset = r * (0.15f + i * 0.12f)
                    c.canvas.drawRoundRect(cx - r + inset, y - r * 0.07f, cx + r - inset * 0.5f, y + r * 0.07f, r * 0.07f, r * 0.07f, c.fill)
                }
            }
            71, 73, 75, 77, 85, 86 -> {
                drawCloud(c, cx, cy, r)
                c.fill.color = c.ink.cloud
                for (i in 0..2) c.canvas.drawCircle(cx - r * 0.45f + i * r * 0.45f, cy + r * (0.78f + (i % 2) * 0.18f), r * 0.09f, c.fill)
            }
            95, 96, 99 -> {
                drawCloud(c, cx, cy, r, shade = true)
                val p = c.path
                p.reset()
                p.moveTo(cx + r * 0.05f, cy + r * 0.30f)
                p.lineTo(cx - r * 0.25f, cy + r * 0.78f)
                p.lineTo(cx + r * 0.02f, cy + r * 0.78f)
                p.lineTo(cx - r * 0.15f, cy + r * 1.20f)
                p.lineTo(cx + r * 0.32f, cy + r * 0.62f)
                p.lineTo(cx + r * 0.06f, cy + r * 0.62f)
                p.close()
                c.fill.color = c.ink.sun
                c.canvas.drawPath(p, c.fill)
            }
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> {
                drawCloud(c, cx, cy, r)
                c.stroke.color = c.ink.rain
                c.stroke.strokeWidth = r * 0.10f
                for (i in 0..2) {
                    val x = cx - r * 0.40f + i * r * 0.40f
                    val y = cy + r * 0.72f + (i % 2) * r * 0.14f
                    c.canvas.drawLine(x, y, x - r * 0.12f, y + r * 0.34f, c.stroke)
                }
            }
            else -> if (day) drawSun(c, cx, cy, r) else drawMoon(c, cx, cy, r * 0.9f)
        }
    }

    /** Sun as an M3 Expressive soft-burst shape with a lighter core. */
    private fun drawSun(c: Ctx, cx: Float, cy: Float, r: Float) {
        WidgetCanvasUtils.drawExpressiveScallop(c.canvas, cx, cy, r, c.ink.sun, lobes = 12, amplitudeRatio = 0.055f, rotationDeg = 8f, scratch = c.scratch)
        c.fill.color = c.ink.sunCore
        c.canvas.drawCircle(cx, cy, r * 0.70f, c.fill)
    }

    private fun drawMoon(c: Ctx, cx: Float, cy: Float, r: Float) {
        val p = c.path
        p.reset()
        p.addCircle(cx, cy, r, Path.Direction.CW)
        c.path2.reset()
        c.path2.addCircle(cx + r * 0.48f, cy - r * 0.30f, r * 0.82f, Path.Direction.CW)
        p.op(c.path2, Path.Op.DIFFERENCE)
        c.fill.color = c.ink.sun
        c.canvas.drawPath(p, c.fill)
    }

    /** Puffy cloud: three lobes on a rounded base, filled as one shape (no darker overlaps). */
    private fun drawCloud(c: Ctx, cx: Float, cy: Float, r: Float, shade: Boolean = false) {
        c.fill.shader = null
        c.fill.color = if (shade) c.ink.cloudShade else c.ink.cloud
        val p = c.path
        p.reset()
        p.fillType = Path.FillType.WINDING
        p.addRoundRect(RectF(cx - r * 0.92f, cy, cx + r * 0.92f, cy + r * 0.52f), r * 0.26f, r * 0.26f, Path.Direction.CW)
        p.addCircle(cx - r * 0.42f, cy + r * 0.04f, r * 0.40f, Path.Direction.CW)
        p.addCircle(cx + r * 0.06f, cy - r * 0.16f, r * 0.52f, Path.Direction.CW)
        p.addCircle(cx + r * 0.52f, cy + r * 0.10f, r * 0.34f, Path.Direction.CW)
        c.canvas.drawPath(p, c.fill)
    }

    // -----------------------------------------------------------------------------------------
    // Forecast sections
    // -----------------------------------------------------------------------------------------

    private fun hourLabel(c: Ctx, index: Int, hour: Int): String {
        if (index == 0) return c.context.getString(R.string.weather_now)
        if (DateFormat.is24HourFormat(c.context)) return String.format(java.util.Locale.US, "%02d", hour)
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        return if (hour < 12) "${h12}a" else "${h12}p"
    }

    /** Smooth temperature curve for the next hours, with a soft fill, labels and glyphs. */
    private fun drawCurve(c: Ctx, rect: RectF) {
        val d = c.d
        val hours = c.data.hours
        val n = min(hours.size, if (rect.width() >= 220f * d) 8 else 6)
        if (n < 3) return
        val slots = hours.take(n)
        val temps = slots.map { WeatherFormatter.parseTemp(it.temp) ?: 0 }
        val tMin = temps.min()
        val tMax = max(temps.max(), tMin + 1)

        val labelPaint = c.paint(560, (rect.height() * 0.085f).coerceIn(8.5f * d, 11.5f * d), c.ink.secondary, Paint.Align.CENTER)
        val tempPaint = c.paint(660, (rect.height() * 0.095f).coerceIn(9f * d, 13f * d), c.ink.primary, Paint.Align.CENTER)
        val lfm = labelPaint.fontMetrics
        val tfm = tempPaint.fontMetrics
        val showGlyphs = rect.height() >= 96f * d
        val glyphR = (rect.height() * 0.07f).coerceIn(5f * d, 9f * d)
        val top = rect.top + (if (showGlyphs) glyphR * 2f + 6f * d else 0f) + (tfm.descent - tfm.ascent) + 4f * d
        val bottom = rect.bottom - (lfm.descent - lfm.ascent) - 6f * d
        val colW = rect.width() / n
        val xs = FloatArray(n) { rect.left + colW * (it + 0.5f) }
        val ys = FloatArray(n) { top + (bottom - top) * (1f - (temps[it] - tMin).toFloat() / (tMax - tMin)) }

        val p = c.path
        p.reset()
        p.moveTo(xs[0], ys[0])
        for (i in 0 until n - 1) {
            val x0 = if (i == 0) xs[0] else xs[i - 1]
            val y0 = if (i == 0) ys[0] else ys[i - 1]
            val x3 = if (i + 2 < n) xs[i + 2] else xs[i + 1]
            val y3 = if (i + 2 < n) ys[i + 2] else ys[i + 1]
            val c1x = xs[i] + (xs[i + 1] - x0) / 6f
            val c1y = ys[i] + (ys[i + 1] - y0) / 6f
            val c2x = xs[i + 1] - (x3 - xs[i]) / 6f
            val c2y = ys[i + 1] - (y3 - ys[i]) / 6f
            p.cubicTo(c1x, c1y, c2x, c2y, xs[i + 1], ys[i + 1])
        }
        c.path2.reset()
        c.path2.addPath(p)
        c.path2.lineTo(xs[n - 1], bottom + 2f * d)
        c.path2.lineTo(xs[0], bottom + 2f * d)
        c.path2.close()
        c.fill.shader = LinearGradient(0f, top, 0f, bottom, ColorUtils.setAlphaComponent(c.ink.curve, 90), ColorUtils.setAlphaComponent(c.ink.curve, 0), Shader.TileMode.CLAMP)
        c.canvas.drawPath(c.path2, c.fill)
        c.fill.shader = null
        c.stroke.shader = null
        c.stroke.color = c.ink.curve
        c.stroke.strokeWidth = 2.6f * d
        c.canvas.drawPath(p, c.stroke)

        val step = if (n > 6) 2 else 1
        for (i in 0 until n) {
            val slot = slots[i]
            labelPaint.color = if (i == 0) c.ink.primary else c.ink.secondary
            c.canvas.drawText(hourLabel(c, i, slot.hour), xs[i], rect.bottom - lfm.descent, labelPaint)
            if (i % step != 0 && i != 0) continue
            c.fill.color = if (i == 0) c.ink.curve else ColorUtils.blendARGB(c.ink.curve, Color.WHITE, 0.25f)
            c.canvas.drawCircle(xs[i], ys[i], if (i == 0) 4f * d else 2.6f * d, c.fill)
            if (i == 0) {
                c.fill.color = Color.WHITE
                c.canvas.drawCircle(xs[i], ys[i], 1.8f * d, c.fill)
            }
            c.canvas.drawText(slot.temp, xs[i], ys[i] - 6f * d - tfm.descent, tempPaint)
            if (showGlyphs) c.glyph(xs[i], rect.top + glyphR, glyphR, slot.wmoCode, slot.isDay)
        }
    }

    /** Daily rows: day · glyph · rain% · low ━━ high on a shared scale. */
    private fun drawDailyRows(c: Ctx, rect: RectF, maxRows: Int) {
        val d = c.d
        val days = c.data.days
        if (days.isEmpty()) return
        val rows = min(min(days.size, maxRows), floor(rect.height() / (18f * d)).toInt()).coerceAtLeast(1)
        val rowH = (rect.height() / rows).coerceAtMost(30f * d)
        val blockTop = rect.top + (rect.height() - rowH * rows) / 2f
        val shown = days.take(rows)
        val all = shown.flatMap { listOfNotNull(WeatherFormatter.parseTemp(it.lowTemp), WeatherFormatter.parseTemp(it.highTemp)) }
        val sMin = all.minOrNull() ?: 0
        val sMax = max(all.maxOrNull() ?: 1, sMin + 1)
        val size = (rowH * 0.46f).coerceIn(9.5f * d, 13.5f * d)
        val dayPaint = c.paint(620, size, c.ink.primary)
        val lowPaint = c.paint(560, size, c.ink.secondary, Paint.Align.RIGHT)
        val highPaint = c.paint(660, size, c.ink.primary)
        val popPaint = c.paint(620, size * 0.85f, c.ink.rain)
        val labelW = shown.maxOf { dayPaint.measureText(it.dayLabel) }.coerceAtMost(rect.width() * 0.26f)
        val tempW = lowPaint.measureText("-88°")
        val showPop = shown.any { it.precipPct >= 20 }
        val popW = if (showPop) popPaint.measureText("100%") + 4f * d else 0f
        val glyphR = (rowH * 0.32f).coerceIn(5.5f * d, 9.5f * d)
        val glyphCx = rect.left + labelW + 8f * d + glyphR
        val popLeft = glyphCx + glyphR + 6f * d
        val lowRight = popLeft + popW + tempW
        val highLeft = rect.right - tempW
        val barL = lowRight + 7f * d
        val barR = highLeft - 7f * d
        val barH = (rowH * 0.24f).coerceIn(4f * d, 7f * d)
        val nowT = WeatherFormatter.parseTemp(c.data.temp.removeSuffix("C").removeSuffix("F"))
        shown.forEachIndexed { i, day ->
            val cy = blockTop + rowH * (i + 0.5f)
            fun base(p: Paint) = cy - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f
            dayPaint.color = if (i == 0) c.ink.primary else c.ink.secondary
            c.canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(day.dayLabel, dayPaint, labelW), rect.left, base(dayPaint), dayPaint)
            c.glyph(glyphCx, cy, glyphR, day.wmoCode, true)
            if (showPop && day.precipPct >= 20) c.canvas.drawText("${day.precipPct}%", popLeft, base(popPaint), popPaint)
            c.canvas.drawText(day.lowTemp, lowRight, base(lowPaint), lowPaint)
            c.canvas.drawText(day.highTemp, highLeft, base(highPaint), highPaint)
            if (barR - barL >= 20f * d) {
                val lo = WeatherFormatter.parseTemp(day.lowTemp) ?: sMin
                val hi = WeatherFormatter.parseTemp(day.highTemp) ?: sMax
                val r = barH / 2f
                c.fill.shader = null
                c.fill.color = c.ink.track
                c.canvas.drawRoundRect(barL, cy - r, barR, cy + r, r, r, c.fill)
                val a = barL + (barR - barL) * (lo - sMin).toFloat() / (sMax - sMin)
                val b = (barL + (barR - barL) * (hi - sMin).toFloat() / (sMax - sMin)).coerceAtLeast(a + barH)
                c.fill.shader = LinearGradient(barL, 0f, barR, 0f, c.ink.barCool, c.ink.barWarm, Shader.TileMode.CLAMP)
                c.canvas.drawRoundRect(a, cy - r, b.coerceAtMost(barR), cy + r, r, r, c.fill)
                c.fill.shader = null
                if (i == 0 && nowT != null) {
                    val x = (barL + (barR - barL) * (nowT - sMin).toFloat() / (sMax - sMin)).coerceIn(a + r, b - r)
                    c.fill.color = Color.WHITE
                    c.canvas.drawCircle(x, cy, barH * 0.95f, c.fill)
                    c.fill.color = c.ink.barWarm
                    c.canvas.drawCircle(x, cy, barH * 0.5f, c.fill)
                }
            }
        }
    }

    /** 2×2 strip: the next days as small chips (day · glyph · high). */
    private fun drawDayChips(c: Ctx, rect: RectF) {
        val d = c.d
        val days = c.data.days.drop(1).take(3).ifEmpty { c.data.days.take(3) }
        val n = days.size
        if (n == 0) return
        val gap = 6f * d
        val chipW = (rect.width() - gap * (n - 1)) / n
        val p = c.paint(640, (rect.height() * 0.46f).coerceIn(9f * d, 12.5f * d), c.ink.primary)
        val fm = p.fontMetrics
        days.forEachIndexed { i, day ->
            val left = rect.left + i * (chipW + gap)
            val chip = RectF(left, rect.top, left + chipW, rect.bottom)
            WidgetCanvasUtils.drawInnerGlassPill(c.canvas, chip, chip.height() / 2f, c.ink.chip, c.surface, d, c.scratch)
            val gr = (chip.height() * 0.30f).coerceAtMost(8f * d)
            val text = day.highTemp
            val tw = p.measureText(text)
            val pairW = gr * 2f + 4f * d + tw
            val startX = chip.centerX() - pairW / 2f
            c.glyph(startX + gr, chip.centerY(), gr, day.wmoCode, true)
            c.canvas.drawText(text, startX + gr * 2f + 4f * d, chip.centerY() - (fm.ascent + fm.descent) / 2f, p)
        }
    }

    private fun drawHint(c: Ctx, rect: RectF) {
        val d = c.d
        if (rect.height() < 18f * d) return
        val text = c.context.getString(if (c.data.hasCity) R.string.weather_widget_tap_refresh else R.string.weather_widget_tap_to_set_city)
        val r = RectF(rect.left, rect.centerY() - 13f * d, rect.right, rect.centerY() + 13f * d)
        WidgetCanvasUtils.drawInnerGlassPill(c.canvas, r, r.height() / 2f, c.ink.chip, c.surface, d, c.scratch)
        val p = c.paint(600, 11.5f * d, c.ink.primary, Paint.Align.CENTER)
        val fm = p.fontMetrics
        c.canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(text, p, r.width() - 12f * d), r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, p)
    }

    // -----------------------------------------------------------------------------------------
    // Background and colours
    // -----------------------------------------------------------------------------------------

    private fun drawBackground(c: Ctx, card: RectF, corner: Float, sky: Boolean) {
        val s = c.surface
        if (s.isTranslucent) {
            WidgetCanvasUtils.drawRoundedSurface(c.canvas, card, corner, s, c.d, c.scratch)
            return
        }
        val (top, bottom) = when {
            sky -> skyGradient(c.data.code, c.data.isDay || !c.data.hasData)
            c.palette != null -> ColorUtils.blendARGB(c.palette.surfaceContainer, c.palette.primaryContainer, if (s.isDark) 0.45f else 0.60f) to
                c.palette.surfaceContainer
            else -> s.surface to ColorUtils.blendARGB(s.surface, s.surfaceVariant, 0.8f)
        }
        c.fill.shader = LinearGradient(card.right, card.top, card.left, card.bottom, top, bottom, Shader.TileMode.CLAMP)
        c.canvas.drawRoundRect(card, corner, corner, c.fill)
        c.fill.shader = null
    }

    private fun skyGradient(code: Int, day: Boolean): Pair<Int, Int> = when (code) {
        0, 1 -> if (day) Color.rgb(64, 148, 236) to Color.rgb(28, 98, 206) else Color.rgb(44, 56, 120) to Color.rgb(16, 22, 60)
        2 -> if (day) Color.rgb(96, 152, 214) to Color.rgb(46, 104, 180) else Color.rgb(52, 64, 108) to Color.rgb(22, 28, 60)
        3, 45, 48 -> if (day) Color.rgb(128, 146, 170) to Color.rgb(78, 96, 122) else Color.rgb(58, 66, 86) to Color.rgb(28, 32, 46)
        71, 73, 75, 77, 85, 86 -> if (day) Color.rgb(150, 182, 214) to Color.rgb(90, 124, 166) else Color.rgb(70, 88, 122) to Color.rgb(36, 48, 76)
        95, 96, 99 -> Color.rgb(78, 62, 116) to Color.rgb(36, 30, 64)
        else -> if (day) Color.rgb(80, 118, 160) to Color.rgb(38, 70, 112) else Color.rgb(44, 64, 100) to Color.rgb(20, 30, 54)
    }

    private fun resolveInk(
        style: WidgetThemeStyle,
        s: WidgetCanvasUtils.SurfaceColors,
        p: WidgetMaterialYouPalette?,
        sky: Boolean,
        day: Boolean,
    ): Ink {
        if (sky) {
            return Ink(
                primary = Color.WHITE,
                secondary = Color.argb(220, 255, 255, 255),
                track = Color.argb(56, 255, 255, 255),
                chip = Color.argb(46, 255, 255, 255),
                accent = Color.rgb(255, 210, 110),
                rain = Color.rgb(170, 222, 255),
                sun = if (day) Color.rgb(255, 196, 70) else Color.rgb(236, 230, 200),
                sunCore = if (day) Color.rgb(255, 222, 128) else Color.rgb(236, 230, 200),
                cloud = if (day) Color.argb(240, 255, 255, 255) else Color.argb(220, 206, 214, 236),
                cloudShade = if (day) Color.argb(200, 220, 230, 245) else Color.argb(180, 150, 162, 196),
                curve = Color.rgb(255, 214, 120),
                barCool = Color.rgb(150, 216, 255),
                barWarm = Color.rgb(255, 200, 110),
                glyphOnDark = true,
                forceLight = true,
            )
        }
        val onDark = if (s.isTranslucent) !s.textOnLight else s.isDark
        if (p != null && !s.isTranslucent) {
            return Ink(
                primary = p.onSurface,
                secondary = p.onSurfaceVariant,
                track = ColorUtils.setAlphaComponent(p.onSurfaceVariant, 46),
                chip = ColorUtils.setAlphaComponent(p.surface, if (onDark) 150 else 170),
                accent = p.primary,
                rain = p.primary,
                sun = ColorUtils.blendARGB(p.tertiaryContainer, p.tertiary, if (onDark) 0.15f else 0.35f),
                sunCore = p.tertiaryContainer,
                cloud = if (onDark) ColorUtils.blendARGB(p.primaryContainer, Color.WHITE, 0.10f) else ColorUtils.blendARGB(p.surface, Color.WHITE, 0.55f),
                cloudShade = if (onDark) p.secondaryContainer else p.primaryContainer,
                curve = p.primary,
                barCool = p.tertiary,
                barWarm = p.primary,
                glyphOnDark = onDark,
                forceLight = false,
            )
        }
        val mono = style == WidgetThemeStyle.MONOCHROME
        val inkC = s.primaryText
        val monoBase = ColorUtils.setAlphaComponent(s.surface, 255)
        return Ink(
            primary = s.primaryText,
            secondary = s.secondaryText,
            track = ColorUtils.setAlphaComponent(inkC, if (onDark) 50 else 36),
            chip = s.surfaceVariant,
            accent = p?.primary ?: if (mono) inkC else Color.rgb(255, 190, 70),
            rain = if (mono) inkC else if (onDark) Color.rgb(140, 206, 255) else Color.rgb(30, 120, 210),
            sun = if (mono) ColorUtils.blendARGB(monoBase, inkC, 0.34f) else Color.rgb(255, 190, 60),
            sunCore = if (mono) ColorUtils.blendARGB(monoBase, inkC, 0.20f) else Color.rgb(255, 216, 120),
            cloud = if (mono) ColorUtils.blendARGB(monoBase, inkC, 0.12f) else if (onDark) Color.argb(225, 230, 236, 248) else Color.argb(240, 255, 255, 255),
            cloudShade = if (mono) ColorUtils.blendARGB(monoBase, inkC, 0.24f) else if (onDark) Color.argb(190, 170, 182, 210) else Color.argb(220, 214, 224, 240),
            curve = if (mono) inkC else if (onDark) Color.rgb(255, 196, 90) else Color.rgb(236, 128, 30),
            barCool = if (mono) ColorUtils.setAlphaComponent(inkC, 140) else if (onDark) Color.rgb(140, 206, 255) else Color.rgb(64, 150, 230),
            barWarm = if (mono) inkC else if (onDark) Color.rgb(255, 190, 100) else Color.rgb(240, 140, 40),
            glyphOnDark = onDark,
            forceLight = false,
        )
    }

    private fun drawRefreshGlyph(c: Ctx, cx: Float, cy: Float, r: Float, color: Int, angleDeg: Float) {
        val canvas = c.canvas
        canvas.save()
        canvas.rotate(angleDeg, cx, cy)
        c.stroke.shader = null
        c.stroke.color = color
        c.stroke.strokeWidth = 1.5f * c.d
        c.arc.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(c.arc, 45f, 270f, false, c.stroke)
        val rad = Math.toRadians(-45.0)
        val rx = cos(rad).toFloat()
        val ry = sin(rad).toFloat()
        val ax = cx + r * rx
        val ay = cy + r * ry
        val p = c.path
        p.reset()
        p.moveTo(ax - ry * r * 0.40f, ay + rx * r * 0.40f)
        p.lineTo(ax + ry * r * 0.25f + rx * r * 0.40f, ay - rx * r * 0.25f + ry * r * 0.40f)
        p.lineTo(ax + ry * r * 0.25f - rx * r * 0.40f, ay - rx * r * 0.25f - ry * r * 0.40f)
        p.close()
        c.fill.shader = null
        c.fill.color = color
        canvas.drawPath(p, c.fill)
        canvas.restore()
    }
}
