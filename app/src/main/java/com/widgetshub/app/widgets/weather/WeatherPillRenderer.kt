package com.widgetshub.app.widgets.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import kotlin.math.min

/**
 * Renders the 2x1 Weather Pill widget onto an ARGB_8888 Bitmap matching Lawnchair experimental's
 * WeatherPillView across Color, Monochrome, and Material You variants with refresh motion.
 */
object WeatherPillRenderer {

    fun render(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        boxWidthDp: Float,
        boxHeightDp: Float,
        isRefreshing: Boolean = false,
        animT: Float = 1f,
        refreshSweep: Float = 0f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
    ): Bitmap {
        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            maxDimPx = maxDimPx,
        )
        val w = bounds.widthPx.toFloat()
        val h = bounds.heightPx.toFloat()
        val d = bounds.density

        val bitmap = Bitmap.createBitmap(bounds.widthPx, bounds.heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scratch = WidgetCanvasUtils.scratch()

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

        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val isDark = surface.isDark
        val palette = surface.palette

        canvas.save()
        canvas.scale(pressScale, pressScale, pillRect.centerX(), pillRect.centerY())

        WidgetCanvasUtils.drawRoundedSurface(canvas, pillRect, pillH / 2f, surface, d, scratch)

        val city = WidgetPrefs.getWeatherCity(context)
        val hasCity = city.isNotEmpty()
        val tempText = if (hasCity) WidgetPrefs.getCachedTemp(context).ifEmpty { "--°" } else "--°"
        val wmoCode = WidgetPrefs.getCachedCode(context)
        val isDay = WidgetPrefs.getCachedIsDay(context)
        val conditionText = when {
            isRefreshing -> context.getString(R.string.weather_widget_updating)
            !hasCity -> context.getString(R.string.weather_widget_tap_to_set)
            else -> WidgetPrefs.getCachedCondition(context)
                .ifBlank { WeatherFormatter.wmoToConditionLabel(wmoCode, isDay) }
        }

        val iconSize = pillH * 0.44f
        val innerPad = 14f * d
        val iconTextGap = 12f * d
        val cy = pillRect.centerY()

        val tempPaint = scratch.textPaint
        tempPaint.typeface = WidgetCanvasUtils.SANS_MEDIUM_BOLD
        tempPaint.textAlign = Paint.Align.LEFT
        tempPaint.textSize = pillH * 0.30f
        tempPaint.color = surface.primaryText
        WidgetCanvasUtils.applyReadableTextStyle(tempPaint, surface, d)

        val conditionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = WidgetCanvasUtils.SANS_REGULAR
            textAlign = Paint.Align.LEFT
            textSize = pillH * 0.21f
            color = surface.secondaryText
        }
        WidgetCanvasUtils.applyReadableTextStyle(conditionPaint, surface, d)

        val maxContentWidth = (pillRect.width() - innerPad * 2f)
            .coerceAtLeast(iconSize + iconTextGap + 24f * d)
        val textMaxWidth = (maxContentWidth - iconSize - iconTextGap).coerceAtLeast(24f * d)
        val fittedCondition = WidgetCanvasUtils.fitTextWithEllipsis(conditionText, conditionPaint, textMaxWidth)
        val textBlockWidth = min(
            textMaxWidth,
            maxOf(tempPaint.measureText(tempText), conditionPaint.measureText(fittedCondition)),
        )
        val contentWidth = iconSize + iconTextGap + textBlockWidth
        val contentLeft = pillRect.centerX() - contentWidth / 2f
        val iconCx = contentLeft + iconSize / 2f
        val textStart = contentLeft + iconSize + iconTextGap

        scratch.strokePaint.pathEffect = null
        scratch.fillPaint.shader = null
        WeatherCanvasRenderer.drawWeatherGlyph(
            canvas = canvas,
            cx = iconCx,
            cy = cy,
            r = iconSize * 0.48f,
            wmoCode = wmoCode,
            isDay = isDay,
            themeStyle = themeStyle,
            isDark = if (surface.isTranslucent) !surface.textOnLight else isDark,
            palette = palette,
            animT = animT,
            density = d,
            iconFillPaint = scratch.fillPaint,
            iconStrokePaint = scratch.strokePaint,
            arcRect = scratch.rectB,
            shapePath = scratch.path,
            forceLightOnDarkBg = surface.isTranslucent && !surface.textOnLight,
        )

        val tempFm = tempPaint.fontMetrics
        val condFm = conditionPaint.fontMetrics
        val tempH = tempFm.descent - tempFm.ascent
        val condH = condFm.descent - condFm.ascent
        val lineGap = 1f * d
        val totalTextH = tempH + condH + lineGap
        val textTop = cy - totalTextH / 2f

        canvas.drawText(tempText, textStart, textTop - tempFm.ascent, tempPaint)
        canvas.drawText(fittedCondition, textStart, textTop + tempH + lineGap - condFm.ascent, conditionPaint)

        if (isRefreshing) {
            val spinR = 4.5f * d
            val spinCx = pillRect.right - innerPad * 0.72f
            val spinCy = pillRect.top + pillH * 0.32f
            scratch.rectB.set(spinCx - spinR, spinCy - spinR, spinCx + spinR, spinCy + spinR)
            scratch.strokePaint.strokeWidth = 1.6f * d
            scratch.strokePaint.color =
                palette?.primary ?: if (isDark) Color.WHITE else Color.rgb(36, 98, 224)
            canvas.drawArc(scratch.rectB, refreshSweep, 240f, false, scratch.strokePaint)
        }

        canvas.restore()
        return bitmap
    }
}
