package com.widgetshub.app.widgets.ringer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetMaterialYouPalette
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders the Nothing OS / Material You 3-segment Ringer Mode pill widget onto an ARGB_8888
 * Bitmap matching Lawnchair experimental's RingerModePillView, including smooth thumb slides,
 * Nothing dot-matrix expanding pulse halo, and icon micro-animations.
 */
object RingerModePillRenderer {

    data class RenderedPill(
        val bitmap: Bitmap,
        val pillLeftPx: Int,
        val pillTopPx: Int,
        val pillRightPadPx: Int,
        val pillBottomPadPx: Int,
    )

    fun render(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        activeIndex: Int,
        boxWidthDp: Float,
        boxHeightDp: Float,
        thumbPos: Float = activeIndex.toFloat(),
        thumbScale: Float = 1f,
        iconAnimProgress: Float = 1f,
        maxDimPx: Int = 960,
    ): RenderedPill {
        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            maxDimPx = maxDimPx,
        )
        val bmpW = bounds.widthPx
        val bmpH = bounds.heightPx
        val d = bounds.density

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scratch = WidgetCanvasUtils.scratch()

        val pillRect = WidgetCanvasUtils.computePillRect(
            w = bmpW.toFloat(),
            h = bmpH.toFloat(),
            d = d,
            padH = 4f * d,
            padV = 4f * d,
            maxPillHDp = 56f,
            maxWidthRatio = 3.22f,
            minWidthRatio = 2.55f,
            outRect = scratch.rectA,
        )
        val pillHeight = pillRect.height()

        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val isDark = surface.isDark
        val palette = surface.palette

        WidgetCanvasUtils.drawRoundedSurface(canvas, pillRect, pillHeight / 2f, surface, d, scratch)

        val slotPadding = 4.5f * d
        val circleDiameter = (pillHeight - slotPadding * 2f).coerceAtLeast(16f * d)
        val circleRadius = circleDiameter / 2f
        val centersStart = pillRect.left + slotPadding + circleRadius
        val centersEnd = pillRect.right - slotPadding - circleRadius
        val step = (centersEnd - centersStart) / 2f
        val cy = pillRect.centerY()

        val slotFillPaint = scratch.fillPaint
        slotFillPaint.shader = null
        slotFillPaint.color = surface.surfaceVariant
        val slotRingPaint = scratch.strokePaint
        slotRingPaint.shader = null
        slotRingPaint.pathEffect = null
        slotRingPaint.strokeWidth = 1f * d
        slotRingPaint.color = when {
            surface.isLiquidGlass -> Color.argb(if (surface.textOnLight) 115 else 95, 255, 255, 255)
            surface.isTranslucent -> ColorUtils.setAlphaComponent(surface.outline, 130)
            palette != null -> ColorUtils.setAlphaComponent(palette.outline, 72)
            isDark -> Color.argb(36, 255, 255, 255)
            else -> Color.argb(24, 0, 0, 0)
        }

        for (i in 0..2) {
            val cx = centersStart + step * i
            canvas.drawCircle(cx, cy, circleRadius - 1f * d, slotFillPaint)
            canvas.drawCircle(cx, cy, circleRadius - 1f * d, slotRingPaint)
        }

        val clampedPos = thumbPos.coerceIn(0f, 2f)
        val thumbCx = centersStart + step * clampedPos
        val thumbAccent = interpolatedAccentColor(clampedPos, themeStyle, isDark, palette)
        val puckRadius = (circleRadius - 1f * d) * thumbScale
        val puckFillRaw = interpolatedPuckFillColor(clampedPos, themeStyle, isDark, palette)
        val puckFill = if (surface.isLiquidGlass) {
            ColorUtils.setAlphaComponent(puckFillRaw, 224)
        } else {
            puckFillRaw
        }

        slotFillPaint.color = puckFill
        canvas.drawCircle(thumbCx, cy, puckRadius, slotFillPaint)
        slotRingPaint.strokeWidth = if (surface.isLiquidGlass) 1.5f * d else 2.0f * d
        slotRingPaint.color = if (surface.isLiquidGlass) {
            ColorUtils.blendARGB(thumbAccent, Color.WHITE, 0.35f)
        } else {
            thumbAccent
        }
        canvas.drawCircle(thumbCx, cy, puckRadius, slotRingPaint)

        if (iconAnimProgress < 1f) {
            val haloAlpha = ((1f - iconAnimProgress) * 165).roundToInt().coerceIn(0, 255)
            val maxSafeR = kotlin.math.min(
                kotlin.math.min(cy - 1.5f * d, bmpH - cy - 1.5f * d),
                kotlin.math.min(thumbCx - 1.5f * d, bmpW - thumbCx - 1.5f * d),
            )
            val haloR = (puckRadius + iconAnimProgress * 2.8f * d).coerceAtMost(maxSafeR)
            WidgetCanvasUtils.drawDotHalo(
                canvas = canvas,
                cx = thumbCx,
                cy = cy,
                radius = haloR,
                accentColor = thumbAccent,
                alpha = haloAlpha,
                density = d,
                scratch = scratch,
            )
        }

        val inactiveColor = when {
            surface.isTranslucent -> surface.secondaryText
            palette != null -> ColorUtils.setAlphaComponent(palette.onSurfaceVariant, 210)
            isDark -> Color.argb(175, 204, 208, 216)
            else -> Color.argb(170, 74, 80, 90)
        }
        val activeGlyphColor = when {
            palette != null -> interpolatedActiveGlyphColor(clampedPos, palette)
            themeStyle == WidgetThemeStyle.MONOCHROME && isDark -> Color.rgb(20, 22, 26)
            else -> Color.WHITE
        }

        val glyphRadius = circleRadius * 0.45f
        val iconFillPaint = scratch.fillPaint
        val iconStrokePaint = scratch.strokePaint
        val glyphBounds = scratch.rectB
        val bellPath = scratch.path

        for (i in 0..2) {
            val cx = centersStart + step * i
            val closeness = (1f - abs(clampedPos - i)).coerceIn(0f, 1f)
            val tint = ColorUtils.blendARGB(inactiveColor, activeGlyphColor, closeness)
            val animT = if (i == activeIndex) iconAnimProgress else 1f
            when (i) {
                RingerModeController.INDEX_SILENT ->
                    drawSilentIcon(canvas, cx, cy, glyphRadius, tint, animT, d, iconFillPaint, iconStrokePaint, bellPath)
                RingerModeController.INDEX_VIBRATE ->
                    drawVibrateIcon(canvas, cx, cy, glyphRadius, tint, animT, d, iconFillPaint, iconStrokePaint, glyphBounds)
                else ->
                    drawSoundIcon(canvas, cx, cy, glyphRadius, tint, animT, d, iconFillPaint, bellPath)
            }
        }

        val invScale = 1f / bounds.scaleDown
        val rippleInset = slotPadding * 0.8f
        val leftPad = ((pillRect.left + rippleInset) * invScale).roundToInt().coerceAtLeast(0)
        val topPad = ((pillRect.top + rippleInset) * invScale).roundToInt().coerceAtLeast(0)
        val rightPad = ((bmpW - (pillRect.right - rippleInset)) * invScale).roundToInt().coerceAtLeast(0)
        val bottomPad = ((bmpH - (pillRect.bottom - rippleInset)) * invScale).roundToInt().coerceAtLeast(0)

        return RenderedPill(
            bitmap = bitmap,
            pillLeftPx = leftPad,
            pillTopPx = topPad,
            pillRightPadPx = rightPad,
            pillBottomPadPx = bottomPad,
        )
    }

    private fun accentColorForIndex(
        index: Int,
        themeStyle: WidgetThemeStyle,
        isDark: Boolean,
        palette: WidgetMaterialYouPalette?,
    ): Int {
        if (themeStyle == WidgetThemeStyle.MONOCHROME) {
            return if (isDark) Color.rgb(242, 243, 246) else Color.rgb(24, 25, 29)
        }
        if (palette != null) {
            return when (index) {
                RingerModeController.INDEX_SILENT -> palette.tertiary
                RingerModeController.INDEX_VIBRATE -> palette.secondary
                else -> palette.primary
            }
        }
        return when (index) {
            RingerModeController.INDEX_SILENT -> Color.rgb(215, 25, 33)
            RingerModeController.INDEX_VIBRATE -> Color.rgb(79, 86, 102)
            else -> Color.rgb(46, 158, 91)
        }
    }

    private fun interpolatedAccentColor(
        pos: Float,
        themeStyle: WidgetThemeStyle,
        isDark: Boolean,
        palette: WidgetMaterialYouPalette?,
    ): Int {
        if (themeStyle == WidgetThemeStyle.MONOCHROME) {
            return if (isDark) Color.rgb(242, 243, 246) else Color.rgb(24, 25, 29)
        }
        val clamped = pos.coerceIn(0f, 2f)
        return if (clamped <= 1f) {
            ColorUtils.blendARGB(
                accentColorForIndex(0, themeStyle, isDark, palette),
                accentColorForIndex(1, themeStyle, isDark, palette),
                clamped,
            )
        } else {
            ColorUtils.blendARGB(
                accentColorForIndex(1, themeStyle, isDark, palette),
                accentColorForIndex(2, themeStyle, isDark, palette),
                clamped - 1f,
            )
        }
    }

    private fun interpolatedPuckFillColor(
        pos: Float,
        themeStyle: WidgetThemeStyle,
        isDark: Boolean,
        palette: WidgetMaterialYouPalette?,
    ): Int {
        if (themeStyle == WidgetThemeStyle.MONOCHROME) {
            return if (isDark) Color.rgb(242, 243, 246) else Color.rgb(24, 25, 29)
        }
        if (palette != null) {
            return interpolatedAccentColor(pos, themeStyle, isDark, palette)
        }
        val silentFill = Color.rgb(215, 25, 33)
        val vibrateFill = if (isDark) Color.rgb(66, 70, 82) else Color.rgb(34, 37, 44)
        val soundFill = Color.rgb(46, 158, 91)
        val clamped = pos.coerceIn(0f, 2f)
        return if (clamped <= 1f) {
            ColorUtils.blendARGB(silentFill, vibrateFill, clamped)
        } else {
            ColorUtils.blendARGB(vibrateFill, soundFill, clamped - 1f)
        }
    }

    private fun interpolatedActiveGlyphColor(pos: Float, palette: WidgetMaterialYouPalette): Int {
        val clamped = pos.coerceIn(0f, 2f)
        return if (clamped <= 1f) {
            ColorUtils.blendARGB(palette.onTertiary, palette.onSecondary, clamped)
        } else {
            ColorUtils.blendARGB(palette.onSecondary, palette.onPrimary, clamped - 1f)
        }
    }

    private fun drawSilentIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        animT: Float,
        d: Float,
        fillPaint: Paint,
        strokePaint: Paint,
        bellPath: Path,
    ) {
        val rockAngle = if (animT < 1f) sin(animT * PI * 3.0).toFloat() * (1f - animT) * 10f else 0f
        canvas.save()
        canvas.rotate(rockAngle, cx, cy - r * 0.5f)
        drawBellSilhouette(canvas, cx, cy, r * 0.90f, color, d, fillPaint, bellPath)
        canvas.restore()

        val slashProgress = animT.coerceIn(0f, 1f)
        if (slashProgress > 0f) {
            strokePaint.pathEffect = null
            strokePaint.color = color
            strokePaint.strokeWidth = 2.0f * d
            val sx = cx - r * 0.78f
            val sy = cy - r * 0.78f
            canvas.drawLine(
                sx,
                sy,
                sx + r * 1.56f * slashProgress,
                sy + r * 1.56f * slashProgress,
                strokePaint,
            )
        }
    }

    private fun drawVibrateIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        animT: Float,
        d: Float,
        fillPaint: Paint,
        strokePaint: Paint,
        bounds: RectF,
    ) {
        val shakeDx = if (animT < 1f) sin(animT * PI * 6.0).toFloat() * (1f - animT) * 2.4f * d else 0f
        val phoneW = r * 0.72f
        val phoneH = r * 1.24f

        canvas.save()
        canvas.translate(shakeDx, 0f)
        bounds.set(cx - phoneW / 2f, cy - phoneH / 2f, cx + phoneW / 2f, cy + phoneH / 2f)
        strokePaint.pathEffect = null
        strokePaint.color = color
        strokePaint.strokeWidth = 1.85f * d
        canvas.drawRoundRect(bounds, 2.2f * d, 2.2f * d, strokePaint)

        fillPaint.color = color
        canvas.drawCircle(cx, cy + phoneH * 0.3f, 0.9f * d, fillPaint)
        canvas.restore()

        val waveExpand = if (animT < 1f) 1f + sin(animT * PI).toFloat() * 0.22f else 1f
        strokePaint.strokeWidth = 1.6f * d
        val leftX = cx - phoneW * 0.92f * waveExpand
        val rightX = cx + phoneW * 0.92f * waveExpand
        val waveH = phoneH * 0.34f
        canvas.drawLine(leftX, cy - waveH, leftX - 1.5f * d, cy, strokePaint)
        canvas.drawLine(leftX - 1.5f * d, cy, leftX, cy + waveH, strokePaint)
        canvas.drawLine(rightX, cy - waveH, rightX + 1.5f * d, cy, strokePaint)
        canvas.drawLine(rightX + 1.5f * d, cy, rightX, cy + waveH, strokePaint)
    }

    private fun drawSoundIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        animT: Float,
        d: Float,
        fillPaint: Paint,
        bellPath: Path,
    ) {
        val swingAngle = if (animT < 1f) sin(animT * PI * 4.0).toFloat() * (1f - animT) * 16f else 0f
        canvas.save()
        canvas.rotate(swingAngle, cx, cy - r * 0.55f)
        drawBellSilhouette(canvas, cx, cy, r * 0.96f, color, d, fillPaint, bellPath)
        canvas.restore()
    }

    private fun drawBellSilhouette(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        d: Float,
        fillPaint: Paint,
        bellPath: Path,
    ) {
        fillPaint.color = color
        bellPath.reset()
        bellPath.fillType = Path.FillType.WINDING
        bellPath.moveTo(cx - r * 0.58f, cy + r * 0.42f)
        bellPath.lineTo(cx - r * 0.46f, cy + r * 0.18f)
        bellPath.quadTo(cx - r * 0.46f, cy - r * 0.54f, cx, cy - r * 0.54f)
        bellPath.quadTo(cx + r * 0.46f, cy - r * 0.54f, cx + r * 0.46f, cy + r * 0.18f)
        bellPath.lineTo(cx + r * 0.58f, cy + r * 0.42f)
        bellPath.close()

        canvas.drawPath(bellPath, fillPaint)
        canvas.drawCircle(cx, cy - r * 0.66f, 1.3f * d, fillPaint)
        canvas.drawCircle(cx, cy + r * 0.62f, 1.7f * d, fillPaint)
    }
}
