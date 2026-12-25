package com.widgetshub.app.widgets.focus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import androidx.core.graphics.ColorUtils
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import java.util.Date
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pomodoro "liquid timer" (Material 3 Expressive). The widget itself is the progress: a bold colour
 * block that drains as the phase runs (left to right on the pill, a liquid level on card and circle).
 * Each phase has its own colour family. While running, the digits are a live Chronometer placed
 * exactly over [RenderedFocus.chronoPad*]; the level is redrawn once a minute.
 */
object FocusTimerRenderer {

    data class RenderedFocus(
        val bitmap: Bitmap,
        val primaryTextColor: Int,
        val chronoTextSp: Float,
        val chronoPadLeftPx: Int,
        val chronoPadTopPx: Int,
        val chronoPadRightPx: Int,
        val chronoPadBottomPx: Int,
        val touchIsVertical: Boolean,
        val isCircle: Boolean = false,
        val touchLeftPx: Int = 0,
        val touchTopPx: Int = 0,
        val touchRightPx: Int = 0,
        val touchBottomPx: Int = 0,
    )

    /** Colours for one phase. [fill] is the remaining-time block drawn over [container]. */
    private class Tones(
        val container: Int,
        val fill: Int,
        val ink: Int,
        val subInk: Int,
        val accent: Int,
        val onAccent: Int,
        val soft: Int,
    )

    private const val TIME_WEIGHT = 620
    private const val LABEL_WEIGHT = 650

    fun render(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int,
        state: FocusTimerController.FocusState,
        boxWidthDp: Float,
        boxHeightDp: Float,
        haloProgress: Float = 1f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
        drawLiveDigits: Boolean = false,
    ): RenderedFocus {
        val isCircle = WidgetPrefs.getFocusShape(context, widgetId) == WidgetPrefs.SHAPE_CIRCLE
        val isCard = !isCircle && boxHeightDp >= 96f
        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            minWidthDp = if (isCircle) 58f else 110f,
            minHeightDp = when {
                isCircle -> 58f
                isCard -> 96f
                else -> 44f
            },
            maxDimPx = maxDimPx,
        )
        val bitmap = Bitmap.createBitmap(bounds.widthPx, bounds.heightPx, Bitmap.Config.ARGB_8888)
        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val c = Ctx(
            context = context,
            canvas = Canvas(bitmap),
            w = bounds.widthPx.toFloat(),
            h = bounds.heightPx.toFloat(),
            d = bounds.density,
            state = state,
            remaining = if (state.totalMs > 0L) (state.remainingMs.toFloat() / state.totalMs).coerceIn(0f, 1f) else 1f,
            phaseLabel = context.getString(FocusTimerController.phaseLabelRes(state.phase)),
            timeText = FocusTimerController.formatDuration(state.remainingMs),
            haloProgress = haloProgress,
            pressScale = pressScale,
            surface = surface,
            tones = resolveTones(state.phase, themeStyle, surface),
            scratch = WidgetCanvasUtils.scratch(),
            staticDigits = drawLiveDigits || !state.running,
        )
        val timePx = when {
            isCircle -> renderCircle(c)
            isCard -> renderCard(c)
            else -> renderPill(c)
        }
        val inv = 1f / bounds.scaleDown
        val bw = bounds.widthPx
        val bh = bounds.heightPx
        return RenderedFocus(
            bitmap = bitmap,
            primaryTextColor = c.tones.ink,
            chronoTextSp = (timePx / c.d).coerceIn(9f, 64f),
            chronoPadLeftPx = (c.chrono.left * inv).roundToInt().coerceAtLeast(0),
            chronoPadTopPx = (c.chrono.top * inv).roundToInt().coerceAtLeast(0),
            chronoPadRightPx = ((bw - c.chrono.right) * inv).roundToInt().coerceAtLeast(0),
            chronoPadBottomPx = ((bh - c.chrono.bottom) * inv).roundToInt().coerceAtLeast(0),
            touchIsVertical = isCard,
            isCircle = isCircle,
            touchLeftPx = (c.touch.left * inv).roundToInt().coerceAtLeast(0),
            touchTopPx = (c.touch.top * inv).roundToInt().coerceAtLeast(0),
            touchRightPx = ((bw - c.touch.right) * inv).roundToInt().coerceAtLeast(0),
            touchBottomPx = ((bh - c.touch.bottom) * inv).roundToInt().coerceAtLeast(0),
        )
    }

    private class Ctx(
        val context: Context,
        val canvas: Canvas,
        val w: Float,
        val h: Float,
        val d: Float,
        val state: FocusTimerController.FocusState,
        val remaining: Float,
        val phaseLabel: String,
        val timeText: String,
        val haloProgress: Float,
        val pressScale: Float,
        val surface: WidgetCanvasUtils.SurfaceColors,
        val tones: Tones,
        val scratch: WidgetCanvasUtils.RenderScratch,
        val staticDigits: Boolean,
    ) {
        val chrono = RectF()
        val touch = RectF(0f, 0f, w, h)
        val clip = Path()
        val wave = Path()
        val flex = WidgetCanvasUtils.flex(context)

        fun paint(weight: Int, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, tabular: Boolean = false) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = flex
                fontVariationSettings = WidgetCanvasUtils.flexAxes(weight)
                if (tabular) fontFeatureSettings = "tnum"
                textSize = size
                this.color = color
                textAlign = align
                if (surface.isTranslucent) WidgetCanvasUtils.applyReadableTextStyle(this, surface, d)
            }
    }

    // ------------------------------------------------------------------------------------------
    // Pill · 2×1 — the pill fills from the left with the remaining time.
    //   (▶)  24:59              (↻)
    //        Focus · ● ● ○ ○
    // ------------------------------------------------------------------------------------------
    private fun renderPill(c: Ctx): Float {
        val d = c.d
        val pill = WidgetCanvasUtils.computePillRect(
            w = c.w, h = c.h, d = d, padH = 5f * d, padV = 4f * d,
            maxPillHDp = 58f, maxWidthRatio = 3.5f, minWidthRatio = 2.5f, outRect = RectF(),
        )
        c.touch.set(pill)
        val ph = pill.height()
        val cy = pill.centerY()
        val canvas = c.canvas
        canvas.save()
        canvas.scale(c.pressScale, c.pressScale, pill.centerX(), cy)

        drawBody(c, pill, ph / 2f) { r ->
            val right = r.left + r.width() * c.remaining
            c.scratch.fillPaint.color = c.tones.fill
            canvas.drawRect(r.left, r.top, right, r.bottom, c.scratch.fillPaint)
        }

        val inset = (ph * 0.12f).coerceIn(4.5f * d, 7f * d)
        val playR = ph / 2f - inset
        val playCx = pill.left + inset + playR
        drawPlayButton(c, playCx, cy, playR)

        val sideR = (playR * 0.80f).coerceAtLeast(10f * d)
        val sideCx = pill.right - inset - sideR
        drawSideButton(c, sideCx, cy, sideR)

        val left = playCx + playR + 8f * d
        val right = sideCx - sideR - 6f * d
        val maxW = (right - left).coerceAtLeast(24f * d)
        val time = c.paint(TIME_WEIGHT, (ph * 0.40f).coerceIn(12f * d, 24f * d), c.tones.ink, tabular = true)
        time.textSize = WidgetCanvasUtils.computeFitTextSize(c.timeText, time, maxW, time.textSize, 9f * d)
        val label = c.paint(LABEL_WEIGHT, (ph * 0.17f).coerceIn(7.5f * d, 10.5f * d), c.tones.subInk)
        val tfm = time.fontMetrics
        val lfm = label.fontMetrics
        val timeH = (tfm.descent - tfm.ascent) * 0.92f
        val labelH = lfm.descent - lfm.ascent
        val top = cy - (timeH + labelH) / 2f
        c.chrono.set(left, top, right, top + timeH)
        if (c.staticDigits) {
            canvas.drawText(c.timeText, left, c.chrono.centerY() - (tfm.ascent + tfm.descent) / 2f, time)
        }
        val labelBase = top + timeH - lfm.ascent
        val labelText = WidgetCanvasUtils.fitTextWithEllipsis(c.phaseLabel, label, maxW)
        canvas.drawText(labelText, left, labelBase, label)
        val dotR = (labelH * 0.16f).coerceIn(1.6f * d, 2.6f * d)
        val labelW = label.measureText(labelText)
        if (labelW + 6f * d + dotsWidth(c.state.rounds, dotR) <= maxW) {
            drawDots(c, left + labelW + 6f * d, labelBase + (lfm.ascent + lfm.descent) / 2f, dotR)
        }
        canvas.restore()
        return time.textSize
    }

    // ------------------------------------------------------------------------------------------
    // Card · 2×2 and larger — the remaining time is a liquid level.
    //   Focus                ● ● ○ ○
    //   24:59
    //   Ends at 2:35 PM
    //   [ ▶  Start        ]  [↻]
    // Touch: top 70 % toggles; bottom 30 % split 2.4 : 1 (toggle | reset/skip).
    // ------------------------------------------------------------------------------------------
    private fun renderCard(c: Ctx): Float {
        val d = c.d
        val canvas = c.canvas
        val pad = 4f * d
        val card = RectF(pad, pad, c.w - pad, c.h - pad)
        c.touch.set(card)
        val cw = card.width()
        val ch = card.height()
        val corner = (min(cw, ch) * 0.17f).coerceAtMost(32f * d)
        canvas.save()
        canvas.scale(c.pressScale, c.pressScale, card.centerX(), card.centerY())

        drawBody(c, card, corner) { r -> drawLiquid(c, r, c.remaining) }

        val inner = (min(cw, ch) * 0.085f).coerceIn(12f * d, 18f * d)
        val controlsTop = card.bottom - ch * 0.30f
        val rowBottom = card.bottom - inner
        val btnH = (rowBottom - controlsTop - 4f * d).coerceIn(28f * d, 54f * d)
        val rowCy = rowBottom - btnH / 2f
        val split = card.left + cw * (2.4f / 3.4f)
        drawPlayPill(c, RectF(card.left + inner, rowCy - btnH / 2f, split - 5f * d, rowCy + btnH / 2f))
        val sideHalf = min(btnH / 2f, (card.right - inner - split - 5f * d) / 2f)
        drawSideButton(c, (split + 5f * d + card.right - inner) / 2f, rowCy, sideHalf)

        // Top row: phase label + round dots.
        val label = c.paint(LABEL_WEIGHT, (ch * 0.085f).coerceIn(10f * d, 15f * d), c.tones.ink)
        val lfm = label.fontMetrics
        val labelTop = card.top + inner
        val labelBase = labelTop - lfm.ascent
        val dotR = (label.textSize * 0.22f).coerceIn(2.4f * d, 4f * d)
        val dotsW = dotsWidth(c.state.rounds, dotR)
        val labelMax = cw - inner * 2f - dotsW - 8f * d
        canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(c.phaseLabel, label, labelMax), card.left + inner, labelBase, label)
        drawDots(c, card.right - inner - dotsW, labelBase + (lfm.ascent + lfm.descent) / 2f, dotR)

        // Big time + status line.
        val sub = c.paint(520, (ch * 0.075f).coerceIn(9f * d, 13.5f * d), c.tones.subInk)
        val sfm = sub.fontMetrics
        val subH = sfm.descent - sfm.ascent
        val zoneTop = labelTop + (lfm.descent - lfm.ascent) + 2f * d
        val zoneBottom = controlsTop - 2f * d
        val maxW = cw - inner * 2f
        val time = c.paint(TIME_WEIGHT, ((zoneBottom - zoneTop - subH) * 0.84f).coerceIn(18f * d, 76f * d), c.tones.ink, tabular = true)
        time.textSize = WidgetCanvasUtils.computeFitTextSize(c.timeText, time, maxW * (if (cw > ch * 1.3f) 0.62f else 1f), time.textSize, 14f * d)
        val tfm = time.fontMetrics
        val timeH = (tfm.descent - tfm.ascent) * 0.90f
        val blockTop = zoneTop + ((zoneBottom - zoneTop) - timeH - subH) / 2f
        c.chrono.set(card.left + inner, blockTop, card.right - inner, blockTop + timeH)
        if (c.staticDigits) {
            canvas.drawText(c.timeText, card.left + inner - 1f * d, c.chrono.centerY() - (tfm.ascent + tfm.descent) / 2f, time)
        }
        val line = WidgetCanvasUtils.fitTextWithEllipsis(statusLine(c), sub, maxW)
        canvas.drawText(line, card.left + inner, blockTop + timeH - sfm.ascent, sub)

        // Wide cards also show today's count on the right of the time.
        if (cw > ch * 1.3f) {
            val today = c.paint(560, sub.textSize, c.tones.subInk, Paint.Align.RIGHT)
            canvas.drawText(todayLine(c), card.right - inner, blockTop + timeH - sfm.ascent, today)
        }

        drawHalo(c, card.centerX(), card.centerY(), min(cw, ch) / 2f)
        canvas.restore()
        return time.textSize
    }

    // ------------------------------------------------------------------------------------------
    // Circle — a round flask with the liquid level; ▶ and ⏭/↻ in the lower half.
    // ------------------------------------------------------------------------------------------
    private fun renderCircle(c: Ctx): Float {
        val d = c.d
        val canvas = c.canvas
        val r = ((min(c.w, c.h) - 12f * d) / 2f).coerceAtLeast(22f * d)
        val cx = c.w / 2f
        val cy = c.h / 2f
        val box = RectF(cx - r, cy - r, cx + r, cy + r)
        c.touch.set(box)
        canvas.save()
        canvas.scale(c.pressScale, c.pressScale, cx, cy)
        drawBody(c, box, r) { rect -> drawLiquid(c, rect, c.remaining) }

        val innerW = r * 1.42f
        val time = c.paint(TIME_WEIGHT, (r * 0.42f).coerceIn(11f * d, 34f * d), c.tones.ink, Paint.Align.CENTER, tabular = true)
        time.textSize = WidgetCanvasUtils.computeFitTextSize(c.timeText, time, innerW, time.textSize, 8f * d)
        val tfm = time.fontMetrics
        val timeH = (tfm.descent - tfm.ascent) * 0.9f
        val timeCy = cy - r * 0.10f
        c.chrono.set(cx - innerW / 2f, timeCy - timeH / 2f, cx + innerW / 2f, timeCy + timeH / 2f)
        if (c.staticDigits) {
            canvas.drawText(c.timeText, cx, timeCy - (tfm.ascent + tfm.descent) / 2f, time)
        }
        if (r >= 30f * d) {
            val label = c.paint(LABEL_WEIGHT, (r * 0.15f).coerceIn(7f * d, 12f * d), c.tones.subInk, Paint.Align.CENTER)
            label.textSize = WidgetCanvasUtils.computeFitTextSize(c.phaseLabel, label, r * 1.25f, label.textSize, 6.5f * d)
            val lfm = label.fontMetrics
            canvas.drawText(c.phaseLabel, cx, timeCy - timeH / 2f - lfm.descent - 1f * d, label)
        }
        if (r >= 24f * d) {
            val btnR = (r * 0.20f).coerceIn(8f * d, 17f * d)
            val by = cy + r * 0.52f
            val gap = (r * 0.10f).coerceIn(4f * d, 9f * d)
            drawPlayButton(c, cx - gap / 2f - btnR, by, btnR)
            drawSideButton(c, cx + gap / 2f + btnR, by, btnR)
        }
        drawHalo(c, cx, cy, r)
        canvas.restore()
        return time.textSize
    }

    // ------------------------------------------------------------------------------------------
    // Pieces
    // ------------------------------------------------------------------------------------------

    /** Draws the widget body (solid container or glass) and lets [fill] paint the remaining block inside it. */
    private inline fun drawBody(c: Ctx, rect: RectF, corner: Float, fill: (RectF) -> Unit) {
        val canvas = c.canvas
        if (c.surface.isTranslucent) {
            WidgetCanvasUtils.drawRoundedSurface(canvas, rect, corner, c.surface, c.d, c.scratch)
        }
        c.clip.reset()
        c.clip.addRoundRect(rect, corner, corner, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(c.clip)
        val p = c.scratch.fillPaint
        p.shader = null
        if (!c.surface.isTranslucent) {
            p.color = c.tones.container
            canvas.drawRect(rect, p)
        }
        fill(rect)
        canvas.restore()
    }

    /** Liquid level for the remaining time; a soft wave on top while running. */
    private fun drawLiquid(c: Ctx, r: RectF, remaining: Float) {
        if (remaining <= 0.001f) return
        val p = c.scratch.fillPaint
        p.shader = null
        p.color = c.tones.fill
        val level = r.bottom - r.height() * remaining
        if (remaining >= 0.999f) {
            c.canvas.drawRect(r, p)
            return
        }
        val path = c.wave
        path.reset()
        val amp = if (c.state.running) (r.height() * 0.022f).coerceIn(1.6f * c.d, 4f * c.d) else 0f
        val wavelength = (r.width() * 0.5f).coerceAtLeast(30f * c.d)
        path.moveTo(r.left, r.bottom)
        path.lineTo(r.left, level)
        var x = r.left
        val step = 3f * c.d
        while (x <= r.right + step) {
            val y = level + amp * sin(((x - r.left) / wavelength) * 2.0 * PI).toFloat()
            path.lineTo(x, y)
            x += step
        }
        path.lineTo(r.right, r.bottom)
        path.close()
        c.canvas.drawPath(path, p)
    }

    /** Filled accent circle with ▶ (idle/paused) or ❚❚ (running). */
    private fun drawPlayButton(c: Ctx, cx: Float, cy: Float, r: Float) {
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        WidgetCanvasUtils.drawInnerGlassPill(c.canvas, rect, r, c.tones.accent, c.surface, c.d, c.scratch)
        drawGlyph(c, cx, cy, r * 1.0f, c.tones.onAccent, c.state.running)
    }

    /** Wide filled button with icon and label: Start / Pause / Resume. */
    private fun drawPlayPill(c: Ctx, rect: RectF) {
        val d = c.d
        val h = rect.height()
        WidgetCanvasUtils.drawInnerGlassPill(c.canvas, rect, h / 2f, c.tones.accent, c.surface, d, c.scratch)
        val text = c.context.getString(
            when {
                c.state.running -> R.string.focus_action_pause
                c.state.isInProgress -> R.string.focus_action_resume
                else -> R.string.focus_action_start
            },
        )
        val p = c.paint(LABEL_WEIGHT, (h * 0.36f).coerceIn(10f * d, 17f * d), c.tones.onAccent)
        p.clearShadowLayer()
        val glyph = (h * 0.46f).coerceAtMost(20f * d)
        val maxText = rect.width() - glyph - h * 0.6f
        val showText = maxText >= 26f * d
        if (showText) p.textSize = WidgetCanvasUtils.computeFitTextSize(text, p, maxText, p.textSize, 8f * d)
        val tw = if (showText) p.measureText(text) else 0f
        val pairW = glyph + if (showText) 6f * d + tw else 0f
        val left = rect.centerX() - pairW / 2f
        drawGlyph(c, left + glyph / 2f, rect.centerY(), glyph, c.tones.onAccent, c.state.running)
        if (showText) {
            val fm = p.fontMetrics
            c.canvas.drawText(text, left + glyph + 6f * d, rect.centerY() - (fm.ascent + fm.descent) / 2f, p)
        }
    }

    /** Reset (phase started) or skip ahead (untouched phase). */
    private fun drawSideButton(c: Ctx, cx: Float, cy: Float, r: Float) {
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        WidgetCanvasUtils.drawInnerGlassPill(c.canvas, rect, r, c.tones.soft, c.surface, c.d, c.scratch)
        WidgetCanvasUtils.drawVectorIcon(
            canvas = c.canvas,
            srcPath = if (c.state.isInProgress) WidgetCanvasUtils.PATH_RESET_ARROWS else WidgetCanvasUtils.PATH_SKIP_NEXT,
            cx = cx,
            cy = cy,
            sizePx = (r * 1.12f).coerceAtMost(24f * c.d),
            color = c.tones.ink,
            scratch = c.scratch,
        )
    }

    private fun dotsWidth(rounds: Int, dotR: Float): Float =
        rounds * dotR * 2f + (rounds - 1).coerceAtLeast(0) * dotR * 1.4f

    /** One dot per focus round: filled = done, ring = current round, faint = still to come. */
    private fun drawDots(c: Ctx, left: Float, cy: Float, dotR: Float) {
        val st = c.state
        val fill = c.scratch.fillPaint
        val stroke = c.scratch.strokePaint
        fill.shader = null
        stroke.shader = null
        stroke.pathEffect = null
        var x = left + dotR
        for (i in 0 until st.rounds) {
            when {
                i < st.cyclePos -> {
                    fill.color = c.tones.ink
                    c.canvas.drawCircle(x, cy, dotR, fill)
                }
                i == st.cyclePos && st.phase == WidgetPrefs.FOCUS_PHASE_FOCUS -> {
                    stroke.strokeWidth = (dotR * 0.5f).coerceAtLeast(1f * c.d)
                    stroke.color = c.tones.ink
                    c.canvas.drawCircle(x, cy, dotR - stroke.strokeWidth / 2f, stroke)
                }
                else -> {
                    fill.color = ColorUtils.setAlphaComponent(c.tones.ink, 70)
                    c.canvas.drawCircle(x, cy, dotR, fill)
                }
            }
            x += dotR * 3.4f
        }
    }

    private fun drawHalo(c: Ctx, cx: Float, cy: Float, radius: Float) {
        if (c.haloProgress >= 1f) return
        val alpha = ((1f - c.haloProgress) * 150).roundToInt().coerceIn(0, 255)
        val maxR = min(min(cx, c.w - cx), min(cy, c.h - cy)) - 1.5f * c.d
        WidgetCanvasUtils.drawDotHalo(
            c.canvas, cx, cy, (radius + c.haloProgress * 3f * c.d).coerceAtMost(maxR),
            c.tones.accent, alpha, c.d, scratch = c.scratch,
        )
    }

    private fun drawGlyph(c: Ctx, cx: Float, cy: Float, size: Float, color: Int, running: Boolean) {
        if (running) {
            val fill = c.scratch.fillPaint
            fill.shader = null
            fill.color = color
            val barW = (size * 0.20f).coerceAtLeast(1.8f * c.d)
            val barH = size * 0.58f
            val gap = barW * 0.55f
            c.canvas.drawRoundRect(cx - gap - barW, cy - barH / 2f, cx - gap, cy + barH / 2f, barW / 2f, barW / 2f, fill)
            c.canvas.drawRoundRect(cx + gap, cy - barH / 2f, cx + gap + barW, cy + barH / 2f, barW / 2f, barW / 2f, fill)
        } else {
            WidgetCanvasUtils.drawVectorIcon(
                canvas = c.canvas,
                srcPath = WidgetCanvasUtils.PATH_PLAY_ROUNDED,
                cx = cx + size * 0.04f,
                cy = cy,
                sizePx = size,
                color = color,
                scratch = c.scratch,
            )
        }
    }

    private fun statusLine(c: Ctx): String {
        val st = c.state
        return when {
            st.running -> c.context.getString(
                R.string.focus_ends_at,
                DateFormat.getTimeFormat(c.context).format(Date(System.currentTimeMillis() + st.remainingMs)),
            )
            st.isInProgress -> c.context.getString(R.string.focus_paused)
            else -> c.context.getString(R.string.focus_of_minutes, st.presetMinutes)
        }
    }

    private fun todayLine(c: Ctx): String {
        val count = c.state.todayCount
        if (count <= 0) return c.context.getString(R.string.focus_today_none)
        val mins = (c.state.todayFocusMs / 60_000L).toInt()
        return c.context.resources.getQuantityString(R.plurals.focus_today_count, count, count, mins)
    }

    // ------------------------------------------------------------------------------------------
    // Colours
    // ------------------------------------------------------------------------------------------

    private fun resolveTones(phase: Int, style: WidgetThemeStyle, s: WidgetCanvasUtils.SurfaceColors): Tones {
        val dark = if (s.isTranslucent) !s.textOnLight else s.isDark
        val p = s.palette
        if (s.isTranslucent) {
            val accent = when {
                p != null -> when (phase) {
                    WidgetPrefs.FOCUS_PHASE_SHORT_BREAK -> p.tertiary
                    WidgetPrefs.FOCUS_PHASE_LONG_BREAK -> p.secondary
                    else -> p.primary
                }
                style == WidgetThemeStyle.MONOCHROME -> s.primaryText
                else -> classicAccent(phase, dark)
            }
            val onAccent = if (ColorUtils.calculateLuminance(accent) > 0.5) Color.rgb(20, 20, 24) else Color.WHITE
            return Tones(
                container = Color.TRANSPARENT,
                fill = ColorUtils.setAlphaComponent(accent, if (s.isLiquidGlass) 64 else 84),
                ink = s.primaryText,
                subInk = s.secondaryText,
                accent = accent,
                onAccent = onAccent,
                soft = s.surfaceVariant,
            )
        }
        if (p != null) {
            val (container, accent, onContainer, onAccent) = when (phase) {
                WidgetPrefs.FOCUS_PHASE_SHORT_BREAK -> listOf(p.tertiaryContainer, p.tertiary, p.onTertiaryContainer, p.onTertiary)
                WidgetPrefs.FOCUS_PHASE_LONG_BREAK -> listOf(p.secondaryContainer, p.secondary, p.onSecondaryContainer, p.onSecondary)
                else -> listOf(p.primaryContainer, p.primary, p.onPrimaryContainer, p.onPrimary)
            }
            return Tones(
                container = ColorUtils.blendARGB(p.surfaceContainer, container, 0.45f),
                fill = container,
                ink = onContainer,
                subInk = ColorUtils.setAlphaComponent(onContainer, 200),
                accent = accent,
                onAccent = onAccent,
                soft = ColorUtils.setAlphaComponent(onContainer, 30),
            )
        }
        if (style == WidgetThemeStyle.MONOCHROME) {
            val base = s.surface
            val ink = s.primaryText
            return Tones(
                container = base,
                fill = ColorUtils.blendARGB(base, ink, if (dark) 0.14f else 0.09f),
                ink = ink,
                subInk = s.secondaryText,
                accent = ink,
                onAccent = if (dark) Color.rgb(20, 21, 24) else Color.WHITE,
                soft = ColorUtils.setAlphaComponent(ink, 26),
            )
        }
        // Classic: tomato for focus, green for short breaks, blue for the long break.
        val set = when (phase) {
            WidgetPrefs.FOCUS_PHASE_SHORT_BREAK -> if (dark) {
                intArrayOf(0xFF102A1A.toInt(), 0xFF1D4A2E.toInt(), 0xFFC6F1D4.toInt(), 0xFF6FD69A.toInt(), 0xFF00391C.toInt())
            } else {
                intArrayOf(0xFFE6F6EA.toInt(), 0xFFC4EBD0.toInt(), 0xFF0B3D20.toInt(), 0xFF1E8C4E.toInt(), Color.WHITE)
            }
            WidgetPrefs.FOCUS_PHASE_LONG_BREAK -> if (dark) {
                intArrayOf(0xFF141E38.toInt(), 0xFF22365F.toInt(), 0xFFD9E2FF.toInt(), 0xFF9DB8FF.toInt(), 0xFF0B2156.toInt())
            } else {
                intArrayOf(0xFFE8EEFF.toInt(), 0xFFCADAFF.toInt(), 0xFF0E2A66.toInt(), 0xFF2C5BD6.toInt(), Color.WHITE)
            }
            else -> if (dark) {
                intArrayOf(0xFF33140F.toInt(), 0xFF5A231C.toInt(), 0xFFFFDAD4.toInt(), 0xFFFF8A7A.toInt(), 0xFF410803.toInt())
            } else {
                intArrayOf(0xFFFFEAE5.toInt(), 0xFFFFCDC3.toInt(), 0xFF5C1410.toInt(), 0xFFD93A2F.toInt(), Color.WHITE)
            }
        }
        return Tones(
            container = set[0],
            fill = set[1],
            ink = set[2],
            subInk = ColorUtils.setAlphaComponent(set[2], 200),
            accent = set[3],
            onAccent = set[4],
            soft = ColorUtils.setAlphaComponent(set[2], 28),
        )
    }

    private fun classicAccent(phase: Int, dark: Boolean): Int = when (phase) {
        WidgetPrefs.FOCUS_PHASE_SHORT_BREAK -> if (dark) Color.rgb(111, 214, 154) else Color.rgb(30, 140, 78)
        WidgetPrefs.FOCUS_PHASE_LONG_BREAK -> if (dark) Color.rgb(157, 184, 255) else Color.rgb(44, 91, 214)
        else -> if (dark) Color.rgb(255, 138, 122) else Color.rgb(217, 58, 47)
    }
}
