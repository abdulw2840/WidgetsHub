package com.widgetshub.app.widgets.vitals

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetMaterialYouPalette
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Adaptive responsive renderer for System Info widgets (Color, Monochrome, and Pure Material You).
 * Automatically adapts between:
 *  - Pill (2x1 / 4x1)
 *  - Wide 1x4 Bento Row (4x2 / landscape)
 *  - Tall 4x1 Stacked Telemetry Cards (2x4 / portrait)
 *  - Balanced 2x2 Quad Bento Grid (square)
 * Strictly measures vertical bounds from FontMetrics so text and bars never overlap at any size.
 */
object VitalsRenderer {

    private data class InfoMetric(
        val title: String,
        val value: String,
        val sub: String,
        val fraction: Float,
        val icon: Path,
        val accent: Int,
        val cardBg: Int,
        val cardFg: Int,
        val cardSub: Int,
        val trackBg: Int,
    )

    data class RenderedVitals(
        val bitmap: Bitmap,
        val isPill: Boolean,
        val padLeftPx: Int,
        val padTopPx: Int,
        val padRightPx: Int,
        val padBottomPx: Int,
    )

    fun render(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        boxWidthDp: Float,
        boxHeightDp: Float,
        waveProgress: Float = 1f,
        haloProgress: Float = 1f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
    ): Bitmap = renderWithBounds(
        context = context,
        themeStyle = themeStyle,
        widgetId = widgetId,
        boxWidthDp = boxWidthDp,
        boxHeightDp = boxHeightDp,
        waveProgress = waveProgress,
        haloProgress = haloProgress,
        pressScale = pressScale,
        maxDimPx = maxDimPx,
    ).bitmap

    fun renderWithBounds(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        boxWidthDp: Float,
        boxHeightDp: Float,
        waveProgress: Float = 1f,
        haloProgress: Float = 1f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
    ): RenderedVitals {
        val isPill = boxHeightDp < 92f
        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            minWidthDp = 110f,
            minHeightDp = if (isPill) 44f else 92f,
            maxDimPx = maxDimPx,
        )
        val w = bounds.widthPx.toFloat()
        val h = bounds.heightPx.toFloat()
        val d = bounds.density

        val bitmap = Bitmap.createBitmap(bounds.widthPx, bounds.heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scratch = WidgetCanvasUtils.scratch()

        val snap = VitalsController.readLocalSnapshot(context)
        if (waveProgress >= 1f && haloProgress >= 1f) {
            VitalsController.markRendered(snap)
        }
        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val isMaterialYou = themeStyle == WidgetThemeStyle.MATERIAL_YOU && surface.palette != null
        val fahrenheit = WidgetPrefs.isVitalsFahrenheit(context)
        val showPower = WidgetPrefs.isVitalsShowPower(context)
        val metrics = buildMetrics(context, snap, fahrenheit, showPower, themeStyle, surface)

        val touchRect = if (isPill) {
            renderPill(
                canvas = canvas,
                w = w,
                h = h,
                d = d,
                boxWidthDp = boxWidthDp,
                snap = snap,
                metrics = metrics,
                waveProgress = waveProgress,
                haloProgress = haloProgress,
                pressScale = pressScale,
                isMaterialYou = isMaterialYou,
                surface = surface,
                scratch = scratch,
            )
        } else {
            renderResponsiveDashboard(
                context = context,
                canvas = canvas,
                w = w,
                h = h,
                d = d,
                snap = snap,
                metrics = metrics,
                waveProgress = waveProgress,
                haloProgress = haloProgress,
                pressScale = pressScale,
                isMaterialYou = isMaterialYou,
                surface = surface,
                scratch = scratch,
            )
        }

        val invScale = 1f / bounds.scaleDown
        return RenderedVitals(
            bitmap = bitmap,
            isPill = isPill,
            padLeftPx = (touchRect.left * invScale).roundToInt().coerceAtLeast(0),
            padTopPx = (touchRect.top * invScale).roundToInt().coerceAtLeast(0),
            padRightPx = ((bounds.widthPx - touchRect.right) * invScale).roundToInt().coerceAtLeast(0),
            padBottomPx = ((bounds.heightPx - touchRect.bottom) * invScale).roundToInt().coerceAtLeast(0),
        )
    }

    private fun renderPill(
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        boxWidthDp: Float,
        snap: VitalsController.VitalsSnapshot,
        metrics: List<InfoMetric>,
        waveProgress: Float,
        haloProgress: Float,
        pressScale: Float,
        isMaterialYou: Boolean,
        surface: WidgetCanvasUtils.SurfaceColors,
        scratch: WidgetCanvasUtils.RenderScratch,
    ): RectF {
        val widePill = boxWidthDp >= 220f
        val pillRect = WidgetCanvasUtils.computePillRect(
            w = w,
            h = h,
            d = d,
            padH = 5f * d,
            padV = 4f * d,
            maxPillHDp = 54f,
            maxWidthRatio = if (widePill) 6.2f else 3.20f,
            minWidthRatio = 2.50f,
            outRect = scratch.rectA,
        )
        val pillH = pillRect.height()

        canvas.save()
        canvas.scale(pressScale, pressScale, pillRect.centerX(), pillRect.centerY())

        drawOuterSurface(canvas, pillRect, pillH / 2f, isMaterialYou, surface, d, scratch)

        val primary = metrics[0]

        val slotPad = 4.5f * d
        val orbDiameter = (pillH - slotPad * 2f).coerceAtLeast(18f * d)
        val orbR = orbDiameter / 2f
        val cy = pillRect.centerY()
        val orbCx = pillRect.left + slotPad + orbR

        if (isMaterialYou && surface.palette != null) {
            val spinDeg = if (haloProgress < 1f) {
                kotlin.math.sin(haloProgress * kotlin.math.PI).toFloat() * 18f
            } else {
                0f
            }
            WidgetCanvasUtils.drawExpressiveScallop(
                canvas = canvas,
                cx = orbCx,
                cy = cy,
                baseRadius = orbR * 0.90f,
                fillColor = surface.palette.primary,
                lobes = 8,
                amplitudeRatio = 0.08f,
                rotationDeg = spinDeg,
                scratch = scratch,
            )
            val p = scratch.textPaint
            p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
            p.textAlign = Paint.Align.CENTER
            p.color = surface.palette.onPrimary
            p.textSize = WidgetCanvasUtils.computeFitTextSize(
                primary.value,
                p,
                orbDiameter * 0.72f,
                (orbR * 0.54f).coerceAtLeast(8f * d),
                6.5f * d,
            )
            val fm = p.fontMetrics
            canvas.drawText(primary.value, orbCx, cy - (fm.ascent + fm.descent) / 2f, p)
        } else {
            drawMiniProgressArc(
                canvas = canvas,
                cx = orbCx,
                cy = cy,
                radius = orbR - 2f * d,
                fraction = primary.fraction * waveProgress.coerceIn(0f, 1.05f),
                strokeW = (orbR * 0.22f).coerceIn(2.2f * d, 4.2f * d),
                activeColor = primary.accent,
                trackColor = primary.trackBg,
                scratch = scratch,
            )
            val p = scratch.textPaint
            p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
            p.textAlign = Paint.Align.CENTER
            p.color = surface.primaryText
            p.textSize = WidgetCanvasUtils.computeFitTextSize(
                primary.value,
                p,
                orbDiameter * 0.70f,
                (orbR * 0.52f).coerceAtLeast(8f * d),
                6.5f * d,
            )
            val fm = p.fontMetrics
            canvas.drawText(primary.value, orbCx, cy - (fm.ascent + fm.descent) / 2f, p)
        }

        if (haloProgress < 1f) {
            val alpha = ((1f - haloProgress) * 160).roundToInt().coerceIn(0, 255)
            val maxSafeR = min(min(cy - 1.5f * d, h - cy - 1.5f * d), min(orbCx - 1.5f * d, w - orbCx - 1.5f * d))
            WidgetCanvasUtils.drawDotHalo(
                canvas,
                orbCx,
                cy,
                (orbR + haloProgress * 2.6f * d).coerceAtMost(maxSafeR),
                primary.accent,
                alpha,
                d,
                scratch = scratch,
            )
        }

        val p = scratch.textPaint
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = WidgetCanvasUtils.SANS_REGULAR
            textAlign = Paint.Align.LEFT
            color = surface.secondaryText
        }
        WidgetCanvasUtils.applyReadableTextStyle(subPaint, surface, d)

        val rest = metrics.drop(1)
        if (widePill && rest.isNotEmpty()) {
            val contentLeft = orbCx + orbR + 10f * d
            val contentRight = pillRect.right - 12f * d
            val colW = ((contentRight - contentLeft) / rest.size).coerceAtLeast(30f * d)
            rest.forEachIndexed { idx, item ->
                val x = contentLeft + colW * idx + 4f * d
                val maxW = (colW - 8f * d).coerceAtLeast(22f * d)
                drawStackedLines(
                    canvas = canvas,
                    x = x,
                    cy = cy,
                    maxW = maxW,
                    topText = "${item.title} ${item.value}",
                    subText = item.sub,
                    topSize = pillH * 0.21f,
                    subSize = pillH * 0.17f,
                    topColor = surface.primaryText,
                    subColor = surface.secondaryText,
                    topPaint = p,
                    subPaint = subPaint,
                    d = d,
                )
            }
        } else if (rest.isEmpty()) {
            val textLeft = orbCx + orbR + 9f * d
            val textMaxW = (pillRect.right - 12f * d - textLeft).coerceAtLeast(28f * d)
            drawStackedLines(
                canvas = canvas,
                x = textLeft,
                cy = cy,
                maxW = textMaxW,
                topText = "${primary.title} • ${primary.value}",
                subText = primary.sub,
                topSize = pillH * 0.22f,
                subSize = pillH * 0.18f,
                topColor = surface.primaryText,
                subColor = surface.secondaryText,
                topPaint = p,
                subPaint = subPaint,
                d = d,
            )
        } else {
            val textLeft = orbCx + orbR + 7f * d
            val rightLimit = pillRect.right - slotPad - 5f * d
            val availRightW = (rightLimit - textLeft).coerceAtLeast(24f * d)
            val tail = rest.last()
            val chipLabel = "${tail.title} ${tail.value}"
            val showChip = availRightW >= 78f * d

            val textMaxW: Float
            if (showChip) {
                p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
                p.textSize = (pillH * 0.20f).coerceIn(7.5f * d, 11f * d)
                val chipPadX = 6.5f * d
                val maxChipW = availRightW * 0.46f
                val chipW = (p.measureText(chipLabel) + chipPadX * 2f).coerceIn(30f * d, maxChipW)
                val chipH = (pillH * 0.54f).coerceAtMost(pillH - 10f * d)
                val chipRect = RectF(
                    pillRect.right - slotPad - 2f * d - chipW,
                    cy - chipH / 2f,
                    pillRect.right - slotPad - 2f * d,
                    cy + chipH / 2f,
                )
                scratch.fillPaint.shader = null
                scratch.fillPaint.color = if (isMaterialYou && surface.palette != null) {
                    surface.palette.secondaryContainer
                } else {
                    surface.surfaceVariant
                }
                canvas.drawRoundRect(chipRect, chipH / 2f, chipH / 2f, scratch.fillPaint)

                p.textAlign = Paint.Align.CENTER
                p.color = if (isMaterialYou && surface.palette != null) {
                    surface.palette.onSecondaryContainer
                } else {
                    surface.primaryText
                }
                p.textSize = WidgetCanvasUtils.computeFitTextSize(
                    chipLabel,
                    p,
                    (chipW - 6f * d).coerceAtLeast(16f * d),
                    (pillH * 0.20f).coerceIn(7.2f * d, 11f * d),
                    6.5f * d,
                )
                val cFm = p.fontMetrics
                canvas.drawText(
                    WidgetCanvasUtils.fitTextWithEllipsis(chipLabel, p, (chipW - 6f * d).coerceAtLeast(16f * d)),
                    chipRect.centerX(),
                    chipRect.centerY() - (cFm.ascent + cFm.descent) / 2f,
                    p,
                )
                textMaxW = (chipRect.left - 6f * d - textLeft).coerceAtLeast(0f)
            } else {
                textMaxW = availRightW
            }

            if (textMaxW >= 18f * d) {
                val midMetric = rest.first()
                val topSummary = if (rest.size >= 2) "${midMetric.title} ${midMetric.value}" else primary.title
                val subSummary = if (rest.size >= 2 && rest[0].sub.isNotEmpty()) rest[0].sub else primary.sub
                drawStackedLines(
                    canvas = canvas,
                    x = textLeft,
                    cy = cy,
                    maxW = textMaxW,
                    maxH = pillH * 0.78f,
                    topText = topSummary,
                    subText = subSummary,
                    topSize = pillH * 0.21f,
                    subSize = pillH * 0.175f,
                    topColor = surface.primaryText,
                    subColor = surface.secondaryText,
                    topPaint = p,
                    subPaint = subPaint,
                    d = d,
                )
            }
        }

        val outRect = RectF(pillRect)
        canvas.restore()
        return outRect
    }

    private fun renderResponsiveDashboard(
        context: Context,
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        snap: VitalsController.VitalsSnapshot,
        metrics: List<InfoMetric>,
        waveProgress: Float,
        haloProgress: Float,
        pressScale: Float,
        isMaterialYou: Boolean,
        surface: WidgetCanvasUtils.SurfaceColors,
        scratch: WidgetCanvasUtils.RenderScratch,
    ): RectF {
        val outerPad = 5f * d
        val cardRect = scratch.rectA.apply { set(outerPad, outerPad, w - outerPad, h - outerPad) }
        val cw = cardRect.width()
        val ch = cardRect.height()

        canvas.save()
        canvas.scale(pressScale, pressScale, cardRect.centerX(), cardRect.centerY())

        // Unified smooth concentric outer shape
        val outerCorner = if (isMaterialYou) {
            min(min(cw, ch) * 0.22f, 28f * d)
        } else {
            min(min(cw, ch) * 0.16f, 22f * d)
        }
        drawOuterSurface(canvas, cardRect, outerCorner, isMaterialYou, surface, d, scratch)

        val innerPad = (min(cw, ch) * 0.068f).coerceIn(6.5f * d, 11f * d)
        val tileGap = (min(cw, ch) * 0.036f).coerceIn(4f * d, 7f * d)
        val innerCorner = (outerCorner - innerPad * 0.65f).coerceIn(8f * d, 20f * d)

        // Clean Header: Icon + "System Info"
        val headerH = (min(cw, ch) * 0.095f).coerceIn(11f * d, 16f * d)
        val headerCy = cardRect.top + innerPad + headerH / 2f
        val iconSz = headerH * 0.92f
        val iconCx = cardRect.left + innerPad + iconSz / 2f

        if (isMaterialYou && surface.palette != null) {
            WidgetCanvasUtils.drawExpressiveScallop(
                canvas = canvas,
                cx = iconCx,
                cy = headerCy,
                baseRadius = iconSz * 0.52f,
                fillColor = surface.palette.primaryContainer,
                lobes = 6,
                amplitudeRatio = 0.09f,
                scratch = scratch,
            )
            WidgetCanvasUtils.drawVectorIcon(
                canvas,
                WidgetCanvasUtils.PATH_CPU_CHIP,
                iconCx,
                headerCy,
                iconSz * 0.64f,
                surface.palette.onPrimaryContainer,
                scratch = scratch,
            )
        } else {
            WidgetCanvasUtils.drawVectorIcon(
                canvas,
                WidgetCanvasUtils.PATH_CPU_CHIP,
                iconCx,
                headerCy,
                iconSz * 0.85f,
                metrics[0].accent,
                scratch = scratch,
            )
        }

        val titleRightLimit = cardRect.right - innerPad

        val p = scratch.textPaint
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        p.textAlign = Paint.Align.LEFT
        p.color = surface.primaryText
        p.textSize = (headerH * 0.72f).coerceIn(9.5f * d, 13f * d)
        val titleStart = iconCx + iconSz / 2f + 6f * d
        val hFm = p.fontMetrics
        canvas.drawText(
            WidgetCanvasUtils.fitTextWithEllipsis(
                context.getString(R.string.vitals_widget_label),
                p,
                (titleRightLimit - titleStart).coerceAtLeast(32f * d),
            ),
            titleStart,
            headerCy - (hFm.ascent + hFm.descent) / 2f,
            p,
        )

        val bodyTop = cardRect.top + innerPad + headerH + 6f * d
        val bodyBottom = cardRect.bottom - innerPad
        val bodyLeft = cardRect.left + innerPad
        val bodyRight = cardRect.right - innerPad
        val bodyW = (bodyRight - bodyLeft).coerceAtLeast(60f * d)
        val bodyH = (bodyBottom - bodyTop).coerceAtLeast(48f * d)
        val aspect = bodyW / bodyH

        when (metrics.size) {
            1 -> {
                val rect = RectF(bodyLeft, bodyTop, bodyRight, bodyBottom)
                if (aspect >= 1.4f) {
                    drawHorizontalMetricRow(canvas, rect, innerCorner, metrics[0], waveProgress, isMaterialYou, surface, d, scratch)
                } else {
                    drawCompactBentoCell(canvas, rect, innerCorner, metrics[0], waveProgress, isMaterialYou, surface, d, scratch)
                }
            }

            2 -> {
                if (aspect <= 0.85f) {
                    val rowH = (bodyH - tileGap) / 2f
                    for (i in 0..1) {
                        val top = bodyTop + (rowH + tileGap) * i
                        val rect = RectF(bodyLeft, top, bodyRight, top + rowH)
                        drawHorizontalMetricRow(canvas, rect, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                } else {
                    val colW = (bodyW - tileGap) / 2f
                    for (i in 0..1) {
                        val left = bodyLeft + (colW + tileGap) * i
                        val rect = RectF(left, bodyTop, left + colW, bodyBottom)
                        drawCompactBentoCell(canvas, rect, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                }
            }

            3 -> when {
                aspect >= 1.48f -> {
                    val colW = (bodyW - tileGap * 2f) / 3f
                    for (i in 0..2) {
                        val left = bodyLeft + (colW + tileGap) * i
                        val rect = RectF(left, bodyTop, left + colW, bodyBottom)
                        drawCompactBentoCell(canvas, rect, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                }

                aspect <= 0.74f -> {
                    val rowH = (bodyH - tileGap * 2f) / 3f
                    for (i in 0..2) {
                        val top = bodyTop + (rowH + tileGap) * i
                        val rect = RectF(bodyLeft, top, bodyRight, top + rowH)
                        drawHorizontalMetricRow(canvas, rect, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                }

                else -> {
                    // 2 top bento cards + 1 full-width horizontal dock row on bottom
                    val topRowH = (bodyH - tileGap) * 0.56f
                    val colW = (bodyW - tileGap) / 2f
                    for (i in 0..1) {
                        val left = bodyLeft + (colW + tileGap) * i
                        val rect = RectF(left, bodyTop, left + colW, bodyTop + topRowH)
                        drawCompactBentoCell(canvas, rect, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                    val dockRect = RectF(bodyLeft, bodyTop + topRowH + tileGap, bodyRight, bodyBottom)
                    drawHorizontalMetricRow(canvas, dockRect, innerCorner, metrics[2], waveProgress, isMaterialYou, surface, d, scratch)
                }
            }

            else -> when {
                aspect >= 1.50f -> {
                    val colW = (bodyW - tileGap * 3f) / 4f
                    for (i in 0..3) {
                        val left = bodyLeft + (colW + tileGap) * i
                        val tile = RectF(left, bodyTop, left + colW, bodyBottom)
                        drawCompactBentoCell(canvas, tile, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                }

                aspect <= 0.72f -> {
                    val rowH = (bodyH - tileGap * 3f) / 4f
                    for (i in 0..3) {
                        val top = bodyTop + (rowH + tileGap) * i
                        val rowRect = RectF(bodyLeft, top, bodyRight, top + rowH)
                        drawHorizontalMetricRow(canvas, rowRect, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                }

                else -> {
                    val colW = (bodyW - tileGap) / 2f
                    val rowH = (bodyH - tileGap) / 2f
                    for (i in 0..3) {
                        val col = i % 2
                        val row = i / 2
                        val left = bodyLeft + (colW + tileGap) * col
                        val top = bodyTop + (rowH + tileGap) * row
                        val tile = RectF(left, top, left + colW, top + rowH)
                        drawCompactBentoCell(canvas, tile, innerCorner, metrics[i], waveProgress, isMaterialYou, surface, d, scratch)
                    }
                }
            }
        }

        if (haloProgress < 1f) {
            val haloAlpha = ((1f - haloProgress) * 145).roundToInt().coerceIn(0, 255)
            val inset = (1f - haloProgress) * 2.5f * d
            val pulseRect = scratch.rectB.apply {
                set(cardRect.left + inset, cardRect.top + inset, cardRect.right - inset, cardRect.bottom - inset)
            }
            scratch.strokePaint.pathEffect = null
            scratch.strokePaint.strokeWidth = 1.8f * d
            scratch.strokePaint.color = ColorUtils.setAlphaComponent(metrics[0].accent, haloAlpha)
            canvas.drawRoundRect(
                pulseRect,
                (outerCorner - inset * 0.5f).coerceAtLeast(4f * d),
                (outerCorner - inset * 0.5f).coerceAtLeast(4f * d),
                scratch.strokePaint,
            )
        }

        val outRect = RectF(cardRect)
        canvas.restore()
        return outRect
    }

    /**
     * Draws a strictly vertical-bounds-checked Bento cell for 2x2 or 4x2 grids.
     * Guarantees zero collisions between top icon+label, hero numeral, optional subtitle, and progress bar.
     */
    private fun drawCompactBentoCell(
        canvas: Canvas,
        tile: RectF,
        cornerRadius: Float,
        metric: InfoMetric,
        waveProgress: Float,
        isMaterialYou: Boolean,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        drawTileSurface(canvas, tile, cornerRadius, metric, isMaterialYou, surface, d, scratch)

        val pad = (min(tile.width(), tile.height()) * 0.105f).coerceIn(5f * d, 9.5f * d)
        val innerL = tile.left + pad
        val innerR = tile.right - pad
        val innerT = tile.top + pad
        val innerB = tile.bottom - pad
        val availW = (innerR - innerL).coerceAtLeast(16f * d)
        val totalH = (innerB - innerT).coerceAtLeast(18f * d)

        val p = scratch.textPaint
        p.textAlign = Paint.Align.LEFT
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)

        // 1. Top row: Micro icon + metric title
        val topH = (totalH * 0.24f).coerceIn(8.5f * d, 13.5f * d)
        val iconSz = (topH * 0.92f).coerceIn(7.5f * d, 12.5f * d)
        val topCy = innerT + topH / 2f
        val iconColor = if (isMaterialYou) metric.cardFg else metric.accent
        WidgetCanvasUtils.drawVectorIcon(
            canvas,
            metric.icon,
            innerL + iconSz / 2f,
            topCy,
            iconSz,
            iconColor,
            scratch = scratch,
        )

        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        p.color = if (isMaterialYou) metric.cardFg else metric.cardSub
        val labelX = innerL + iconSz + 3.5f * d
        val labelMaxW = (innerR - labelX).coerceAtLeast(0f)
        if (labelMaxW >= 10f * d) {
            p.textSize = WidgetCanvasUtils.computeFitTextSize(
                metric.title,
                p,
                labelMaxW,
                (topH * 0.78f).coerceIn(7.2f * d, 10.5f * d),
                6.2f * d,
            )
            val lFm = p.fontMetrics
            canvas.drawText(
                WidgetCanvasUtils.fitTextWithEllipsis(metric.title, p, labelMaxW),
                labelX,
                topCy - (lFm.ascent + lFm.descent) / 2f,
                p,
            )
        }

        // 2. Bottom anchor: Progress bar
        val barH = (totalH * 0.105f).coerceIn(3.0f * d, 4.8f * d)
        val barTop = innerB - barH
        drawProgressIndicator(
            canvas = canvas,
            left = innerL,
            top = barTop,
            right = innerR,
            height = barH,
            fraction = metric.fraction * waveProgress.coerceIn(0.08f, 1.05f),
            isMaterialYou = isMaterialYou,
            activeColor = if (isMaterialYou) metric.cardFg else metric.accent,
            trackColor = metric.trackBg,
            d = d,
            scratch = scratch,
        )

        // 3. Remaining middle vertical band strictly measured via FontMetrics
        val midTop = innerT + topH + 2f * d
        val midBottom = barTop - 2.5f * d
        val midH = (midBottom - midTop).coerceAtLeast(8f * d)
        val subGap = 1.5f * d

        val canShowSub = metric.sub.isNotEmpty() && midH >= 24f * d && availW >= 36f * d
        var subLineH = 0f
        var subSize = 0f
        if (canShowSub) {
            p.typeface = WidgetCanvasUtils.SANS_REGULAR
            subSize = WidgetCanvasUtils.computeFitTextSize(
                metric.sub,
                p,
                availW,
                (midH * 0.28f).coerceIn(6.8f * d, 10.2f * d),
                6.2f * d,
            )
            p.textSize = subSize
            val sFm = p.fontMetrics
            subLineH = sFm.descent - sFm.ascent
        }

        val showSub = canShowSub && (midH - subLineH - subGap) >= 12f * d
        val heroBandH = if (showSub) {
            (midH - subLineH - subGap).coerceAtLeast(9f * d)
        } else {
            midH
        }

        // Fit hero numeral BOTH horizontally (availW) and vertically (heroBandH via actual FontMetrics)
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        p.color = metric.cardFg
        p.textAlign = Paint.Align.LEFT
        var heroSize = WidgetCanvasUtils.computeFitTextSize(
            metric.value,
            p,
            availW,
            (heroBandH * 0.84f).coerceIn(8.5f * d, 24f * d),
            7.2f * d,
        )
        p.textSize = heroSize
        var hFm = p.fontMetrics
        while (heroSize > 7.2f * d && (hFm.descent - hFm.ascent) > heroBandH + 1f * d) {
            heroSize = (heroSize - 0.6f * d).coerceAtLeast(7.2f * d)
            p.textSize = heroSize
            hFm = p.fontMetrics
        }
        val heroLineH = hFm.descent - hFm.ascent

        if (showSub) {
            p.typeface = WidgetCanvasUtils.SANS_REGULAR
            p.color = metric.cardSub
            p.textSize = subSize
            val sFm = p.fontMetrics
            val stackH = heroLineH + subGap + subLineH
            val stackTop = (midTop + (midH - stackH) / 2f).coerceAtLeast(midTop)
            canvas.drawText(
                WidgetCanvasUtils.fitTextWithEllipsis(metric.sub, p, availW),
                innerL,
                stackTop + heroLineH + subGap - sFm.ascent,
                p,
            )
            p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
            p.color = metric.cardFg
            p.textSize = heroSize
            canvas.drawText(
                WidgetCanvasUtils.fitTextWithEllipsis(metric.value, p, availW),
                innerL,
                stackTop - hFm.ascent,
                p,
            )
        } else {
            val heroBaseline = (midTop + midH / 2f) - (hFm.ascent + hFm.descent) / 2f
            canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(metric.value, p, availW), innerL, heroBaseline, p)
        }
    }

    /**
     * Full-width horizontal Bento row for tall aspect ratios (2x3, 2x4).
     */
    private fun drawHorizontalMetricRow(
        canvas: Canvas,
        row: RectF,
        cornerRadius: Float,
        metric: InfoMetric,
        waveProgress: Float,
        isMaterialYou: Boolean,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        drawTileSurface(canvas, row, cornerRadius, metric, isMaterialYou, surface, d, scratch)

        val pad = (row.height() * 0.16f).coerceIn(6f * d, 11f * d)
        val rowH = row.height()
        val cy = row.centerY()

        // Left icon container (scalloped on Pure Material You)
        val badgeR = ((rowH - pad * 2f) * 0.44f).coerceIn(10f * d, 18f * d)
        val badgeCx = row.left + pad + badgeR
        if (isMaterialYou) {
            WidgetCanvasUtils.drawExpressiveScallop(
                canvas = canvas,
                cx = badgeCx,
                cy = cy,
                baseRadius = badgeR,
                fillColor = metric.accent,
                lobes = 8,
                amplitudeRatio = 0.08f,
                scratch = scratch,
            )
            WidgetCanvasUtils.drawVectorIcon(
                canvas,
                metric.icon,
                badgeCx,
                cy,
                badgeR * 1.10f,
                surface.palette?.onPrimary ?: Color.WHITE,
                scratch = scratch,
            )
        } else {
            scratch.fillPaint.shader = null
            scratch.fillPaint.color = ColorUtils.setAlphaComponent(metric.accent, if (surface.isDark) 42 else 28)
            canvas.drawCircle(badgeCx, cy, badgeR, scratch.fillPaint)
            WidgetCanvasUtils.drawVectorIcon(canvas, metric.icon, badgeCx, cy, badgeR * 1.15f, metric.accent, scratch = scratch)
        }

        val barH = (rowH * 0.09f).coerceIn(2.8f * d, 4.5f * d)
        val barTop = row.bottom - pad - barH
        val midL = badgeCx + badgeR + 7f * d
        val valX = row.right - pad
        val availRowTextW = (valX - midL).coerceAtLeast(16f * d)
        val textMidY = (row.top + pad + barTop - 2.5f * d) / 2f

        // Right primary numeral (fit inside max 46% of remaining width so it never collides with title)
        val p = scratch.textPaint
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        p.color = metric.cardFg
        p.textAlign = Paint.Align.RIGHT
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
        p.textSize = WidgetCanvasUtils.computeFitTextSize(
            metric.value,
            p,
            availRowTextW * 0.48f,
            (rowH * 0.34f).coerceIn(9.5f * d, 18f * d),
            7.5f * d,
        )
        val fittedVal = WidgetCanvasUtils.fitTextWithEllipsis(metric.value, p, availRowTextW * 0.52f)
        val vFm = p.fontMetrics
        canvas.drawText(fittedVal, valX, textMidY - (vFm.ascent + vFm.descent) / 2f, p)
        val valW = p.measureText(fittedVal)

        drawProgressIndicator(
            canvas = canvas,
            left = midL,
            top = barTop,
            right = row.right - pad,
            height = barH,
            fraction = metric.fraction * waveProgress.coerceIn(0.08f, 1.05f),
            isMaterialYou = isMaterialYou,
            activeColor = if (isMaterialYou) metric.cardFg else metric.accent,
            trackColor = metric.trackBg,
            d = d,
            scratch = scratch,
        )

        val midMaxW = (valX - valW - 6f * d - midL).coerceAtLeast(0f)
        if (midMaxW >= 14f * d) {
            val lineTopText = if (metric.sub.isNotEmpty() && midMaxW >= 54f * d) {
                "${metric.title} • ${metric.sub}"
            } else {
                metric.title
            }
            p.textAlign = Paint.Align.LEFT
            p.color = metric.cardFg
            p.textSize = WidgetCanvasUtils.computeFitTextSize(
                lineTopText,
                p,
                midMaxW,
                (rowH * 0.25f).coerceIn(8f * d, 12.5f * d),
                6.8f * d,
            )
            val lFm = p.fontMetrics
            canvas.drawText(
                WidgetCanvasUtils.fitTextWithEllipsis(lineTopText, p, midMaxW),
                midL,
                textMidY - (lFm.ascent + lFm.descent) / 2f,
                p,
            )
        }
    }

    private fun drawOuterSurface(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        isMaterialYou: Boolean,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        if (!isMaterialYou || surface.isTranslucent) {
            WidgetCanvasUtils.drawRoundedSurface(canvas, rect, cornerRadius, surface, d, scratch)
            return
        }
        scratch.fillPaint.shader = null
        scratch.fillPaint.color = surface.palette!!.surfaceContainer
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.fillPaint)

        scratch.strokePaint.pathEffect = null
        scratch.strokePaint.strokeWidth = 1f * d
        scratch.strokePaint.color = ColorUtils.setAlphaComponent(
            surface.palette.outline,
            if (surface.isDark) 58 else 68,
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, scratch.strokePaint)
    }

    private fun drawTileSurface(
        canvas: Canvas,
        tile: RectF,
        cornerRadius: Float,
        metric: InfoMetric,
        isMaterialYou: Boolean,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        if (surface.isLiquidGlass) {
            WidgetCanvasUtils.drawInnerGlassPill(canvas, tile, cornerRadius, metric.cardBg, surface, d, scratch)
            return
        }
        scratch.fillPaint.shader = null
        scratch.fillPaint.color = metric.cardBg
        canvas.drawRoundRect(tile, cornerRadius, cornerRadius, scratch.fillPaint)

        if (!isMaterialYou) {
            scratch.strokePaint.pathEffect = null
            scratch.strokePaint.strokeWidth = 0.85f * d
            scratch.strokePaint.color = ColorUtils.setAlphaComponent(surface.outline, 100)
            canvas.drawRoundRect(tile, cornerRadius, cornerRadius, scratch.strokePaint)
        }
    }

    private fun drawProgressIndicator(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        height: Float,
        fraction: Float,
        isMaterialYou: Boolean,
        activeColor: Int,
        trackColor: Int,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        if (isMaterialYou) {
            WidgetCanvasUtils.drawM3TrackProgressBar(
                canvas = canvas,
                left = left,
                top = top,
                right = right,
                height = height,
                fraction = fraction,
                activeColor = activeColor,
                trackColor = trackColor,
                density = d,
                scratch = scratch,
            )
        } else {
            val rect = scratch.rectB.apply { set(left, top, right, top + height) }
            scratch.fillPaint.shader = null
            scratch.fillPaint.color = trackColor
            canvas.drawRoundRect(rect, height / 2f, height / 2f, scratch.fillPaint)

            val w = (right - left) * fraction.coerceIn(0.06f, 1f)
            rect.right = left + w.coerceAtLeast(height)
            scratch.fillPaint.color = activeColor
            canvas.drawRoundRect(rect, height / 2f, height / 2f, scratch.fillPaint)
        }
    }

    private fun drawMiniProgressArc(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        fraction: Float,
        strokeW: Float,
        activeColor: Int,
        trackColor: Int,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        val rect = scratch.rectB.apply {
            set(cx - radius + strokeW / 2f, cy - radius + strokeW / 2f, cx + radius - strokeW / 2f, cy + radius - strokeW / 2f)
        }
        val s = scratch.strokePaint
        s.pathEffect = null
        s.strokeWidth = strokeW
        s.strokeCap = Paint.Cap.ROUND
        s.color = trackColor
        canvas.drawArc(rect, -90f, 360f, false, s)
        s.color = activeColor
        canvas.drawArc(rect, -90f, 360f * fraction.coerceIn(0f, 1f), false, s)
    }

    private fun drawStackedLines(
        canvas: Canvas,
        x: Float,
        cy: Float,
        maxW: Float,
        topText: String,
        subText: String,
        topSize: Float,
        subSize: Float,
        topColor: Int,
        subColor: Int,
        topPaint: Paint,
        subPaint: Paint,
        d: Float,
        maxH: Float = Float.MAX_VALUE,
    ) {
        topPaint.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        topPaint.textAlign = Paint.Align.LEFT
        topPaint.color = topColor
        var tSz = WidgetCanvasUtils.computeFitTextSize(topText, topPaint, maxW, topSize, topSize * 0.68f)
        var sSz = WidgetCanvasUtils.computeFitTextSize(subText, subPaint, maxW, subSize, subSize * 0.70f)
        topPaint.textSize = tSz
        subPaint.textSize = sSz
        var tFm = topPaint.fontMetrics
        var sFm = subPaint.fontMetrics
        val gap = 1f * d
        val total = (tFm.descent - tFm.ascent) + (sFm.descent - sFm.ascent) + gap
        if (total > maxH && total > 0f) {
            val scale = (maxH / total).coerceIn(0.65f, 1f)
            tSz *= scale
            sSz *= scale
            topPaint.textSize = tSz
            subPaint.textSize = sSz
            tFm = topPaint.fontMetrics
            sFm = subPaint.fontMetrics
        }
        val tH = tFm.descent - tFm.ascent
        val sH = sFm.descent - sFm.ascent
        val topY = cy - (tH + sH + gap) / 2f
        canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(topText, topPaint, maxW), x, topY - tFm.ascent, topPaint)
        canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(subText, subPaint, maxW), x, topY + tH + gap - sFm.ascent, subPaint)
    }

    private fun buildMetrics(
        context: Context,
        snap: VitalsController.VitalsSnapshot,
        fahrenheit: Boolean,
        showPower: Boolean,
        themeStyle: WidgetThemeStyle,
        surface: WidgetCanvasUtils.SurfaceColors,
    ): List<InfoMetric> {
        val pal = if (surface.isTranslucent) null else surface.palette
        val isMono = themeStyle == WidgetThemeStyle.MONOCHROME
        val monoInk = if (surface.isTranslucent) surface.primaryText else if (surface.isDark) Color.rgb(242, 243, 246) else Color.rgb(24, 25, 29)
        val defaultBg = surface.surfaceVariant
        val defaultTrack = ColorUtils.setAlphaComponent(surface.outline, if (surface.isTranslucent) 95 else 85)

        val tempStr = VitalsController.formatTemp(snap.batteryTempC, fahrenheit)
        val battSub = if (showPower && snap.batteryWatts != null && snap.currentMa != null) {
            if (snap.isCharging) {
                String.format(Locale.US, "+%.0fW • %s", snap.batteryWatts, tempStr)
            } else {
                "${snap.currentMa}mA • $tempStr"
            }
        } else {
            tempStr
        }
        val battAccent = when {
            pal != null -> pal.primary
            isMono -> monoInk
            snap.batteryPct <= 20 -> Color.rgb(215, 25, 33)
            snap.isCharging -> Color.rgb(46, 178, 108)
            else -> Color.rgb(52, 138, 242)
        }

        val cpuTitle = if (snap.cpuMaxMhz > 0) "CPU" else "Thermal"
        val cpuValue = if (snap.cpuMaxMhz > 0) {
            String.format(Locale.US, "%.1fGHz", snap.cpuMaxMhz / 1000f)
        } else {
            VitalsController.formatTemp(snap.socTempC ?: snap.batteryTempC, fahrenheit)
        }
        val cpuSub = if (snap.cpuMaxMhz > 0) {
            snap.socTempC?.let { VitalsController.formatTemp(it, fahrenheit) } ?: snap.thermalLabel
        } else {
            snap.thermalLabel
        }
        val cpuFrac = if (snap.cpuMaxMhz > 0) {
            (snap.cpuMaxMhz / 3200f).coerceIn(0.15f, 1f)
        } else {
            ((snap.batteryTempC - 20f) / 30f).coerceIn(0.18f, 0.95f)
        }
        val cpuAccent = when {
            pal != null -> pal.secondary
            isMono -> monoInk
            (snap.socTempC ?: snap.batteryTempC) >= 42f -> Color.rgb(235, 146, 32)
            else -> Color.rgb(124, 92, 230)
        }

        val ramAccent = when {
            pal != null -> pal.tertiary
            isMono -> monoInk
            else -> Color.rgb(46, 158, 91)
        }
        val diskAccent = when {
            pal != null -> pal.primary
            isMono -> monoInk
            else -> Color.rgb(56, 162, 206)
        }

        val batteryMetric = InfoMetric(
            title = if (snap.isCharging) "Charging" else "Battery",
            value = "${snap.batteryPct}%",
            sub = battSub,
            fraction = snap.batteryPct / 100f,
            icon = WidgetCanvasUtils.PATH_BOLT,
            accent = battAccent,
            cardBg = pal?.primaryContainer ?: defaultBg,
            cardFg = pal?.onPrimaryContainer ?: surface.primaryText,
            cardSub = if (pal != null) ColorUtils.setAlphaComponent(pal.onPrimaryContainer, 200) else surface.secondaryText,
            trackBg = if (pal != null) ColorUtils.setAlphaComponent(pal.onPrimaryContainer, 45) else defaultTrack,
        )

        val list = ArrayList<InfoMetric>(4)
        if (WidgetPrefs.isVitalsShowBattery(context)) {
            list.add(batteryMetric)
        }
        if (WidgetPrefs.isVitalsShowCpu(context)) {
            list.add(
                InfoMetric(
                    title = cpuTitle,
                    value = cpuValue,
                    sub = cpuSub,
                    fraction = cpuFrac,
                    icon = if (snap.cpuMaxMhz > 0) WidgetCanvasUtils.PATH_CPU_CHIP else WidgetCanvasUtils.PATH_THERMOSTAT,
                    accent = cpuAccent,
                    cardBg = pal?.secondaryContainer ?: defaultBg,
                    cardFg = pal?.onSecondaryContainer ?: surface.primaryText,
                    cardSub = if (pal != null) ColorUtils.setAlphaComponent(pal.onSecondaryContainer, 200) else surface.secondaryText,
                    trackBg = if (pal != null) ColorUtils.setAlphaComponent(pal.onSecondaryContainer, 45) else defaultTrack,
                ),
            )
        }
        if (WidgetPrefs.isVitalsShowRam(context)) {
            list.add(
                InfoMetric(
                    title = "Memory",
                    value = "${snap.ramUsedPct}%",
                    sub = "${formatGb(snap.ramFreeBytes)} free",
                    fraction = snap.ramUsedPct / 100f,
                    icon = WidgetCanvasUtils.PATH_CPU_CHIP,
                    accent = ramAccent,
                    cardBg = pal?.tertiaryContainer ?: defaultBg,
                    cardFg = pal?.onTertiaryContainer ?: surface.primaryText,
                    cardSub = if (pal != null) ColorUtils.setAlphaComponent(pal.onTertiaryContainer, 200) else surface.secondaryText,
                    trackBg = if (pal != null) ColorUtils.setAlphaComponent(pal.onTertiaryContainer, 45) else defaultTrack,
                ),
            )
        }
        if (WidgetPrefs.isVitalsShowStorage(context)) {
            list.add(
                InfoMetric(
                    title = "Storage",
                    value = formatGb(snap.storageFreeBytes),
                    sub = "${snap.storageUsedPct}% used",
                    fraction = snap.storageUsedPct / 100f,
                    icon = WidgetCanvasUtils.PATH_STORAGE,
                    accent = diskAccent,
                    cardBg = defaultBg,
                    cardFg = surface.primaryText,
                    cardSub = surface.secondaryText,
                    trackBg = defaultTrack,
                ),
            )
        }
        if (list.isEmpty()) {
            list.add(batteryMetric)
        }
        return list
    }

    private fun formatGb(bytes: Long): String {
        val gb = bytes / (1024f * 1024f * 1024f)
        return if (gb >= 10f) {
            String.format(Locale.US, "%.0f GB", gb)
        } else {
            String.format(Locale.US, "%.1f GB", gb)
        }
    }
}
