package com.widgetshub.app.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Shared sizing & density helper for Canvas-rendered RemoteViews bitmaps. */
object WidgetSizeUtils {

    data class CanvasBounds(
        val widthPx: Int,
        val heightPx: Int,
        val density: Float,
        val scaleDown: Float,
    )

    fun resolveBoxDp(
        context: Context,
        options: Bundle?,
        defaultWidthDp: Float,
        defaultHeightDp: Float,
    ): Pair<Float, Float> {
        val isLandscape = context.resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val maxW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
        val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
        val maxH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0

        val wDp = (if (isLandscape && maxW > 0) maxW else minW).takeIf { it > 0 }?.toFloat()
            ?: defaultWidthDp
        val hDp = (if (isLandscape && minH > 0) minH else maxH).takeIf { it > 0 }?.toFloat()
            ?: defaultHeightDp
        return wDp to hDp
    }

    /**
     * Computes scaled bitmap bounds bounded by both [maxDimPx] and [maxPixels].
     * Keeping total pixels capped prevents oversized Binder/Ashmem allocations on 1:1
     * Square and Circle widgets while maintaining sharp edges on wide pills.
     */
    fun computeCanvasBounds(
        context: Context,
        boxWidthDp: Float,
        boxHeightDp: Float,
        minWidthDp: Float = 110f,
        minHeightDp: Float = 44f,
        maxDimPx: Int = 960,
        maxPixels: Int = if (maxDimPx <= 800) 175_000 else 360_000,
    ): CanvasBounds {
        val rawDensity = context.resources.displayMetrics.density.coerceIn(1f, 4f)
        val safeW = (boxWidthDp.coerceAtLeast(minWidthDp) * rawDensity).roundToInt().coerceAtLeast(64)
        val safeH = (boxHeightDp.coerceAtLeast(minHeightDp) * rawDensity).roundToInt().coerceAtLeast(32)
        val dimScale = min(1f, min(maxDimPx.toFloat() / safeW, maxDimPx.toFloat() / safeH))
        val totalPixels = safeW.toLong() * safeH.toLong()
        val areaScale = if (totalPixels > maxPixels && maxPixels > 0) {
            sqrt(maxPixels.toFloat() / totalPixels.toFloat())
        } else {
            1f
        }
        val scaleDown = min(dimScale, areaScale)
        val bmpW = (safeW * scaleDown).roundToInt().coerceAtLeast(64)
        val bmpH = (safeH * scaleDown).roundToInt().coerceAtLeast(32)
        return CanvasBounds(
            widthPx = bmpW,
            heightPx = bmpH,
            density = rawDensity * scaleDown,
            scaleDown = scaleDown,
        )
    }
}
