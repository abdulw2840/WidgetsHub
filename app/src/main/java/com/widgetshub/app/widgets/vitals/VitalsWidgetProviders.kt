package com.widgetshub.app.widgets.vitals

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle

/** Base AppWidgetProvider for System Info (Color, Monochrome, Material You, Liquid Glass). */
abstract class BaseVitalsWidgetProvider(
    private val themeStyle: WidgetThemeStyle,
) : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSyncJobService.syncVitalsSchedule(context)
        syncLiveSchedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetSyncJobService.syncVitalsSchedule(context)
        syncLiveSchedule(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.clearWidgetIds(context, appWidgetIds)
        WidgetSyncJobService.syncVitalsSchedule(context)
        syncLiveSchedule(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        WidgetSyncJobService.syncVitalsSchedule(context)
        syncLiveSchedule(context)
        appWidgetIds.forEach { id ->
            val options = appWidgetManager.getAppWidgetOptions(id)
            appWidgetManager.updateAppWidget(
                id,
                buildResponsiveViews(context, id, themeStyle, options),
            )
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            buildResponsiveViews(context, appWidgetId, themeStyle, newOptions),
        )
    }

    companion object {
        const val ACTION_REFRESH_VITALS = "com.widgetshub.app.action.REFRESH_VITALS"
        const val ACTION_VITALS_TICK = "com.widgetshub.app.action.VITALS_LIVE_TICK"
        const val EXTRA_WIDGET_ID = "extra_widget_id"
        private const val LIVE_HEARTBEAT_INTERVAL_MS = 60_000L

        private val ALL_PROVIDERS = listOf(
            VitalsWidgetProvider::class.java to WidgetThemeStyle.COLOR,
            VitalsMonochromeWidgetProvider::class.java to WidgetThemeStyle.MONOCHROME,
            VitalsMaterialYouWidgetProvider::class.java to WidgetThemeStyle.MATERIAL_YOU,
            VitalsLiquidGlassWidgetProvider::class.java to WidgetThemeStyle.LIQUID_GLASS,
        )

        fun hasAnyActiveWidgets(context: Context): Boolean {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return false
            return ALL_PROVIDERS.any { (cls, _) ->
                manager.getAppWidgetIds(ComponentName(app, cls)).isNotEmpty()
            }
        }

        /**
         * Arms a non-wakeup RTC alarm so killed processes revive right after the screen wakes
         * without waking the CPU during sleep/Doze. Requires no exact-alarm permission.
         */
        fun syncLiveSchedule(context: Context) {
            val app = context.applicationContext
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            val pi = tickPendingIntent(app)
            if (!hasAnyActiveWidgets(app)) {
                runCatching { am.cancel(pi) }
                return
            }
            val triggerAt = System.currentTimeMillis() + LIVE_HEARTBEAT_INTERVAL_MS
            runCatching {
                am.setWindow(AlarmManager.RTC, triggerAt, 15_000L, pi)
            }
        }

        private fun tickPendingIntent(context: Context): PendingIntent {
            return PendingIntent.getBroadcast(
                context,
                3102,
                Intent(context, VitalsActionReceiver::class.java).apply {
                    action = ACTION_VITALS_TICK
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun updateAllActive(
            context: Context,
            waveProgress: Float = 1f,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            maxDimPx: Int = 960,
            onlyWidgetId: Int? = null,
        ) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            ALL_PROVIDERS.forEach { (cls, style) ->
                val ids = manager.getAppWidgetIds(ComponentName(app, cls))
                ids.forEach { id ->
                    if (onlyWidgetId != null && id != onlyWidgetId) return@forEach
                    val options = manager.getAppWidgetOptions(id)
                    manager.updateAppWidget(
                        id,
                        buildResponsiveViews(
                            context = app,
                            widgetId = id,
                            themeStyle = style,
                            options = options,
                            waveProgress = waveProgress,
                            haloProgress = haloProgress,
                            pressScale = pressScale,
                            maxDimPx = maxDimPx,
                        ),
                    )
                }
            }
        }

        private fun buildResponsiveViews(
            context: Context,
            widgetId: Int,
            themeStyle: WidgetThemeStyle,
            options: Bundle?,
            waveProgress: Float = 1f,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            maxDimPx: Int = 960,
        ): RemoteViews = WidgetSizeUtils.buildResponsiveRemoteViews(
            options = options,
            defaultWidthDp = 156f,
            defaultHeightDp = 58f,
        ) { boxW, boxH ->
            val rendered = VitalsRenderer.renderWithBounds(
                context = context,
                themeStyle = themeStyle,
                widgetId = widgetId,
                boxWidthDp = boxW,
                boxHeightDp = boxH,
                waveProgress = waveProgress,
                haloProgress = haloProgress,
                pressScale = pressScale,
                maxDimPx = maxDimPx,
            )

            val clickPi = PendingIntent.getBroadcast(
                context,
                widgetId + 1100,
                Intent(context, VitalsActionReceiver::class.java).apply {
                    action = ACTION_REFRESH_VITALS
                    putExtra(EXTRA_WIDGET_ID, widgetId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            RemoteViews(context.packageName, R.layout.vitals_canvas_widget).apply {
                setImageViewBitmap(R.id.vitals_canvas_image, rendered.bitmap)
                setViewPadding(
                    R.id.vitals_touch_overlay,
                    rendered.padLeftPx,
                    rendered.padTopPx,
                    rendered.padRightPx,
                    rendered.padBottomPx,
                )
                setInt(
                    R.id.vitals_touch_overlay,
                    "setBackgroundResource",
                    if (rendered.isPill) R.drawable.widget_pill_ripple else R.drawable.widget_card_ripple,
                )
                setOnClickPendingIntent(R.id.vitals_touch_overlay, clickPi)
            }
        }
    }
}

class VitalsWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.COLOR)

class VitalsMonochromeWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.MONOCHROME)

class VitalsMaterialYouWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.MATERIAL_YOU)

class VitalsLiquidGlassWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.LIQUID_GLASS)
