package com.widgetshub.app.widgets.focus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetMaterialYouPalette
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Adaptive Nothing OS / Monochrome / Material You Canvas renderer for Focus Timer.
 * Features Material rounded icons, dotted Nothing orbital countdown dial on Circle & 2x2 Card,
 * live Google Sans Flex Chronometer overlay while running, and silky halo transitions.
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
    ): RenderedFocus {
        val isCircle = WidgetPrefs.getFocusShape(context, widgetId) == WidgetPrefs.SHAPE_CIRCLE
        val isSquare = !isCircle && boxHeightDp >= 96f && boxWidthDp < boxHeightDp * 1.45f

        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            minWidthDp = if (isCircle) 58f else 110f,
            minHeightDp = when {
                isCircle -> 58f
                isSquare -> 96f
                else -> 44f
            },
            maxDimPx = maxDimPx,
        )
        val bmpW = bounds.widthPx
        val bmpH = bounds.heightPx
        val d = bounds.density

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scratch = WidgetCanvasUtils.scratch()
        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val accent = resolveAccent(state, themeStyle, surface)

        val progress = if (state.totalMs > 0L) {
            (state.remainingMs.toFloat() / state.totalMs.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        val phaseLabel = context.getString(
            if (state.isBreakPhase) R.string.focus_phase_break else R.string.focus_phase_focus,
        )
        val timeText = FocusTimerController.formatDuration(state.remainingMs)
        val invScale = 1f / bounds.scaleDown

        val chronoRect = RectF()
        val touchRect = RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat())
        val chronoSp: Float
        val touchVertical: Boolean

        when {
            isCircle -> {
                touchVertical = true
                chronoSp = renderCircle(
                    canvas = canvas,
                    w = bmpW.toFloat(),
                    h = bmpH.toFloat(),
                    d = d,
                    state = state,
                    progress = progress,
                    phaseLabel = phaseLabel,
                    timeText = timeText,
                    haloProgress = haloProgress,
                    pressScale = pressScale,
                    surface = surface,
                    accent = accent,
                    scratch = scratch,
                    outChronoRect = chronoRect,
                    outTouchRect = touchRect,
                )
            }

            isSquare -> {
                touchVertical = true
                chronoSp = renderSquareCard(
                    canvas = canvas,
                    w = bmpW.toFloat(),
                    h = bmpH.toFloat(),
                    d = d,
                    state = state,
                    progress = progress,
                    phaseLabel = phaseLabel,
                    timeText = timeText,
                    haloProgress = haloProgress,
                    pressScale = pressScale,
                    surface = surface,
                    accent = accent,
                    scratch = scratch,
                    outChronoRect = chronoRect,
                    outTouchRect = touchRect,
                )
            }

            else -> {
                touchVertical = false
                chronoSp = renderPill(
                    canvas = canvas,
                    w = bmpW.toFloat(),
                    h = bmpH.toFloat(),
                    d = d,
                    state = state,
                    progress = progress,
                    phaseLabel = phaseLabel,
                    timeText = timeText,
                    haloProgress = haloProgress,
                    pressScale = pressScale,
                    surface = surface,
                    accent = accent,
                    scratch = scratch,
                    outChronoRect = chronoRect,
                    outTouchRect = touchRect,
                )
            }
        }

        return RenderedFocus(
            bitmap = bitmap,
            primaryTextColor = surface.primaryText,
            chronoTextSp = chronoSp.coerceIn(9f, 28f),
            chronoPadLeftPx = (chronoRect.left * invScale).roundToInt().coerceAtLeast(0),
            chronoPadTopPx = (chronoRect.top * invScale).roundToInt().coerceAtLeast(0),
            chronoPadRightPx = ((bmpW - chronoRect.right) * invScale).roundToInt().coerceAtLeast(0),
            chronoPadBottomPx = ((bmpH - chronoRect.bottom) * invScale).roundToInt().coerceAtLeast(0),
            touchIsVertical = touchVertical,
            isCircle = isCircle,
            touchLeftPx = (touchRect.left * invScale).roundToInt().coerceAtLeast(0),
            touchTopPx = (touchRect.top * invScale).roundToInt().coerceAtLeast(0),
            touchRightPx = ((bmpW - touchRect.right) * invScale).roundToInt().coerceAtLeast(0),
            touchBottomPx = ((bmpH - touchRect.bottom) * invScale).roundToInt().coerceAtLeast(0),
        )
    }

    private fun renderPill(
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        state: FocusTimerController.FocusState,
        progress: Float,
        phaseLabel: String,
        timeText: String,
        haloProgress: Float,
        pressScale: Float,
        surface: WidgetCanvasUtils.SurfaceColors,
        accent: Int,
        scratch: WidgetCanvasUtils.RenderScratch,
        outChronoRect: RectF,
        outTouchRect: RectF,
    ): Float {
        val pillRect = WidgetCanvasUtils.computePillRect(
            w = w,
            h = h,
            d = d,
            padH = 5f * d,
            padV = 4f * d,
            maxPillHDp = 53f,
            maxWidthRatio = 3.16f,
            minWidthRatio = 2.50f,
            outRect = scratch.rectA,
        )
        outTouchRect.set(pillRect)
        val pillH = pillRect.height()

        canvas.save()
        canvas.scale(pressScale, pressScale, pillRect.centerX(), pillRect.centerY())
        WidgetCanvasUtils.drawRoundedSurface(canvas, pillRect, pillH / 2f, surface, d, scratch)

        val slotPad = 4.5f * d
        val orbDiameter = (pillH - slotPad * 2f).coerceAtLeast(18f * d)
        val orbR = orbDiameter / 2f
        val cy = pillRect.centerY()

        // Left: Orbital Play/Pause Ring
        val leftCx = pillRect.left + slotPad + orbR
        scratch.fillPaint.shader = null
        scratch.fillPaint.color = surface.surfaceVariant
        canvas.drawCircle(leftCx, cy, orbR - 1f * d, scratch.fillPaint)

        val arcRect = scratch.rectB.apply {
            set(leftCx - orbR + 2f * d, cy - orbR + 2f * d, leftCx + orbR - 2f * d, cy + orbR - 2f * d)
        }
        scratch.strokePaint.pathEffect = null
        scratch.strokePaint.strokeCap = Paint.Cap.ROUND
        scratch.strokePaint.strokeWidth = 2.4f * d
        scratch.strokePaint.color = ColorUtils.setAlphaComponent(accent, 65)
        canvas.drawArc(arcRect, -90f, 360f, false, scratch.strokePaint)
        scratch.strokePaint.color = accent
        canvas.drawArc(arcRect, -90f, 360f * progress, false, scratch.strokePaint)

        if (haloProgress < 1f) {
            val alpha = ((1f - haloProgress) * 165).roundToInt().coerceIn(0, 255)
            val maxSafeR = min(min(cy - 1.5f * d, h - cy - 1.5f * d), min(leftCx - 1.5f * d, w - leftCx - 1.5f * d))
            WidgetCanvasUtils.drawDotHalo(
                canvas,
                leftCx,
                cy,
                (orbR + haloProgress * 2.6f * d).coerceAtMost(maxSafeR),
                accent,
                alpha,
                d,
                scratch = scratch,
            )
        }

        drawPlayPauseGlyph(canvas, leftCx, cy, orbDiameter * 0.50f, surface.primaryText, state.running, d, scratch)

        // Right: Reset arrows / Cycle Preset mini orb
        val rightCx = pillRect.right - slotPad - orbR
        scratch.fillPaint.color = ColorUtils.setAlphaComponent(accent, if (surface.isDark) 42 else 28)
        canvas.drawCircle(rightCx, cy, orbR - 2.5f * d, scratch.fillPaint)
        val isResettable = state.running || state.remainingMs < state.totalMs - 1000L
        if (isResettable) {
            WidgetCanvasUtils.drawVectorIcon(
                canvas = canvas,
                srcPath = WidgetCanvasUtils.PATH_RESET_ARROWS,
                cx = rightCx,
                cy = cy,
                sizePx = orbDiameter * 0.46f,
                color = accent,
                scratch = scratch,
            )
        } else {
            val p = scratch.textPaint
            p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
            p.textAlign = Paint.Align.CENTER
            p.color = accent
            p.textSize = (orbDiameter * 0.30f).coerceIn(8.5f * d, 12f * d)
            val mFm = p.fontMetrics
            canvas.drawText("${state.presetMinutes}m", rightCx, cy - (mFm.ascent + mFm.descent) / 2f, p)
        }

        // Center area
        val centerLeft = leftCx + orbR + 5f * d
        val centerRight = rightCx - orbR - 5f * d
        val centerMaxW = (centerRight - centerLeft).coerceAtLeast(28f * d)
        val centerX = (centerLeft + centerRight) / 2f

        val p = scratch.textPaint
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        p.textAlign = Paint.Align.CENTER
        p.color = accent
        p.textSize = (pillH * 0.16f).coerceIn(7f * d, 9.5f * d)
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
        val labelFm = p.fontMetrics
        val labelH = labelFm.descent - labelFm.ascent
        val labelText = if (state.completedSessions > 0 && !state.running) {
            "$phaseLabel • ${state.completedSessions}"
        } else {
            phaseLabel
        }

        val innerPadV = (pillH * 0.11f).coerceIn(4f * d, 6.5f * d)
        val stackGap = 1f * d
        val maxTimeH = (pillH - innerPadV * 2f - labelH - stackGap).coerceAtLeast(10f * d)
        val prefTimePx = (pillH * 0.34f).coerceIn(10f * d, 19.5f * d).coerceAtMost(maxTimeH * 0.92f)
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        val fittedTimePx = WidgetCanvasUtils.computeFitTextSize(timeText, p, centerMaxW, prefTimePx, 8.5f * d)
        p.textSize = fittedTimePx
        val tFm = p.fontMetrics
        val timeH = tFm.descent - tFm.ascent
        val totalStackH = labelH + stackGap + timeH
        val stackTop = cy - totalStackH / 2f

        p.color = accent
        p.textSize = (pillH * 0.16f).coerceIn(7f * d, 9.5f * d)
        canvas.drawText(
            WidgetCanvasUtils.fitTextWithEllipsis(labelText, p, centerMaxW),
            centerX,
            stackTop - labelFm.ascent,
            p,
        )

        val timeTop = stackTop + labelH + stackGap
        val timeBottom = timeTop + timeH
        outChronoRect.set(centerLeft, (timeTop - 1f * d).coerceAtLeast(pillRect.top), centerRight, (timeBottom + 1f * d).coerceAtMost(pillRect.bottom))

        if (!state.running) {
            p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
            p.textAlign = Paint.Align.CENTER
            p.color = surface.primaryText
            WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
            p.textSize = fittedTimePx
            canvas.drawText(
                timeText,
                centerX,
                outChronoRect.centerY() - (tFm.ascent + tFm.descent) / 2f,
                p,
            )
        }

        canvas.restore()
        return (fittedTimePx / d).coerceIn(9f, 24f)
    }

    private fun renderCircle(
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        state: FocusTimerController.FocusState,
        progress: Float,
        phaseLabel: String,
        timeText: String,
        haloProgress: Float,
        pressScale: Float,
        surface: WidgetCanvasUtils.SurfaceColors,
        accent: Int,
        scratch: WidgetCanvasUtils.RenderScratch,
        outChronoRect: RectF,
        outTouchRect: RectF,
    ): Float {
        val pad = 7f * d
        val r = ((min(w, h) - pad * 2f) / 2f).coerceAtLeast(22f * d)
        val cx = w / 2f
        val cy = h / 2f
        outTouchRect.set(cx - r, cy - r, cx + r, cy + r)

        canvas.save()
        canvas.scale(pressScale, pressScale, cx, cy)

        WidgetCanvasUtils.drawCircleSurface(canvas, cx, cy, r, surface, d, scratch)

        if (!surface.isTranslucent || surface.surfaceAlphaRatio > 0.12f) {
            val orbAlpha = if (surface.isTranslucent) {
                (26 * surface.surfaceAlphaRatio).roundToInt().coerceAtLeast(8)
            } else {
                if (surface.isDark) 42 else 28
            }
            scratch.fillPaint.shader = RadialGradient(
                cx,
                cy,
                r * 0.92f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(accent, orbAlpha),
                    Color.TRANSPARENT,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, r * 0.92f, scratch.fillPaint)
            scratch.fillPaint.shader = null
        }

        val ringInset = (r * 0.14f).coerceIn(4f * d, 9f * d)
        val ringStroke = (r * 0.095f).coerceIn(2.6f * d, 4.8f * d)
        val ringR = r - ringInset

        // Delicate Nothing dot perimeter ticks inside the outer rim
        if (r >= 26f * d) {
            drawDialTickDots(canvas, cx, cy, ringR, progress, surface, accent, d, scratch)
        }

        val arcRect = scratch.rectB.apply { set(cx - ringR, cy - ringR, cx + ringR, cy + ringR) }
        val trackPaint = scratch.strokePaint
        trackPaint.pathEffect = null
        trackPaint.strokeWidth = ringStroke
        trackPaint.strokeCap = Paint.Cap.ROUND
        trackPaint.color = ColorUtils.setAlphaComponent(surface.surfaceVariant, 220)
        canvas.drawArc(arcRect, -90f, 360f, false, trackPaint)

        trackPaint.color = accent
        canvas.drawArc(arcRect, -90f, 360f * progress, false, trackPaint)

        if (haloProgress < 1f) {
            val alpha = ((1f - haloProgress) * 185).roundToInt().coerceIn(0, 255)
            WidgetCanvasUtils.drawDotHalo(canvas, cx, cy, r + haloProgress * 3.2f * d, accent, alpha, d, scratch = scratch)
        }

        val innerW = ringR * 1.44f
        val p = scratch.textPaint
        p.textAlign = Paint.Align.CENTER
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)

        if (r >= 28f * d) {
            p.color = accent
            val labelMaxW = (ringR * 1.16f).coerceAtLeast(20f * d)
            p.textSize = WidgetCanvasUtils.computeFitTextSize(
                phaseLabel,
                p,
                labelMaxW,
                (r * 0.165f).coerceIn(7f * d, 10.5f * d),
                6.4f * d,
            )
            val lFm = p.fontMetrics
            canvas.drawText(
                WidgetCanvasUtils.fitTextWithEllipsis(phaseLabel, p, labelMaxW),
                cx,
                cy - ringR * 0.56f - (lFm.ascent + lFm.descent) / 2f,
                p,
            )
        }

        val timePx = (r * 0.36f).coerceIn(10f * d, 24f * d)
        val fittedTimePx = WidgetCanvasUtils.computeFitTextSize(timeText, p, innerW, timePx, 8.2f * d)
        p.textSize = fittedTimePx
        val tFm = p.fontMetrics
        val timeHalfH = (tFm.descent - tFm.ascent) / 2f + 1.5f * d
        val timeCy = cy - r * 0.06f
        outChronoRect.set(cx - innerW / 2f, (timeCy - timeHalfH).coerceAtLeast(cy - ringR + 2f * d), cx + innerW / 2f, timeCy + timeHalfH)

        if (!state.running) {
            p.color = surface.primaryText
            canvas.drawText(timeText, cx, timeCy - (tFm.ascent + tFm.descent) / 2f, p)
        }

        if (r >= 22f * d) {
            val btnR = (r * 0.21f).coerceIn(5.2f * d, 14f * d)
            val btnGap = (r * 0.12f).coerceIn(3f * d, 8f * d)
            val btnY = cy + ringR * 0.50f
            val playCx = cx - btnGap / 2f - btnR
            val resetCx = cx + btnGap / 2f + btnR

            val playFill = if (surface.isLiquidGlass) ColorUtils.setAlphaComponent(accent, 224) else accent
            if (surface.isLiquidGlass) {
                val playRect = RectF(playCx - btnR, btnY - btnR, playCx + btnR, btnY + btnR)
                WidgetCanvasUtils.drawInnerGlassPill(canvas, playRect, btnR, playFill, surface, d, scratch)
            } else {
                scratch.fillPaint.shader = null
                scratch.fillPaint.color = playFill
                canvas.drawCircle(playCx, btnY, btnR, scratch.fillPaint)
            }
            val glyphOnAccent = surface.palette?.onPrimary
                ?: if (ColorUtils.calculateLuminance(playFill) > 0.55) Color.rgb(20, 22, 26) else Color.WHITE
            drawPlayPauseGlyph(canvas, playCx, btnY, btnR * 1.15f, glyphOnAccent, state.running, d, scratch)

            if (surface.isLiquidGlass) {
                val resetRect = RectF(resetCx - btnR, btnY - btnR, resetCx + btnR, btnY + btnR)
                WidgetCanvasUtils.drawInnerGlassPill(canvas, resetRect, btnR, surface.surfaceVariant, surface, d, scratch)
            } else {
                scratch.fillPaint.shader = null
                scratch.fillPaint.color = surface.surfaceVariant
                canvas.drawCircle(resetCx, btnY, btnR, scratch.fillPaint)
            }
            val isResettable = state.running || state.remainingMs < state.totalMs - 1000L
            if (isResettable) {
                WidgetCanvasUtils.drawVectorIcon(
                    canvas = canvas,
                    srcPath = WidgetCanvasUtils.PATH_RESET_ARROWS,
                    cx = resetCx,
                    cy = btnY,
                    sizePx = btnR * 1.05f,
                    color = surface.primaryText,
                    scratch = scratch,
                )
            } else {
                p.textAlign = Paint.Align.CENTER
                p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
                p.color = surface.primaryText
                val presetStr = "${state.presetMinutes}m"
                p.textSize = WidgetCanvasUtils.computeFitTextSize(
                    presetStr,
                    p,
                    btnR * 1.66f,
                    (btnR * 0.72f).coerceIn(5.8f * d, 11f * d),
                    5.5f * d,
                )
                WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
                val mFm = p.fontMetrics
                canvas.drawText(presetStr, resetCx, btnY - (mFm.ascent + mFm.descent) / 2f, p)
            }
        } else if (r >= 18f * d) {
            drawPlayPauseGlyph(canvas, cx, cy + ringR * 0.48f, (r * 0.26f).coerceIn(8f * d, 12f * d), accent, state.running, d, scratch)
        }

        canvas.restore()
        return (fittedTimePx / d).coerceIn(9f, 26f)
    }

    private fun renderSquareCard(
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        state: FocusTimerController.FocusState,
        progress: Float,
        phaseLabel: String,
        timeText: String,
        haloProgress: Float,
        pressScale: Float,
        surface: WidgetCanvasUtils.SurfaceColors,
        accent: Int,
        scratch: WidgetCanvasUtils.RenderScratch,
        outChronoRect: RectF,
        outTouchRect: RectF,
    ): Float {
        val pad = 6f * d
        val cardRect = scratch.rectA.apply { set(pad, pad, w - pad, h - pad) }
        outTouchRect.set(cardRect)
        val cw = cardRect.width()
        val ch = cardRect.height()

        canvas.save()
        canvas.scale(pressScale, pressScale, cardRect.centerX(), cardRect.centerY())

        WidgetCanvasUtils.drawRoundedSurface(canvas, cardRect, min(cw, ch) * 0.16f, surface, d, scratch)

        if (!surface.isTranslucent || surface.surfaceAlphaRatio > 0.12f) {
            val orbAlpha = if (surface.isTranslucent) {
                (26 * surface.surfaceAlphaRatio).roundToInt().coerceAtLeast(8)
            } else {
                if (surface.isDark) 40 else 24
            }
            scratch.fillPaint.shader = RadialGradient(
                cardRect.centerX(),
                cardRect.top + ch * 0.42f,
                min(cw, ch) * 0.44f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(accent, orbAlpha),
                    Color.TRANSPARENT,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cardRect.centerX(), cardRect.top + ch * 0.42f, min(cw, ch) * 0.44f, scratch.fillPaint)
            scratch.fillPaint.shader = null
        }

        val innerPad = (min(cw, ch) * 0.072f).coerceIn(6.5f * d, 12f * d)
        val p = scratch.textPaint
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        p.textSize = (ch * 0.078f).coerceIn(8.5f * d, 12.5f * d)
        p.color = accent
        p.textAlign = Paint.Align.LEFT
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
        val hFm = p.fontMetrics
        val headerH = hFm.descent - hFm.ascent
        val headerTextY = cardRect.top + innerPad - hFm.ascent
        canvas.drawText(phaseLabel, cardRect.left + innerPad, headerTextY, p)

        if (state.completedSessions > 0) {
            p.textAlign = Paint.Align.RIGHT
            p.color = surface.secondaryText
            val doneStr = "${state.completedSessions} done"
            val doneMaxW = (cw - innerPad * 2f - p.measureText(phaseLabel) - 6f * d).coerceAtLeast(0f)
            if (doneMaxW >= 18f * d) {
                canvas.drawText(
                    WidgetCanvasUtils.fitTextWithEllipsis(doneStr, p, doneMaxW),
                    cardRect.right - innerPad,
                    headerTextY,
                    p,
                )
            }
        }

        val btnH = (ch * 0.21f).coerceIn(20f * d, 34f * d)
        val btnY = cardRect.bottom - innerPad - btnH
        val playW = (cw - innerPad * 2f - 6f * d) * 0.64f
        val playRect = RectF(cardRect.left + innerPad, btnY, cardRect.left + innerPad + playW, btnY + btnH)
        val resetRect = RectF(playRect.right + 6f * d, btnY, cardRect.right - innerPad, btnY + btnH)

        // Hero Centerpiece: 300-deg Orbital Focus Dial with Perimeter Dot Markers
        val dialTop = cardRect.top + innerPad + headerH + 3f * d
        val dialBottom = btnY - 4f * d
        val dialH = (dialBottom - dialTop).coerceAtLeast(22f * d)
        val dialR = (min(cw - innerPad * 2f - 6f * d, dialH - 6f * d) * 0.48f).coerceIn(13f * d, 46f * d)
        val dialCx = cardRect.centerX()
        val dialCy = (dialTop + dialBottom) / 2f

        drawDialTickDots(canvas, dialCx, dialCy, dialR + 2.6f * d, progress, surface, accent, d, scratch)

        val dialStroke = (dialR * 0.12f).coerceIn(2.6f * d, 5.0f * d)
        val dialArc = scratch.rectB.apply { set(dialCx - dialR, dialCy - dialR, dialCx + dialR, dialCy + dialR) }
        scratch.strokePaint.pathEffect = null
        scratch.strokePaint.strokeWidth = dialStroke
        scratch.strokePaint.strokeCap = Paint.Cap.ROUND
        scratch.strokePaint.color = surface.surfaceVariant
        canvas.drawArc(dialArc, 125f, 290f, false, scratch.strokePaint)

        scratch.strokePaint.color = accent
        canvas.drawArc(dialArc, 125f, 290f * progress, false, scratch.strokePaint)

        val innerW = dialR * 1.46f
        val timePx = (dialR * 0.56f).coerceIn(10f * d, 28f * d)
        p.textAlign = Paint.Align.CENTER
        p.color = surface.primaryText
        val fittedTimePx = WidgetCanvasUtils.computeFitTextSize(timeText, p, innerW, timePx, 8.5f * d)
        p.textSize = fittedTimePx
        val tFm = p.fontMetrics
        val halfTimeH = (tFm.descent - tFm.ascent) / 2f + 1.5f * d
        outChronoRect.set(dialCx - innerW / 2f, dialCy - halfTimeH, dialCx + innerW / 2f, dialCy + halfTimeH)

        if (!state.running) {
            canvas.drawText(
                timeText,
                dialCx,
                dialCy - (tFm.ascent + tFm.descent) / 2f,
                p,
            )
        }

        // Bottom Controls
        val playFill = if (surface.isLiquidGlass) ColorUtils.setAlphaComponent(accent, 224) else accent
        if (surface.isLiquidGlass) {
            WidgetCanvasUtils.drawInnerGlassPill(canvas, playRect, btnH / 2f, playFill, surface, d, scratch)
        } else {
            scratch.fillPaint.shader = null
            scratch.fillPaint.color = playFill
            canvas.drawRoundRect(playRect, btnH / 2f, btnH / 2f, scratch.fillPaint)
        }
        val glyphOnAccent = surface.palette?.onPrimary
            ?: if (ColorUtils.calculateLuminance(playFill) > 0.55) Color.rgb(20, 22, 26) else Color.WHITE

        // Icon + Label inside Start/Pause pill (fitted cleanly to playRect)
        val btnGlyphSize = (btnH * 0.44f).coerceAtMost(14f * d)
        val btnText = if (state.running) "Pause" else "Start"
        p.clearShadowLayer()
        p.textAlign = Paint.Align.LEFT
        p.color = glyphOnAccent
        val maxBtnTextW = (playRect.width() - btnGlyphSize - 10f * d).coerceAtLeast(18f * d)
        p.textSize = WidgetCanvasUtils.computeFitTextSize(
            btnText,
            p,
            maxBtnTextW,
            (btnH * 0.36f).coerceIn(8.5f * d, 12.5f * d),
            7.2f * d,
        )
        val bFm = p.fontMetrics
        val labelW = p.measureText(btnText)
        val pairW = btnGlyphSize + 3f * d + labelW
        val pairLeft = playRect.centerX() - pairW / 2f
        drawPlayPauseGlyph(canvas, pairLeft + btnGlyphSize * 0.42f, playRect.centerY(), btnGlyphSize, glyphOnAccent, state.running, d, scratch)
        canvas.drawText(btnText, pairLeft + btnGlyphSize + 2f * d, playRect.centerY() - (bFm.ascent + bFm.descent) / 2f, p)

        // Reset / Cycle Preset button
        WidgetCanvasUtils.drawInnerGlassPill(canvas, resetRect, btnH / 2f, surface.surfaceVariant, surface, d, scratch)
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
        p.textAlign = Paint.Align.CENTER
        p.color = surface.primaryText
        val isResettable = state.running || state.remainingMs < state.totalMs - 1000L
        if (isResettable) {
            WidgetCanvasUtils.drawVectorIcon(
                canvas = canvas,
                srcPath = WidgetCanvasUtils.PATH_RESET_ARROWS,
                cx = resetRect.centerX(),
                cy = resetRect.centerY(),
                sizePx = btnH * 0.50f,
                color = surface.primaryText,
                scratch = scratch,
            )
        } else {
            val presetStr = "${state.presetMinutes}m"
            p.textSize = WidgetCanvasUtils.computeFitTextSize(
                presetStr,
                p,
                (resetRect.width() - 6f * d).coerceAtLeast(14f * d),
                (btnH * 0.36f).coerceIn(8f * d, 12f * d),
                6.8f * d,
            )
            val mFm = p.fontMetrics
            canvas.drawText(presetStr, resetRect.centerX(), resetRect.centerY() - (mFm.ascent + mFm.descent) / 2f, p)
        }

        if (haloProgress < 1f) {
            val alpha = ((1f - haloProgress) * 165).roundToInt().coerceIn(0, 255)
            WidgetCanvasUtils.drawDotHalo(
                canvas,
                dialCx,
                dialCy,
                dialR + haloProgress * 4.5f * d,
                accent,
                alpha,
                d,
                scratch = scratch,
            )
        }

        canvas.restore()
        return (fittedTimePx / d).coerceIn(9f, 28f)
    }

    private fun drawDialTickDots(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        progress: Float,
        surface: WidgetCanvasUtils.SurfaceColors,
        accent: Int,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        val count = 16
        val dotR = 1.25f * d
        val p = scratch.fillPaint
        p.shader = null
        for (i in 0 until count) {
            val frac = i.toFloat() / (count - 1).coerceAtLeast(1)
            val deg = 125f + 290f * frac
            val rad = Math.toRadians(deg.toDouble())
            val dx = cx + (radius * cos(rad)).toFloat()
            val dy = cy + (radius * sin(rad)).toFloat()
            p.color = if (frac <= progress) {
                ColorUtils.setAlphaComponent(accent, 190)
            } else {
                ColorUtils.setAlphaComponent(surface.secondaryText, 55)
            }
            canvas.drawCircle(dx, dy, dotR, p)
        }
    }

    private fun drawPlayPauseGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        isRunning: Boolean,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        if (isRunning) {
            val fill = scratch.fillPaint
            fill.shader = null
            fill.color = color
            val barW = (sizePx * 0.22f).coerceAtLeast(1.8f * d)
            val barH = sizePx * 0.62f
            val gap = barW * 0.52f
            val left = RectF(cx - gap - barW, cy - barH / 2f, cx - gap, cy + barH / 2f)
            val right = RectF(cx + gap, cy - barH / 2f, cx + gap + barW, cy + barH / 2f)
            canvas.drawRoundRect(left, barW / 2f, barW / 2f, fill)
            canvas.drawRoundRect(right, barW / 2f, barW / 2f, fill)
        } else {
            WidgetCanvasUtils.drawVectorIcon(
                canvas = canvas,
                srcPath = WidgetCanvasUtils.PATH_PLAY_ROUNDED,
                cx = cx + sizePx * 0.04f,
                cy = cy,
                sizePx = sizePx,
                color = color,
                scratch = scratch,
            )
        }
    }

    private fun resolveAccent(
        state: FocusTimerController.FocusState,
        themeStyle: WidgetThemeStyle,
        surface: WidgetCanvasUtils.SurfaceColors,
    ): Int {
        if (themeStyle == WidgetThemeStyle.MONOCHROME) {
            return if (surface.isDark) Color.rgb(242, 243, 246) else Color.rgb(24, 25, 29)
        }
        surface.palette?.let { palette ->
            return if (state.isBreakPhase) palette.secondary else palette.primary
        }
        return if (state.isBreakPhase) Color.rgb(46, 158, 91) else Color.rgb(215, 25, 33)
    }
}
