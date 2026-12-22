package com.widgetshub.app.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import kotlin.math.abs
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

    /**
     * Resolves widget bounds for a specific launcher orientation without reading the
     * app process configuration (which can be landscape while a video/game is open).
     */
    fun resolveOrientationBoxDp(
        options: Bundle?,
        isLandscape: Boolean,
        defaultWidthDp: Float,
        defaultHeightDp: Float,
    ): Pair<Float, Float> {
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
     * Builds orientation-safe RemoteViews using exact OPTION_APPWIDGET_SIZES on API 31+
     * and portrait/landscape RemoteViews pairing on API 26-30. Prevents background updates
     * fired while a landscape app is foregrounded from shrinking portrait home screen widgets.
     */
    fun buildResponsiveRemoteViews(
        options: Bundle?,
        defaultWidthDp: Float,
        defaultHeightDp: Float,
        builder: (boxWidthDp: Float, boxHeightDp: Float) -> RemoteViews,
    ): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val rawSizes = options?.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            val distinct = rawSizes.orEmpty()
                .filter { it.width >= 28f && it.height >= 28f }
                .distinctBy { it.width.roundToInt() to it.height.roundToInt() }
                .take(4)
            if (distinct.isNotEmpty()) {
                return if (distinct.size == 1) {
                    builder(distinct[0].width, distinct[0].height)
                } else {
                    RemoteViews(distinct.associateWith { sz -> builder(sz.width, sz.height) })
                }
            }
        }

        val (portW, portH) = resolveOrientationBoxDp(options, isLandscape = false, defaultWidthDp, defaultHeightDp)
        val (landW, landH) = resolveOrientationBoxDp(options, isLandscape = true, defaultWidthDp, defaultHeightDp)
        val portraitViews = builder(portW, portH)
        return if (abs(portW - landW) > 2f || abs(portH - landH) > 2f) {
            val landscapeViews = builder(landW, landH)
            RemoteViews(landscapeViews, portraitViews)
        } else {
            portraitViews
        }
    }

    /**
     * Builds a single RemoteViews sized for the launcher's current orientation (half the bitmap
     * memory and Binder IPC of a portrait+landscape map). Used during interactive tap commits so
     * taps feel instant; background/rotation updates continue using [buildResponsiveRemoteViews].
     */
    fun buildActiveOrientationRemoteViews(
        context: Context,
        options: Bundle?,
        defaultWidthDp: Float,
        defaultHeightDp: Float,
        builder: (boxWidthDp: Float, boxHeightDp: Float) -> RemoteViews,
    ): RemoteViews {
        val isLandscape = context.resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val rawSizes = options?.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            val valid = rawSizes.orEmpty().filter { it.width >= 28f && it.height >= 28f }
            if (valid.isNotEmpty()) {
                val chosen = if (isLandscape) {
                    valid.maxByOrNull { it.width / it.height }
                } else {
                    valid.minByOrNull { it.width / it.height }
                } ?: valid[0]
                return builder(chosen.width, chosen.height)
            }
        }
        val (boxW, boxH) = resolveOrientationBoxDp(options, isLandscape, defaultWidthDp, defaultHeightDp)
        return builder(boxW, boxH)
    }

    /**
     * Computes scaled bitmap bounds bounded by both [maxDimPx] and [maxPixels].
     * Keeping a consistent cap across idle and animation frames avoids resolution-snap jitter.
     */
    fun computeCanvasBounds(
        context: Context,
        boxWidthDp: Float,
        boxHeightDp: Float,
        minWidthDp: Float = 110f,
        minHeightDp: Float = 44f,
        maxDimPx: Int = 960,
        maxPixels: Int = if (maxDimPx <= 800) 175_000 else 280_000,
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
