package com.widgetshub.app.widgets.boost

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
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle

/** Base AppWidgetProvider for Boost & Clean (Color, Monochrome, Material You, Liquid Glass). */
abstract class BaseBoostWidgetProvider(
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
        const val ACTION_RUN_BOOST = "com.widgetshub.app.action.RUN_BOOST_CLEAN"
        const val EXTRA_WIDGET_ID = "extra_widget_id"

        private val ALL_PROVIDERS = listOf(
            BoostWidgetProvider::class.java to WidgetThemeStyle.COLOR,
            BoostMonochromeWidgetProvider::class.java to WidgetThemeStyle.MONOCHROME,
            BoostMaterialYouWidgetProvider::class.java to WidgetThemeStyle.MATERIAL_YOU,
            BoostLiquidGlassWidgetProvider::class.java to WidgetThemeStyle.LIQUID_GLASS,
        )

        fun updateAllActive(
            context: Context,
            displayPct: Int? = null,
            isCleaning: Boolean = false,
            sweepAngle: Float = 0f,
            sweepPhaseRad: Float = 0f,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            headlineOverride: String? = null,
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
                            displayPct = displayPct,
                            isCleaning = isCleaning,
                            sweepAngle = sweepAngle,
                            sweepPhaseRad = sweepPhaseRad,
                            haloProgress = haloProgress,
                            pressScale = pressScale,
                            headlineOverride = headlineOverride,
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
            displayPct: Int? = null,
            isCleaning: Boolean = false,
            sweepAngle: Float = 0f,
            sweepPhaseRad: Float = 0f,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            headlineOverride: String? = null,
            maxDimPx: Int = 960,
        ): RemoteViews = WidgetSizeUtils.buildResponsiveRemoteViews(
            options = options,
            defaultWidthDp = 156f,
            defaultHeightDp = 58f,
        ) { boxW, boxH ->
            val rendered = BoostRenderer.renderWithBounds(
                context = context,
                themeStyle = themeStyle,
                widgetId = widgetId,
                boxWidthDp = boxW,
                boxHeightDp = boxH,
                displayPct = displayPct,
                isCleaning = isCleaning,
                sweepAngle = sweepAngle,
                sweepPhaseRad = sweepPhaseRad,
                haloProgress = haloProgress,
                pressScale = pressScale,
                headlineOverride = headlineOverride,
                maxDimPx = maxDimPx,
            )

            val hasRoot = WidgetPrefs.wasRootKnownGranted(context) ||
                RootRingerManager.get(context).getCachedRootState() == true
            val hasUsage = PermissionPromptActivity.hasUsageStatsPermission(context)
            val dismissed = WidgetPrefs.isBoostNonRootPromptDismissed(context)

            val clickPi = if (!hasRoot && !hasUsage && !dismissed) {
                PendingIntent.getActivity(
                    context,
                    widgetId + 900,
                    PermissionPromptActivity.createIntent(
                        context,
                        PermissionPromptActivity.MODE_BOOST_ACCESS,
                    ),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                PendingIntent.getBroadcast(
                    context,
                    widgetId + 900,
                    Intent(context, BoostActionReceiver::class.java).apply {
                        action = ACTION_RUN_BOOST
                        putExtra(EXTRA_WIDGET_ID, widgetId)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

            RemoteViews(context.packageName, R.layout.boost_canvas_widget).apply {
                setImageViewBitmap(R.id.boost_canvas_image, rendered.bitmap)
                setViewPadding(
                    R.id.boost_touch_overlay,
                    rendered.padLeftPx,
                    rendered.padTopPx,
                    rendered.padRightPx,
                    rendered.padBottomPx,
                )
                setInt(
                    R.id.boost_touch_overlay,
                    "setBackgroundResource",
                    rendered.rippleResId,
                )
                setOnClickPendingIntent(R.id.boost_touch_overlay, clickPi)
            }
        }
    }
}

class BoostWidgetProvider : BaseBoostWidgetProvider(WidgetThemeStyle.COLOR)

class BoostMonochromeWidgetProvider : BaseBoostWidgetProvider(WidgetThemeStyle.MONOCHROME)

class BoostMaterialYouWidgetProvider : BaseBoostWidgetProvider(WidgetThemeStyle.MATERIAL_YOU)

class BoostLiquidGlassWidgetProvider : BaseBoostWidgetProvider(WidgetThemeStyle.LIQUID_GLASS)
