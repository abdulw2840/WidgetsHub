package com.widgetshub.app.widgets.vitals

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.widgetshub.app.WidgetsHubApp
import kotlinx.coroutines.launch

/**
 * Unexported receiver refreshing System Vitals telemetry:
 * - [BaseVitalsWidgetProvider.ACTION_REFRESH_VITALS]: animated manual tap refresh
 * - [BaseVitalsWidgetProvider.ACTION_VITALS_TICK]: lightweight non-wakeup RTC refresh heartbeat
 */
class VitalsActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            BaseVitalsWidgetProvider.ACTION_REFRESH_VITALS -> {
                val widgetId = intent.getIntExtra(
                    BaseVitalsWidgetProvider.EXTRA_WIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID,
                ).takeIf { it > 0 }
                val pendingResult = goAsync()
                VitalsController.refreshWithAnimation(app, targetWidgetId = widgetId) {
                    pendingResult.finish()
                }
            }

            BaseVitalsWidgetProvider.ACTION_VITALS_TICK -> {
                BaseVitalsWidgetProvider.syncLiveSchedule(app)
                val pendingResult = goAsync()
                WidgetsHubApp.appScope.launch {
                    try {
                        VitalsController.updateIfChanged(
                            context = app,
                            minIntervalMs = 2_000L,
                            allowLiveRootIfBound = true,
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
