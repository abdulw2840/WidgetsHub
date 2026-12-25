package com.widgetshub.app.widgets.focus

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle

/** Base AppWidgetProvider for Focus Timer (Color, Monochrome, Material You, Liquid Glass). */
abstract class BaseFocusTimerWidgetProvider(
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
        val state = FocusTimerController.readState(context)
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
        val state = FocusTimerController.readState(context)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            buildResponsiveViews(context, appWidgetId, themeStyle, newOptions, state),
        )
    }

    companion object {
        const val ACTION_FOCUS_TOGGLE = "com.widgetshub.app.action.FOCUS_TOGGLE"
        const val ACTION_FOCUS_RESET = "com.widgetshub.app.action.FOCUS_RESET"
        const val ACTION_FOCUS_COMPLETE = "com.widgetshub.app.action.FOCUS_COMPLETE"
        const val ACTION_FOCUS_TICK = "com.widgetshub.app.action.FOCUS_TICK"
        const val EXTRA_WIDGET_ID = "extra_widget_id"

        private val ALL_PROVIDERS = listOf(
            FocusTimerWidgetProvider::class.java to WidgetThemeStyle.COLOR,
            FocusTimerMonochromeWidgetProvider::class.java to WidgetThemeStyle.MONOCHROME,
            FocusTimerMaterialYouWidgetProvider::class.java to WidgetThemeStyle.MATERIAL_YOU,
            FocusTimerLiquidGlassWidgetProvider::class.java to WidgetThemeStyle.LIQUID_GLASS,
        )

        fun updateAllActive(
            context: Context,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            maxDimPx: Int = 960,
            onlyWidgetId: Int? = null,
        ) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val state = FocusTimerController.readState(app)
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
                            state = state,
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
            state: FocusTimerController.FocusState,
            haloProgress: Float = 1f,
            pressScale: Float = 1f,
            maxDimPx: Int = 960,
        ): RemoteViews = WidgetSizeUtils.buildResponsiveRemoteViews(
            options = options,
            defaultWidthDp = 156f,
            defaultHeightDp = 58f,
        ) { boxW, boxH ->
            val rendered = FocusTimerRenderer.render(
                context = context,
                themeStyle = themeStyle,
                widgetId = widgetId,
                state = state,
                boxWidthDp = boxW,
                boxHeightDp = boxH,
                haloProgress = haloProgress,
                pressScale = pressScale,
                maxDimPx = maxDimPx,
            )

            val layoutRes = when {
                rendered.isCircle -> R.layout.focus_timer_circle_widget
                rendered.touchIsVertical -> R.layout.focus_timer_card_widget
                else -> R.layout.focus_timer_pill_widget
            }

            RemoteViews(context.packageName, layoutRes).apply {
                setImageViewBitmap(R.id.focus_canvas_image, rendered.bitmap)
                setViewPadding(
                    R.id.focus_touch_overlay,
                    rendered.touchLeftPx,
                    rendered.touchTopPx,
                    rendered.touchRightPx,
                    rendered.touchBottomPx,
                )
                setViewPadding(
                    R.id.focus_chrono_container,
                    rendered.chronoPadLeftPx,
                    rendered.chronoPadTopPx,
                    rendered.chronoPadRightPx,
                    rendered.chronoPadBottomPx,
                )
                setViewVisibility(
                    R.id.focus_chronometer,
                    if (state.running) View.VISIBLE else View.GONE,
                )
                if (state.running) {
                    setChronometer(R.id.focus_chronometer, state.endElapsedMs, null, true)
                    setChronometerCountDown(R.id.focus_chronometer, true)
                    setTextColor(R.id.focus_chronometer, rendered.primaryTextColor)
                    setTextViewTextSize(
                        R.id.focus_chronometer,
                        TypedValue.COMPLEX_UNIT_DIP,
                        rendered.chronoTextSp,
                    )
                }

                val togglePi = clickPi(context, ACTION_FOCUS_TOGGLE, widgetId, widgetId * 10 + 7)
                setOnClickPendingIntent(R.id.btn_focus_toggle, togglePi)
                if (rendered.isCircle || rendered.touchIsVertical) {
                    setOnClickPendingIntent(R.id.btn_focus_toggle_alt, togglePi)
                }
                setOnClickPendingIntent(
                    R.id.btn_focus_reset,
                    clickPi(context, ACTION_FOCUS_RESET, widgetId, widgetId * 10 + 8),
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
                Intent(context, FocusTimerActionReceiver::class.java).apply {
                    this.action = action
                    putExtra(EXTRA_WIDGET_ID, widgetId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

class FocusTimerWidgetProvider : BaseFocusTimerWidgetProvider(WidgetThemeStyle.COLOR)

class FocusTimerMonochromeWidgetProvider :
    BaseFocusTimerWidgetProvider(WidgetThemeStyle.MONOCHROME)

class FocusTimerMaterialYouWidgetProvider :
    BaseFocusTimerWidgetProvider(WidgetThemeStyle.MATERIAL_YOU)

class FocusTimerLiquidGlassWidgetProvider :
    BaseFocusTimerWidgetProvider(WidgetThemeStyle.LIQUID_GLASS)
