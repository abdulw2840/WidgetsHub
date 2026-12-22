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
import kotlin.math.roundToInt

/**
 * Renders the 2x1 Weather Pill widget onto an ARGB_8888 Bitmap matching Lawnchair experimental's
 * WeatherPillView across Color, Monochrome, and Material You variants with refresh motion.
 */
object WeatherPillRenderer {

    data class RenderedWeather(
        val bitmap: Bitmap,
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
        isRefreshing: Boolean = false,
        animT: Float = 1f,
        refreshSweep: Float = 0f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
    ): Bitmap = renderWithBounds(
        context = context,
        themeStyle = themeStyle,
        widgetId = widgetId,
        boxWidthDp = boxWidthDp,
        boxHeightDp = boxHeightDp,
        isRefreshing = isRefreshing,
        animT = animT,
        refreshSweep = refreshSweep,
        pressScale = pressScale,
        maxDimPx = maxDimPx,
    ).bitmap

    fun renderWithBounds(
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
    ): RenderedWeather {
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

        val spinnerReserve = if (isRefreshing) 12f * d else 0f
        val maxContentWidth = (pillRect.width() - innerPad * 2f - spinnerReserve)
            .coerceAtLeast(iconSize + iconTextGap + 20f * d)
        val textMaxWidth = (maxContentWidth - iconSize - iconTextGap).coerceAtLeast(20f * d)
        tempPaint.textSize = WidgetCanvasUtils.computeFitTextSize(
            tempText,
            tempPaint,
            textMaxWidth,
            pillH * 0.30f,
            pillH * 0.19f,
        )
        conditionPaint.textSize = WidgetCanvasUtils.computeFitTextSize(
            conditionText,
            conditionPaint,
            textMaxWidth,
            pillH * 0.21f,
            pillH * 0.15f,
        )
        val fittedTemp = WidgetCanvasUtils.fitTextWithEllipsis(tempText, tempPaint, textMaxWidth)
        val fittedCondition = WidgetCanvasUtils.fitTextWithEllipsis(conditionText, conditionPaint, textMaxWidth)
        val textBlockWidth = min(
            textMaxWidth,
            maxOf(tempPaint.measureText(fittedTemp), conditionPaint.measureText(fittedCondition)),
        )
        val contentWidth = iconSize + iconTextGap + textBlockWidth
        val contentLeft = (pillRect.centerX() - contentWidth / 2f - spinnerReserve * 0.35f)
            .coerceAtLeast(pillRect.left + innerPad * 0.8f)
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

        canvas.drawText(fittedTemp, textStart, textTop - tempFm.ascent, tempPaint)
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

        val invScale = 1f / bounds.scaleDown
        val out = RenderedWeather(
            bitmap = bitmap,
            padLeftPx = (pillRect.left * invScale).roundToInt().coerceAtLeast(0),
            padTopPx = (pillRect.top * invScale).roundToInt().coerceAtLeast(0),
            padRightPx = ((bounds.widthPx - pillRect.right) * invScale).roundToInt().coerceAtLeast(0),
            padBottomPx = ((bounds.heightPx - pillRect.bottom) * invScale).roundToInt().coerceAtLeast(0),
        )
        canvas.restore()
        return out
    }
}
