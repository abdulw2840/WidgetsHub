package com.widgetshub.app.widgets.vitals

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
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle

/** Base AppWidgetProvider for System Vitals (Color, Monochrome, Material You). */
abstract class BaseVitalsWidgetProvider(
    private val themeStyle: WidgetThemeStyle,
) : AppWidgetProvider() {

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.clearWidgetIds(context, appWidgetIds)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { id ->
            val options = appWidgetManager.getAppWidgetOptions(id)
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context, id, themeStyle, options))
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
            buildRemoteViews(context, appWidgetId, themeStyle, newOptions),
        )
    }

    companion object {
        const val ACTION_REFRESH_VITALS = "com.widgetshub.app.action.REFRESH_VITALS"

        private val ALL_PROVIDERS = listOf(
            VitalsWidgetProvider::class.java to WidgetThemeStyle.COLOR,
            VitalsMonochromeWidgetProvider::class.java to WidgetThemeStyle.MONOCHROME,
            VitalsMaterialYouWidgetProvider::class.java to WidgetThemeStyle.MATERIAL_YOU,
            VitalsLiquidGlassWidgetProvider::class.java to WidgetThemeStyle.LIQUID_GLASS,
        )

        fun updateAllActive(
            context: Context,
            waveProgress: Float = 1f,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            maxDimPx: Int = 960,
        ) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            ALL_PROVIDERS.forEach { (cls, style) ->
                val ids = manager.getAppWidgetIds(ComponentName(app, cls))
                ids.forEach { id ->
                    val options = manager.getAppWidgetOptions(id)
                    manager.updateAppWidget(
                        id,
                        buildRemoteViews(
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

        private fun buildRemoteViews(
            context: Context,
            widgetId: Int,
            themeStyle: WidgetThemeStyle,
            options: Bundle?,
            waveProgress: Float = 1f,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            maxDimPx: Int = 960,
        ): RemoteViews {
            val (boxW, boxH) = WidgetSizeUtils.resolveBoxDp(
                context = context,
                options = options,
                defaultWidthDp = 156f,
                defaultHeightDp = 58f,
            )
            val bitmap = VitalsRenderer.render(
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
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            return RemoteViews(context.packageName, R.layout.vitals_canvas_widget).apply {
                setImageViewBitmap(R.id.vitals_canvas_image, bitmap)
                setOnClickPendingIntent(R.id.vitals_canvas_root, clickPi)
            }
        }
    }
}

class VitalsWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.COLOR)

class VitalsMonochromeWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.MONOCHROME)

class VitalsMaterialYouWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.MATERIAL_YOU)

class VitalsLiquidGlassWidgetProvider : BaseVitalsWidgetProvider(WidgetThemeStyle.LIQUID_GLASS)
