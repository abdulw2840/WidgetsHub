package com.widgetshub.app.widgets.clock

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.widget.RemoteViews
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * Adaptive Digital Clock & Date widget supporting 11 fonts (including JetBrains Mono),
 * responsive 4x1 / 1x4 / 2x2 / 4x2 layouts without text cutoff, and optional Translucent /
 * Liquid Glass backdrop.
 */
class ClockWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { id ->
            val options = appWidgetManager.getAppWidgetOptions(id)
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context, id, options))
        }
        syncMinuteTickSchedule(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, appWidgetId, newOptions))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.clearWidgetIds(context, appWidgetIds)
        syncMinuteTickSchedule(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_CLOCK_TICK,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            -> {
                updateAll(context)
                syncMinuteTickSchedule(context)
            }
        }
    }

    companion object {
        const val ACTION_CLOCK_TICK = "com.widgetshub.app.action.DIGITAL_CLOCK_TICK"

        fun updateAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(app, ClockWidgetProvider::class.java),
            )
            if (ids.isEmpty()) {
                syncMinuteTickSchedule(app)
                return
            }
            ids.forEach { id ->
                val options = manager.getAppWidgetOptions(id)
                manager.updateAppWidget(id, buildRemoteViews(app, id, options))
            }
            syncMinuteTickSchedule(app)
        }

        fun syncMinuteTickSchedule(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, ClockWidgetProvider::class.java))
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            val pi = tickPendingIntent(app)
            if (ids.isEmpty()) {
                runCatching { am.cancel(pi) }
                return
            }
            val nowMs = System.currentTimeMillis()
            val nextMinMs = ((nowMs / 60_000L) + 1L) * 60_000L + 80L
            runCatching {
                am.setWindow(AlarmManager.RTC, nextMinMs, 1_000L, pi)
            }
        }

        private fun tickPendingIntent(context: Context): PendingIntent {
            return PendingIntent.getBroadcast(
                context,
                2002,
                Intent(context, ClockWidgetProvider::class.java).apply {
                    action = ACTION_CLOCK_TICK
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun buildRemoteViews(
            context: Context,
            widgetId: Int,
            options: Bundle?,
        ): RemoteViews {
            val alarmIntent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launchIntent = if (alarmIntent.resolveActivity(context.packageManager) != null) {
                alarmIntent
            } else {
                Intent(AlarmClock.ACTION_SET_ALARM).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                2001,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            return WidgetSizeUtils.buildResponsiveRemoteViews(
                options = options,
                defaultWidthDp = 220f,
                defaultHeightDp = 110f,
            ) { boxW, boxH ->
                renderForBox(context, widgetId, boxW, boxH, pendingIntent)
            }
        }

        /** Also used by the app's widget gallery for a live preview ([pendingIntent] = null). */
        internal fun renderForBox(
            context: Context,
            widgetId: Int,
            boxW: Float,
            boxH: Float,
            pendingIntent: PendingIntent?,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.clock_widget)
            val bounds = WidgetSizeUtils.computeCanvasBounds(
                context = context,
                boxWidthDp = boxW,
                boxHeightDp = boxH,
                minWidthDp = 56f,
                minHeightDp = 44f,
                maxDimPx = 920,
                maxPixels = 320_000,
            )
            val bmp = Bitmap.createBitmap(bounds.widthPx, bounds.heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val d = bounds.density
            val w = bounds.widthPx.toFloat()
            val h = bounds.heightPx.toFloat()
            val scratch = WidgetCanvasUtils.scratch()

            val showDate = WidgetPrefs.isClockShowDate(context)
            val darkText = WidgetPrefs.isClockDarkText(context)
            val font = ClockFontCatalog.ClockFont.fromId(WidgetPrefs.getClockFont(context, widgetId))
            val typeface = ClockFontCatalog.loadTypeface(context, font)

            val surfaceMode = WidgetPrefs.getRawSurfaceModeOverride(context, widgetId)
            val hasBackdrop =
                surfaceMode == WidgetPrefs.SURFACE_MODE_TRANSLUCENT ||
                    surfaceMode == WidgetPrefs.SURFACE_MODE_LIQUID_GLASS ||
                    surfaceMode == WidgetPrefs.SURFACE_MODE_SOLID

            val primaryColor: Int
            val secondaryColor: Int
            val hasShadow: Boolean
            val shadowColor: Int

            if (hasBackdrop) {
                val pad = 4f * d
                val rect = RectF(pad, pad, w - pad, h - pad)
                val colors = WidgetCanvasUtils.resolveSurfaceColors(context, WidgetThemeStyle.COLOR, widgetId)
                WidgetCanvasUtils.drawRoundedSurface(
                    canvas = canvas,
                    rect = rect,
                    cornerRadius = min(rect.width(), rect.height()) * (if (boxH < 78f) 0.42f else 0.20f),
                    colors = colors,
                    density = d,
                    scratch = scratch,
                )
                primaryColor = colors.primaryText
                secondaryColor = colors.secondaryText
                hasShadow = colors.textShadowRadiusDp > 0.1f && Color.alpha(colors.textShadowColor) > 0
                shadowColor = colors.textShadowColor
            } else {
                val (pCol, sCol) = WidgetCanvasUtils.resolveWallpaperAdaptiveTextColors(
                    context = context,
                    widgetId = widgetId,
                    fallbackDarkText = darkText,
                )
                primaryColor = pCol
                secondaryColor = sCol
                hasShadow = true
                shadowColor = if (Color.red(pCol) < 60 && Color.green(pCol) < 60) {
                    Color.argb(110, 255, 255, 255)
                } else {
                    Color.argb(135, 0, 0, 0)
                }
            }

            val now = Date()
            val locale = Locale.getDefault()
            val is24 = DateFormat.is24HourFormat(context)
            val timeText = SimpleDateFormat(if (is24) "HH:mm" else "h:mm", locale).format(now)
            val hourText = SimpleDateFormat(if (is24) "HH" else "h", locale).format(now)
            val minText = SimpleDateFormat("mm", locale).format(now)
            val dateText = if (showDate) SimpleDateFormat("EEE, d MMM", locale).format(now) else null

            val tp = scratch.textPaint
            tp.typeface = typeface
            tp.fontFeatureSettings = "tnum"
            tp.fontVariationSettings = if (font.isVariable) "'wght' 650" else null
            if (hasShadow) {
                tp.setShadowLayer(2.2f * d, 0f, 0.8f * d, shadowColor)
            } else {
                tp.clearShadowLayer()
            }

            val isWideStrip = boxH < 86f || boxW >= boxH * 1.90f
            val isTallNarrow = !isWideStrip && boxW < 88f && boxH >= boxW * 1.45f
            val padH = (if (isTallNarrow) 4f else 10f) * d
            val padV = (if (isWideStrip) 6f else 8f) * d
            val availW = (w - padH * 2f).coerceAtLeast(20f * d)
            val availH = (h - padV * 2f).coerceAtLeast(18f * d)

            when {
                isWideStrip -> {
                    // 4x1 / 3x1 / 2x1 horizontal split: never cuts off Date below
                    val timeAreaW = if (dateText != null) availW * 0.58f else availW
                    tp.textSize = WidgetCanvasUtils.computeFitTextSize(
                        timeText,
                        tp,
                        timeAreaW,
                        (availH * 0.84f).coerceAtLeast(14f * d),
                        11f * d,
                    )
                    tp.textAlign = if (dateText != null) Paint.Align.LEFT else Paint.Align.CENTER
                    tp.color = primaryColor
                    val tFm = tp.fontMetrics
                    val timeX = if (dateText != null) padH else w / 2f
                    canvas.drawText(timeText, timeX, h / 2f - (tFm.ascent + tFm.descent) / 2f, tp)

                    if (dateText != null) {
                        val rightW = (availW - timeAreaW - 8f * d).coerceAtLeast(18f * d)
                        tp.textAlign = Paint.Align.RIGHT
                        tp.textSize = WidgetCanvasUtils.computeFitTextSize(
                            dateText,
                            tp,
                            rightW,
                            (availH * 0.34f).coerceIn(10f * d, 18f * d),
                            8f * d,
                        )
                        tp.color = secondaryColor
                        val dFm = tp.fontMetrics
                        canvas.drawText(
                            WidgetCanvasUtils.fitTextWithEllipsis(dateText, tp, rightW),
                            w - padH,
                            h / 2f - (dFm.ascent + dFm.descent) / 2f,
                            tp,
                        )
                    }
                }

                isTallNarrow -> {
                    // 1x4 / 1x3 / 1x2 narrow column: stacked HH over mm so digits stay large & legible
                    tp.textAlign = Paint.Align.CENTER
                    val dateReserve = if (dateText != null) availH * 0.16f else 0f
                    val digitsAvailH = availH - dateReserve
                    tp.textSize = WidgetCanvasUtils.computeFitTextSize(
                        "88",
                        tp,
                        availW * 0.92f,
                        (digitsAvailH * 0.44f).coerceAtLeast(14f * d),
                        10f * d,
                    )
                    val tFm = tp.fontMetrics
                    val lineH = (tFm.descent - tFm.ascent) * 0.92f
                    val totalH = lineH * 2f + dateReserve
                    val topY = (h - totalH) / 2f

                    tp.color = primaryColor
                    canvas.drawText(hourText, w / 2f, topY - tFm.ascent, tp)
                    canvas.drawText(minText, w / 2f, topY + lineH - tFm.ascent, tp)

                    if (dateText != null) {
                        val compactDate = SimpleDateFormat("d MMM", locale).format(now)
                        tp.textSize = WidgetCanvasUtils.computeFitTextSize(
                            compactDate,
                            tp,
                            availW * 0.94f,
                            (dateReserve * 0.60f).coerceIn(8.5f * d, 13f * d),
                            7.5f * d,
                        )
                        tp.color = secondaryColor
                        val dFm = tp.fontMetrics
                        val dCy = topY + lineH * 2f + dateReserve * 0.55f
                        canvas.drawText(compactDate, w / 2f, dCy - (dFm.ascent + dFm.descent) / 2f, tp)
                    }
                }

                else -> {
                    // Standard 2x2 / 3x2 / 4x2 / 3x3 stacked center
                    tp.textAlign = Paint.Align.CENTER
                    val dateReserve = if (dateText != null) (availH * 0.22f).coerceIn(13f * d, 26f * d) else 0f
                    val gap = if (dateText != null) 4f * d else 0f
                    val timeMaxH = (availH - dateReserve - gap).coerceAtLeast(16f * d)

                    tp.textSize = WidgetCanvasUtils.computeFitTextSize(
                        timeText,
                        tp,
                        availW * 0.94f,
                        timeMaxH * 0.88f,
                        12f * d,
                    )
                    val tFm = tp.fontMetrics
                    val timeH = tFm.descent - tFm.ascent
                    val totalH = timeH + gap + dateReserve
                    val topY = (h - totalH) / 2f

                    tp.color = primaryColor
                    canvas.drawText(timeText, w / 2f, topY - tFm.ascent, tp)

                    if (dateText != null) {
                        tp.textSize = WidgetCanvasUtils.computeFitTextSize(
                            dateText,
                            tp,
                            availW * 0.90f,
                            (dateReserve * 0.72f).coerceIn(9.5f * d, 18f * d),
                            8f * d,
                        )
                        tp.color = secondaryColor
                        val dFm = tp.fontMetrics
                        val dCy = topY + timeH + gap + dateReserve * 0.45f
                        canvas.drawText(dateText, w / 2f, dCy - (dFm.ascent + dFm.descent) / 2f, tp)
                    }
                }
            }

            val touchPadPx = if (hasBackdrop) (4f * context.resources.displayMetrics.density).toInt() else 0
            views.setImageViewBitmap(R.id.clock_canvas_image, bmp)
            views.setViewPadding(R.id.clock_touch_overlay, touchPadPx, touchPadPx, touchPadPx, touchPadPx)
            views.setInt(
                R.id.clock_touch_overlay,
                "setBackgroundResource",
                if (isWideStrip && boxH < 78f) R.drawable.widget_pill_ripple else R.drawable.widget_card_ripple,
            )
            if (pendingIntent != null) {
                views.setOnClickPendingIntent(R.id.clock_touch_overlay, pendingIntent)
            }
            return views
        }
    }
}
