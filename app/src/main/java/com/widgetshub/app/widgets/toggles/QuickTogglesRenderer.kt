package com.widgetshub.app.widgets.toggles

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
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders the 3-slot Quick Toggles widget (Torch | Auto-Rotate | Caffeine) with Material-grade
 * vector icons, mathematically aligned screen-rotation phone+arrows, lock badge, animated steam/rays,
 * and adaptive 2x1 Pill / 2x2 Bento card across Color, Monochrome, and Material You styles.
 */
object QuickTogglesRenderer {

    data class RenderedToggles(
        val bitmap: Bitmap,
        val isSquareCard: Boolean,
        val padLeftPx: Int,
        val padTopPx: Int,
        val padRightPx: Int,
        val padBottomPx: Int,
    )

    fun render(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        state: QuickTogglesController.ToggleState,
        boxWidthDp: Float,
        boxHeightDp: Float,
        animSlot: Int = -1,
        animProgress: Float = 1f,
        slotScale: Float = 1f,
        iconEased: Float = 1f,
        maxDimPx: Int = 960,
    ): RenderedToggles {
        val isSquare = boxHeightDp >= 96f
        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            minWidthDp = 110f,
            minHeightDp = if (isSquare) 96f else 44f,
            maxDimPx = maxDimPx,
        )
        val bmpW = bounds.widthPx
        val bmpH = bounds.heightPx
        val d = bounds.density

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scratch = WidgetCanvasUtils.scratch()
        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val touchRect: RectF = if (isSquare) {
            renderSquareCard(
                context = context,
                canvas = canvas,
                w = bmpW.toFloat(),
                h = bmpH.toFloat(),
                d = d,
                state = state,
                themeStyle = themeStyle,
                surface = surface,
                animSlot = animSlot,
                animProgress = animProgress,
                slotScale = slotScale,
                iconEased = iconEased,
                scratch = scratch,
            )
        } else {
            renderPill(
                canvas = canvas,
                w = bmpW.toFloat(),
                h = bmpH.toFloat(),
                d = d,
                state = state,
                themeStyle = themeStyle,
                surface = surface,
                animSlot = animSlot,
                animProgress = animProgress,
                slotScale = slotScale,
                iconEased = iconEased,
                scratch = scratch,
            )
        }

        val invScale = 1f / bounds.scaleDown
        return RenderedToggles(
            bitmap = bitmap,
            isSquareCard = isSquare,
            padLeftPx = (touchRect.left * invScale).roundToInt().coerceAtLeast(0),
            padTopPx = (touchRect.top * invScale).roundToInt().coerceAtLeast(0),
            padRightPx = ((bmpW - touchRect.right) * invScale).roundToInt().coerceAtLeast(0),
            padBottomPx = ((bmpH - touchRect.bottom) * invScale).roundToInt().coerceAtLeast(0),
        )
    }

    private fun renderPill(
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        state: QuickTogglesController.ToggleState,
        themeStyle: WidgetThemeStyle,
        surface: WidgetCanvasUtils.SurfaceColors,
        animSlot: Int,
        animProgress: Float,
        slotScale: Float,
        iconEased: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ): RectF {
        val pillRect = WidgetCanvasUtils.computePillRect(
            w = w,
            h = h,
            d = d,
            padH = 4f * d,
            padV = 4f * d,
            maxPillHDp = 56f,
            maxWidthRatio = 3.22f,
            minWidthRatio = 2.55f,
            outRect = scratch.rectA,
        )
        val pillH = pillRect.height()

        WidgetCanvasUtils.drawRoundedSurface(canvas, pillRect, pillH / 2f, surface, d, scratch)

        val slotPadding = 4.5f * d
        val circleDiameter = (pillH - slotPadding * 2f).coerceAtLeast(16f * d)
        val circleRadius = circleDiameter / 2f
        val centersStart = pillRect.left + slotPadding + circleRadius
        val centersEnd = pillRect.right - slotPadding - circleRadius
        val step = (centersEnd - centersStart) / 2f
        val cy = pillRect.centerY()

        val states = booleanArrayOf(state.torchOn, state.autoRotateOn, state.caffeineOn)
        val inactiveIconColor = when {
            surface.isTranslucent -> surface.secondaryText
            surface.palette != null -> ColorUtils.setAlphaComponent(surface.palette.onSurfaceVariant, 215)
            surface.isDark -> Color.argb(185, 212, 216, 224)
            else -> Color.argb(178, 70, 76, 88)
        }

        for (i in 0..2) {
            val cx = centersStart + step * i
            val isOn = states[i]
            val animatingThis = i == animSlot && animProgress < 1f
            val scale = if (animatingThis) slotScale else 1f
            val r = (circleRadius - 1f * d) * scale
            val accent = slotAccent(i, themeStyle, surface)

            // Ambient warm glow inside container when toggle active
            if (isOn) {
                scratch.fillPaint.shader = RadialGradient(
                    cx,
                    cy,
                    r * 1.15f,
                    intArrayOf(
                        ColorUtils.setAlphaComponent(accent, if (surface.isDark) 65 else 42),
                        Color.TRANSPARENT,
                    ),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(cx, cy, r * 1.15f, scratch.fillPaint)
                scratch.fillPaint.shader = null
            }

            scratch.fillPaint.shader = null
            scratch.fillPaint.color = when {
                isOn && surface.isLiquidGlass -> ColorUtils.setAlphaComponent(accent, 222)
                isOn -> accent
                else -> surface.surfaceVariant
            }
            canvas.drawCircle(cx, cy, r, scratch.fillPaint)

            scratch.strokePaint.shader = null
            scratch.strokePaint.pathEffect = null
            scratch.strokePaint.strokeWidth = if (isOn) 1.8f * d else 1f * d
            scratch.strokePaint.color = when {
                isOn && surface.isLiquidGlass -> ColorUtils.blendARGB(accent, Color.WHITE, 0.35f)
                isOn -> accent
                surface.isLiquidGlass -> Color.argb(if (surface.textOnLight) 115 else 95, 255, 255, 255)
                else -> ColorUtils.setAlphaComponent(surface.outline, 130)
            }
            canvas.drawCircle(cx, cy, r, scratch.strokePaint)

            if (animatingThis) {
                val alpha = ((1f - animProgress) * 165).roundToInt().coerceIn(0, 255)
                val maxSafeR = min(min(cy - 1.5f * d, h - cy - 1.5f * d), min(cx - 1.5f * d, w - cx - 1.5f * d))
                WidgetCanvasUtils.drawDotHalo(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    radius = (r + animProgress * 2.8f * d).coerceAtMost(maxSafeR),
                    accentColor = accent,
                    alpha = alpha,
                    density = d,
                    scratch = scratch,
                )
            }

            val glyphColor = if (isOn) activeGlyphColor(themeStyle, surface) else inactiveIconColor
            val tRaw = if (i == animSlot) animProgress else 1f
            val tEased = if (i == animSlot) iconEased else 1f
            drawSlotGlyph(
                canvas = canvas,
                slot = i,
                cx = cx,
                cy = cy,
                sizePx = circleDiameter * 0.56f,
                color = glyphColor,
                isOn = isOn,
                animRaw = tRaw,
                animEased = tEased,
                d = d,
                scratch = scratch,
            )
        }

        val rippleInset = slotPadding * 0.8f
        return RectF(
            pillRect.left + rippleInset,
            pillRect.top + rippleInset,
            pillRect.right - rippleInset,
            pillRect.bottom - rippleInset,
        )
    }

    private fun renderSquareCard(
        context: Context,
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        state: QuickTogglesController.ToggleState,
        themeStyle: WidgetThemeStyle,
        surface: WidgetCanvasUtils.SurfaceColors,
        animSlot: Int,
        animProgress: Float,
        slotScale: Float,
        iconEased: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ): RectF {
        val pad = 7f * d
        val cardRect = RectF(pad, pad, w - pad, h - pad)
        val cw = cardRect.width()
        val ch = cardRect.height()

        WidgetCanvasUtils.drawRoundedSurface(canvas, cardRect, min(cw, ch) * 0.16f, surface, d, scratch)

        val innerPad = (min(cw, ch) * 0.072f).coerceIn(6f * d, 13f * d)
        val p = scratch.textPaint
        p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        p.textSize = (ch * 0.078f).coerceIn(8.5f * d, 12.5f * d)
        p.color = surface.secondaryText
        p.textAlign = Paint.Align.LEFT
        WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
        val hFm = p.fontMetrics
        val headerH = hFm.descent - hFm.ascent
        val headerGap = (ch * 0.042f).coerceIn(3f * d, 6.5f * d)
        canvas.drawText(
            WidgetCanvasUtils.fitTextWithEllipsis(
                context.getString(R.string.toggles_widget_label),
                p,
                (cw - innerPad * 2f).coerceAtLeast(32f * d),
            ),
            cardRect.left + innerPad,
            cardRect.top + innerPad - hFm.ascent,
            p,
        )

        val rowsTop = cardRect.top + innerPad + headerH + headerGap
        val rowsBottom = cardRect.bottom - innerPad
        val rowGap = (ch * 0.036f).coerceIn(2.8f * d, 5.5f * d)
        val rowH = ((rowsBottom - rowsTop - rowGap * 2f) / 3f).coerceAtLeast(13f * d)

        val states = booleanArrayOf(state.torchOn, state.autoRotateOn, state.caffeineOn)
        val titles = arrayOf("Flashlight", "Rotation", "Caffeine")
        val badges = arrayOf(
            if (state.torchOn) "ON" else "OFF",
            if (state.autoRotateOn) "Auto" else "Lock",
            if (state.caffeineOn) "30m" else "Off",
        )

        for (i in 0..2) {
            val top = rowsTop + (rowH + rowGap) * i
            val rowRect = RectF(cardRect.left + innerPad, top, cardRect.right - innerPad, top + rowH)
            val animatingThis = i == animSlot && animProgress < 1f
            val scale = if (animatingThis) slotScale else 1f
            val isOn = states[i]
            val accent = slotAccent(i, themeStyle, surface)

            canvas.save()
            canvas.scale(scale, scale, rowRect.centerX(), rowRect.centerY())

            val rowFill = when {
                isOn && surface.isLiquidGlass -> ColorUtils.setAlphaComponent(accent, 220)
                isOn -> accent
                else -> surface.surfaceVariant
            }
            if (surface.isLiquidGlass) {
                WidgetCanvasUtils.drawInnerGlassPill(canvas, rowRect, rowH / 2f, rowFill, surface, d, scratch)
            } else {
                scratch.fillPaint.shader = null
                scratch.fillPaint.color = rowFill
                canvas.drawRoundRect(rowRect, rowH / 2f, rowH / 2f, scratch.fillPaint)
                if (!isOn) {
                    scratch.strokePaint.pathEffect = null
                    scratch.strokePaint.strokeWidth = 0.85f * d
                    scratch.strokePaint.color = ColorUtils.setAlphaComponent(surface.outline, 105)
                    canvas.drawRoundRect(rowRect, rowH / 2f, rowH / 2f, scratch.strokePaint)
                }
            }

            val iconCx = rowRect.left + rowH * 0.54f
            val glyphColor = if (isOn) activeGlyphColor(themeStyle, surface) else surface.primaryText
            val tRaw = if (i == animSlot) animProgress else 1f
            val tEased = if (i == animSlot) iconEased else 1f
            drawSlotGlyph(
                canvas = canvas,
                slot = i,
                cx = iconCx,
                cy = rowRect.centerY(),
                sizePx = rowH * 0.56f,
                color = glyphColor,
                isOn = isOn,
                animRaw = tRaw,
                animEased = tEased,
                d = d,
                scratch = scratch,
            )

            // Right status chip ("ON" / "Auto" / "30m")
            val textX = rowRect.left + rowH * 0.96f
            val badgeX = rowRect.right - (rowH * 0.28f).coerceIn(6f * d, 10f * d)
            val rowAvailW = (badgeX - textX).coerceAtLeast(12f * d)
            p.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
            p.textSize = WidgetCanvasUtils.computeFitTextSize(
                badges[i],
                p,
                rowAvailW * 0.44f,
                (rowH * 0.30f).coerceIn(7f * d, 11f * d),
                6.5f * d,
            )
            p.textAlign = Paint.Align.RIGHT
            if (isOn) p.clearShadowLayer() else WidgetCanvasUtils.applyReadableTextStyle(p, surface, d)
            p.color = if (isOn) {
                ColorUtils.setAlphaComponent(activeGlyphColor(themeStyle, surface), 225)
            } else {
                surface.secondaryText
            }
            val showBadge = rowAvailW >= 34f * d
            val badgeW = if (showBadge) {
                val rFm = p.fontMetrics
                val fittedBadge = WidgetCanvasUtils.fitTextWithEllipsis(badges[i], p, rowAvailW * 0.44f)
                canvas.drawText(fittedBadge, badgeX, rowRect.centerY() - (rFm.ascent + rFm.descent) / 2f, p)
                p.measureText(fittedBadge)
            } else {
                0f
            }

            p.textAlign = Paint.Align.LEFT
            p.color = if (isOn) activeGlyphColor(themeStyle, surface) else surface.primaryText
            val maxW = if (showBadge) {
                (badgeX - badgeW - 5f * d - textX).coerceAtLeast(0f)
            } else {
                rowAvailW
            }
            if (maxW >= 10f * d) {
                p.textSize = WidgetCanvasUtils.computeFitTextSize(
                    titles[i],
                    p,
                    maxW,
                    (rowH * 0.36f).coerceIn(7.5f * d, 13f * d),
                    6.8f * d,
                )
                val lFm = p.fontMetrics
                canvas.drawText(
                    WidgetCanvasUtils.fitTextWithEllipsis(titles[i], p, maxW),
                    textX,
                    rowRect.centerY() - (lFm.ascent + lFm.descent) / 2f,
                    p,
                )
            }

            canvas.restore()
        }

        return RectF(cardRect.left + innerPad, rowsTop, cardRect.right - innerPad, rowsBottom)
    }

    private fun drawSlotGlyph(
        canvas: Canvas,
        slot: Int,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        isOn: Boolean,
        animRaw: Float,
        animEased: Float,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        when (slot) {
            QuickTogglesController.SLOT_TORCH ->
                drawTorchGlyph(canvas, cx, cy, sizePx, color, isOn, animRaw, animEased, d, scratch)
            QuickTogglesController.SLOT_ROTATE ->
                drawRotateGlyph(canvas, cx, cy, sizePx, color, isOn, animRaw, animEased, d, scratch)
            else ->
                drawCaffeineGlyph(canvas, cx, cy, sizePx, color, isOn, animRaw, d, scratch)
        }
    }

    private fun drawTorchGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        isOn: Boolean,
        animRaw: Float,
        animEased: Float,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        val tilt = if (animRaw < 1f) sin(animRaw * PI).toFloat() * -12f else 0f
        canvas.save()
        canvas.rotate(tilt, cx, cy + sizePx * 0.2f)

        WidgetCanvasUtils.drawVectorIcon(
            canvas = canvas,
            srcPath = WidgetCanvasUtils.PATH_TORCH_BODY,
            cx = cx,
            cy = cy + sizePx * 0.08f,
            sizePx = sizePx * 0.94f,
            color = color,
            scratch = scratch,
        )

        val beamProgress = (if (isOn) animEased else 1f - animEased).coerceIn(0f, 1f)
        if (beamProgress > 0.05f) {
            val stroke = scratch.strokePaint
            stroke.pathEffect = null
            stroke.strokeCap = Paint.Cap.ROUND
            stroke.strokeWidth = (sizePx * 0.085f).coerceIn(1.2f * d, 2.2f * d)
            stroke.color = ColorUtils.setAlphaComponent(
                color,
                (beamProgress.coerceIn(0f, 1f) * 240).roundToInt(),
            )
            val baseRayY = cy - sizePx * 0.27f
            val rayLen = sizePx * 0.16f * beamProgress.coerceIn(0f, 1f)
            // Center vertical + 2 diagonal outward beam rays from the crown
            canvas.drawLine(cx, baseRayY, cx, baseRayY - rayLen, stroke)
            canvas.drawLine(
                cx - sizePx * 0.16f,
                baseRayY + 0.8f * d,
                cx - sizePx * (0.16f + 0.13f * beamProgress.coerceIn(0f, 1f)),
                baseRayY - rayLen * 0.82f,
                stroke,
            )
            canvas.drawLine(
                cx + sizePx * 0.16f,
                baseRayY + 0.8f * d,
                cx + sizePx * (0.16f + 0.13f * beamProgress.coerceIn(0f, 1f)),
                baseRayY - rayLen * 0.82f,
                stroke,
            )
        }

        canvas.restore()
    }

    /**
     * Proper screen-rotation vs portrait-lock icon:
     * - Auto-Rotate ON: tilted rounded phone frame (-38 deg) with twin clockwise rotation arcs & tangent arrowheads.
     * - Auto-Rotate OFF: upright phone frame with crisp padlock cutout badge in the screen.
     */
    private fun drawRotateGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        isOn: Boolean,
        animRaw: Float,
        animEased: Float,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        val easedClamped = animEased.coerceIn(0f, 1f)
        val tiltDeg = if (isOn) {
            -38f * easedClamped
        } else {
            -38f * (1f - easedClamped)
        }

        // Draw rounded smartphone bezel (rotated smoothly)
        val phoneW = sizePx * 0.44f
        val phoneH = sizePx * 0.72f
        val corner = phoneW * 0.24f
        val stroke = scratch.strokePaint
        stroke.pathEffect = null
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeJoin = Paint.Join.ROUND
        stroke.strokeWidth = (sizePx * 0.088f).coerceIn(1.3f * d, 2.3f * d)
        stroke.color = color

        canvas.save()
        canvas.rotate(tiltDeg, cx, cy)
        val bezel = scratch.rectC.apply {
            set(cx - phoneW / 2f, cy - phoneH / 2f, cx + phoneW / 2f, cy + phoneH / 2f)
        }
        canvas.drawRoundRect(bezel, corner, corner, stroke)

        if (!isOn && animEased > 0.15f) {
            // Crisp closed padlock badge centered inside the upright phone bezel
            val lockScale = ((animEased - 0.15f) / 0.85f).coerceIn(0f, 1f)
            WidgetCanvasUtils.drawVectorIcon(
                canvas = canvas,
                srcPath = WidgetCanvasUtils.PATH_LOCK_CLOSED,
                cx = cx,
                cy = cy,
                sizePx = sizePx * 0.34f * (0.65f + 0.35f * lockScale),
                color = color,
                scratch = scratch,
            )
        } else {
            // Subtle bottom navigation bar inside screen when unlocked
            stroke.strokeWidth = (sizePx * 0.075f).coerceIn(1.0f * d, 1.8f * d)
            canvas.drawLine(
                cx - phoneW * 0.20f,
                cy + phoneH * 0.30f,
                cx + phoneW * 0.20f,
                cy + phoneH * 0.30f,
                stroke,
            )
        }
        canvas.restore()

        // Twin clockwise curved rotation arrows wrapping outside the tilted bezel
        val sweepProg = (if (isOn) easedClamped else 1f - easedClamped).coerceIn(0f, 1f)
        if (sweepProg > 0.05f) {
            val arcR = sizePx * 0.48f
            val sweep = 62f * sweepProg
            val arcStroke = (sizePx * 0.082f).coerceIn(1.2f * d, 2.0f * d)
            val arrowSz = (sizePx * 0.20f).coerceIn(2.6f * d, 4.6f * d)
            // Top-left curving clockwise toward top-right
            WidgetCanvasUtils.drawArcWithArrowhead(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = arcR,
                startDeg = 196f,
                sweepDeg = sweep,
                arrowSize = arrowSz,
                strokeWidth = arcStroke,
                color = color,
                scratch = scratch,
            )
            // Bottom-right curving clockwise toward bottom-left (180-deg symmetric)
            WidgetCanvasUtils.drawArcWithArrowhead(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = arcR,
                startDeg = 16f,
                sweepDeg = sweep,
                arrowSize = arrowSz,
                strokeWidth = arcStroke,
                color = color,
                scratch = scratch,
            )
        }
    }

    private fun drawCaffeineGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        isOn: Boolean,
        animRaw: Float,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        val bounceY = if (animRaw < 1f) -sin(animRaw * PI).toFloat() * sizePx * 0.08f else 0f

        WidgetCanvasUtils.drawVectorIcon(
            canvas = canvas,
            srcPath = WidgetCanvasUtils.PATH_CAFFEINE_CUP,
            cx = cx,
            cy = cy + sizePx * 0.06f + bounceY,
            sizePx = sizePx * 0.90f,
            color = color,
            scratch = scratch,
        )

        // Porcelain saucer line
        val stroke = scratch.strokePaint
        stroke.pathEffect = null
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeWidth = (sizePx * 0.082f).coerceIn(1.2f * d, 2.0f * d)
        stroke.color = color
        val saucerY = cy + sizePx * 0.37f + bounceY * 0.4f
        canvas.drawLine(cx - sizePx * 0.26f, saucerY, cx + sizePx * 0.20f, saucerY, stroke)

        // Two rising S-curve aromatic steam tendrils when active
        val steamVis = if (isOn) animRaw else (1f - animRaw)
        if (steamVis > 0.06f) {
            stroke.strokeWidth = (sizePx * 0.072f).coerceIn(1.0f * d, 1.7f * d)
            stroke.color = ColorUtils.setAlphaComponent(color, (steamVis * 235).roundToInt().coerceIn(0, 255))
            val path = scratch.path
            path.fillType = android.graphics.Path.FillType.WINDING
            val drift = sin(animRaw * PI * 3.0).toFloat() * sizePx * 0.04f
            for (idx in 0..1) {
                val sx = cx - sizePx * 0.16f + idx * sizePx * 0.22f
                val botY = cy - sizePx * 0.16f + bounceY
                val topY = botY - sizePx * 0.24f * steamVis.coerceIn(0.2f, 1f)
                val midY = (botY + topY) / 2f
                path.reset()
                path.moveTo(sx, botY)
                path.quadTo(sx - sizePx * 0.07f + drift, midY, sx + sizePx * 0.04f - drift, topY)
                canvas.drawPath(path, stroke)
            }
        }
    }

    private fun slotAccent(
        slot: Int,
        themeStyle: WidgetThemeStyle,
        surface: WidgetCanvasUtils.SurfaceColors,
    ): Int {
        if (themeStyle == WidgetThemeStyle.MONOCHROME) {
            return if (surface.isDark) Color.rgb(242, 243, 246) else Color.rgb(24, 25, 29)
        }
        surface.palette?.let { p ->
            return when (slot) {
                QuickTogglesController.SLOT_TORCH -> p.tertiary
                QuickTogglesController.SLOT_ROTATE -> p.secondary
                else -> p.primary
            }
        }
        return when (slot) {
            QuickTogglesController.SLOT_TORCH -> Color.rgb(242, 166, 36)
            QuickTogglesController.SLOT_ROTATE -> Color.rgb(46, 146, 232)
            else -> Color.rgb(46, 158, 91)
        }
    }

    private fun activeGlyphColor(
        themeStyle: WidgetThemeStyle,
        surface: WidgetCanvasUtils.SurfaceColors,
    ): Int = when {
        surface.palette != null -> surface.palette.onPrimary
        themeStyle == WidgetThemeStyle.MONOCHROME && surface.isDark -> Color.rgb(20, 22, 26)
        else -> Color.WHITE
    }
}
