package com.widgetshub.app.widgets.ringer

import android.app.NotificationManager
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
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle

/** Base AppWidgetProvider for Color, Monochrome, Material You, and Liquid Glass Ringer pills. */
abstract class BaseRingerModeWidgetProvider(
    private val themeStyle: WidgetThemeStyle,
) : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSyncJobService.ensureRingerSyncScheduled(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetSyncJobService.ensureRingerSyncScheduled(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.clearWidgetIds(context, appWidgetIds)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        WidgetSyncJobService.ensureRingerSyncScheduled(context)
        val index = RingerModeController.getCurrentIndex(context)
        appWidgetIds.forEach { id ->
            val options = appWidgetManager.getAppWidgetOptions(id)
            appWidgetManager.updateAppWidget(
                id,
                buildResponsiveViews(context, id, themeStyle, options, index),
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
        val index = RingerModeController.getCurrentIndex(context)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            buildResponsiveViews(context, appWidgetId, themeStyle, newOptions, index),
        )
    }

    companion object {
        const val ACTION_SET_SILENT = "com.widgetshub.app.action.RINGER_SILENT"
        const val ACTION_SET_VIBRATE = "com.widgetshub.app.action.RINGER_VIBRATE"
        const val ACTION_SET_SOUND = "com.widgetshub.app.action.RINGER_SOUND"
        const val EXTRA_WIDGET_ID = "extra_widget_id"

        private val ALL_PROVIDERS = listOf(
            RingerModeWidgetProvider::class.java to WidgetThemeStyle.COLOR,
            RingerModeMonochromeWidgetProvider::class.java to WidgetThemeStyle.MONOCHROME,
            RingerModeMaterialYouWidgetProvider::class.java to WidgetThemeStyle.MATERIAL_YOU,
            RingerModeLiquidGlassWidgetProvider::class.java to WidgetThemeStyle.LIQUID_GLASS,
        )

        fun hasAnyActiveWidgets(context: Context): Boolean {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return false
            return ALL_PROVIDERS.any { (cls, _) ->
                manager.getAppWidgetIds(ComponentName(app, cls)).isNotEmpty()
            }
        }

        fun updateAllActive(
            context: Context,
            overrideIndex: Int? = null,
            thumbPos: Float? = null,
            thumbScale: Float = 1f,
            iconAnimProgress: Float = 1f,
            maxDimPx: Int = 960,
            onlyWidgetId: Int? = null,
            onlyActiveOrientation: Boolean = false,
        ) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val index = overrideIndex ?: RingerModeController.getCurrentIndex(app)
            val pos = thumbPos ?: index.toFloat()
            ALL_PROVIDERS.forEach { (cls, style) ->
                val ids = manager.getAppWidgetIds(ComponentName(app, cls))
                ids.forEach { id ->
                    if (onlyWidgetId != null && id != onlyWidgetId) return@forEach
                    val options = manager.getAppWidgetOptions(id)
                    val views = if (onlyActiveOrientation) {
                        WidgetSizeUtils.buildActiveOrientationRemoteViews(
                            context = app,
                            options = options,
                            defaultWidthDp = 156f,
                            defaultHeightDp = 58f,
                        ) { boxW, boxH ->
                            buildSingleRemoteViews(
                                context = app,
                                widgetId = id,
                                themeStyle = style,
                                boxWidthDp = boxW,
                                boxHeightDp = boxH,
                                activeIndex = index,
                                thumbPos = pos,
                                thumbScale = thumbScale,
                                iconAnimProgress = iconAnimProgress,
                                maxDimPx = maxDimPx,
                            )
                        }
                    } else {
                        buildResponsiveViews(
                            context = app,
                            widgetId = id,
                            themeStyle = style,
                            options = options,
                            activeIndex = index,
                            thumbPos = pos,
                            thumbScale = thumbScale,
                            iconAnimProgress = iconAnimProgress,
                            maxDimPx = maxDimPx,
                        )
                    }
                    manager.updateAppWidget(id, views)
                }
            }
        }

        private fun buildResponsiveViews(
            context: Context,
            widgetId: Int,
            themeStyle: WidgetThemeStyle,
            options: Bundle?,
            activeIndex: Int,
            thumbPos: Float = activeIndex.toFloat(),
            thumbScale: Float = 1f,
            iconAnimProgress: Float = 1f,
            maxDimPx: Int = 960,
        ): RemoteViews = WidgetSizeUtils.buildResponsiveRemoteViews(
            options = options,
            defaultWidthDp = 156f,
            defaultHeightDp = 58f,
        ) { boxW, boxH ->
            buildSingleRemoteViews(
                context = context,
                widgetId = widgetId,
                themeStyle = themeStyle,
                boxWidthDp = boxW,
                boxHeightDp = boxH,
                activeIndex = activeIndex,
                thumbPos = thumbPos,
                thumbScale = thumbScale,
                iconAnimProgress = iconAnimProgress,
                maxDimPx = maxDimPx,
            )
        }

        private fun buildSingleRemoteViews(
            context: Context,
            widgetId: Int,
            themeStyle: WidgetThemeStyle,
            boxWidthDp: Float,
            boxHeightDp: Float,
            activeIndex: Int,
            thumbPos: Float,
            thumbScale: Float,
            iconAnimProgress: Float,
            maxDimPx: Int,
        ): RemoteViews {
            val rendered = RingerModePillRenderer.render(
                context = context,
                themeStyle = themeStyle,
                widgetId = widgetId,
                activeIndex = activeIndex,
                boxWidthDp = boxWidthDp,
                boxHeightDp = boxHeightDp,
                thumbPos = thumbPos,
                thumbScale = thumbScale,
                iconAnimProgress = iconAnimProgress,
                maxDimPx = maxDimPx,
            )

            val views = RemoteViews(context.packageName, R.layout.ringer_mode_widget)
            views.setImageViewBitmap(R.id.ringer_pill_canvas, rendered.bitmap)
            views.setViewPadding(
                R.id.ringer_touch_overlay,
                rendered.pillLeftPx,
                rendered.pillTopPx,
                rendered.pillRightPadPx,
                rendered.pillBottomPadPx,
            )

            val nm = context.getSystemService(NotificationManager::class.java)
            val hasDndPolicy = nm?.isNotificationPolicyAccessGranted == true
            val hasRoot = WidgetPrefs.wasRootKnownGranted(context) ||
                RootRingerManager.get(context).getCachedRootState() == true

            val silentPi = if (!hasDndPolicy && !hasRoot) {
                PendingIntent.getActivity(
                    context,
                    widgetId * 10 + 1,
                    PermissionPromptActivity.createIntent(
                        context,
                        PermissionPromptActivity.MODE_RINGER_DND,
                    ),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                clickIntent(context, ACTION_SET_SILENT, widgetId, widgetId * 10 + 1)
            }

            views.setOnClickPendingIntent(R.id.btn_ringer_silent, silentPi)
            views.setOnClickPendingIntent(
                R.id.btn_ringer_vibrate,
                clickIntent(context, ACTION_SET_VIBRATE, widgetId, widgetId * 10 + 2),
            )
            views.setOnClickPendingIntent(
                R.id.btn_ringer_sound,
                clickIntent(context, ACTION_SET_SOUND, widgetId, widgetId * 10 + 3),
            )
            return views
        }

        private fun clickIntent(
            context: Context,
            action: String,
            widgetId: Int,
            requestCode: Int,
        ): PendingIntent {
            val intent = Intent(context, RingerModeActionReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_WIDGET_ID, widgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

class RingerModeWidgetProvider : BaseRingerModeWidgetProvider(WidgetThemeStyle.COLOR)

class RingerModeMonochromeWidgetProvider :
    BaseRingerModeWidgetProvider(WidgetThemeStyle.MONOCHROME)

class RingerModeMaterialYouWidgetProvider :
    BaseRingerModeWidgetProvider(WidgetThemeStyle.MATERIAL_YOU)

class RingerModeLiquidGlassWidgetProvider :
    BaseRingerModeWidgetProvider(WidgetThemeStyle.LIQUID_GLASS)
