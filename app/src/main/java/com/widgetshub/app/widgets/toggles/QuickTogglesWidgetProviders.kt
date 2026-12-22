package com.widgetshub.app.widgets.toggles

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.RemoteViews
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle

/** Base AppWidgetProvider for Quick Toggles (Color, Monochrome, Material You, Liquid Glass). */
abstract class BaseQuickTogglesWidgetProvider(
    private val themeStyle: WidgetThemeStyle,
) : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSyncJobService.syncTogglesSchedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetSyncJobService.syncTogglesSchedule(context)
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
        WidgetSyncJobService.syncTogglesSchedule(context)
        val state = QuickTogglesController.readState(context)
        appWidgetIds.forEach { id ->
            val options = appWidgetManager.getAppWidgetOptions(id)
            appWidgetManager.updateAppWidget(
                id,
                buildResponsiveViews(context, id, themeStyle, options, state),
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
        val state = QuickTogglesController.readState(context)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            buildResponsiveViews(context, appWidgetId, themeStyle, newOptions, state),
        )
    }

    companion object {
        const val ACTION_TOGGLE_TORCH = "com.widgetshub.app.action.TOGGLE_TORCH"
        const val ACTION_TOGGLE_ROTATE = "com.widgetshub.app.action.TOGGLE_ROTATE"
        const val ACTION_TOGGLE_CAFFEINE = "com.widgetshub.app.action.TOGGLE_CAFFEINE"
        const val EXTRA_WIDGET_ID = "extra_widget_id"

        private val ALL_PROVIDERS = listOf(
            QuickTogglesWidgetProvider::class.java to WidgetThemeStyle.COLOR,
            QuickTogglesMonochromeWidgetProvider::class.java to WidgetThemeStyle.MONOCHROME,
            QuickTogglesMaterialYouWidgetProvider::class.java to WidgetThemeStyle.MATERIAL_YOU,
            QuickTogglesLiquidGlassWidgetProvider::class.java to WidgetThemeStyle.LIQUID_GLASS,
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
            stateOverride: QuickTogglesController.ToggleState? = null,
            animSlot: Int = -1,
            animProgress: Float = 1f,
            slotScale: Float = 1f,
            iconEased: Float = 1f,
            maxDimPx: Int = 960,
            onlyWidgetId: Int? = null,
            onlyActiveOrientation: Boolean = false,
        ) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val state = stateOverride ?: QuickTogglesController.readState(app)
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
                                state = state,
                                animSlot = animSlot,
                                animProgress = animProgress,
                                slotScale = slotScale,
                                iconEased = iconEased,
                                maxDimPx = maxDimPx,
                            )
                        }
                    } else {
                        buildResponsiveViews(
                            context = app,
                            widgetId = id,
                            themeStyle = style,
                            options = options,
                            state = state,
                            animSlot = animSlot,
                            animProgress = animProgress,
                            slotScale = slotScale,
                            iconEased = iconEased,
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
            state: QuickTogglesController.ToggleState,
            animSlot: Int = -1,
            animProgress: Float = 1f,
            slotScale: Float = 1f,
            iconEased: Float = 1f,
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
                state = state,
                animSlot = animSlot,
                animProgress = animProgress,
                slotScale = slotScale,
                iconEased = iconEased,
                maxDimPx = maxDimPx,
            )
        }

        private fun buildSingleRemoteViews(
            context: Context,
            widgetId: Int,
            themeStyle: WidgetThemeStyle,
            boxWidthDp: Float,
            boxHeightDp: Float,
            state: QuickTogglesController.ToggleState,
            animSlot: Int = -1,
            animProgress: Float = 1f,
            slotScale: Float = 1f,
            iconEased: Float = 1f,
            maxDimPx: Int = 960,
        ): RemoteViews {
            val rendered = QuickTogglesRenderer.render(
                context = context,
                themeStyle = themeStyle,
                widgetId = widgetId,
                state = state,
                boxWidthDp = boxWidthDp,
                boxHeightDp = boxHeightDp,
                animSlot = animSlot,
                animProgress = animProgress,
                slotScale = slotScale,
                iconEased = iconEased,
                maxDimPx = maxDimPx,
            )

            val layoutRes = if (rendered.isSquareCard) {
                R.layout.quick_toggles_square_widget
            } else {
                R.layout.quick_toggles_widget
            }

            val hasRoot = WidgetPrefs.wasRootKnownGranted(context) ||
                RootRingerManager.get(context).getCachedRootState() == true
            val canWrite = hasRoot || Settings.System.canWrite(context)

            val sysSettingPi = { action: String, reqCode: Int ->
                if (!canWrite && !WidgetPrefs.isTogglesWritePromptDismissed(context)) {
                    PendingIntent.getActivity(
                        context,
                        reqCode,
                        PermissionPromptActivity.createIntent(
                            context,
                            PermissionPromptActivity.MODE_TOGGLES_WRITE,
                        ),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                } else {
                    clickPi(context, action, widgetId, reqCode)
                }
            }

            return RemoteViews(context.packageName, layoutRes).apply {
                setImageViewBitmap(R.id.toggles_canvas_image, rendered.bitmap)
                setViewPadding(
                    R.id.toggles_touch_overlay,
                    rendered.padLeftPx,
                    rendered.padTopPx,
                    rendered.padRightPx,
                    rendered.padBottomPx,
                )
                setOnClickPendingIntent(
                    R.id.btn_toggle_torch,
                    clickPi(context, ACTION_TOGGLE_TORCH, widgetId, widgetId * 10 + 4),
                )
                setOnClickPendingIntent(
                    R.id.btn_toggle_rotate,
                    sysSettingPi(ACTION_TOGGLE_ROTATE, widgetId * 10 + 5),
                )
                setOnClickPendingIntent(
                    R.id.btn_toggle_caffeine,
                    sysSettingPi(ACTION_TOGGLE_CAFFEINE, widgetId * 10 + 6),
                )
            }
        }

        private fun clickPi(
            context: Context,
            action: String,
            widgetId: Int,
            reqCode: Int,
        ): PendingIntent {
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                Intent(context, QuickTogglesActionReceiver::class.java).apply {
                    this.action = action
                    putExtra(EXTRA_WIDGET_ID, widgetId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

class QuickTogglesWidgetProvider : BaseQuickTogglesWidgetProvider(WidgetThemeStyle.COLOR)

class QuickTogglesMonochromeWidgetProvider :
    BaseQuickTogglesWidgetProvider(WidgetThemeStyle.MONOCHROME)

class QuickTogglesMaterialYouWidgetProvider :
    BaseQuickTogglesWidgetProvider(WidgetThemeStyle.MATERIAL_YOU)

class QuickTogglesLiquidGlassWidgetProvider :
    BaseQuickTogglesWidgetProvider(WidgetThemeStyle.LIQUID_GLASS)
