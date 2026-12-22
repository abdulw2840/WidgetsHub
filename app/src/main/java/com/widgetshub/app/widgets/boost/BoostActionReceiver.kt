package com.widgetshub.app.widgets.boost

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Unexported receiver executing Boost & Clean when tapped on any Boost widget. */
class BoostActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BaseBoostWidgetProvider.ACTION_RUN_BOOST) return
        val widgetId = intent.getIntExtra(
            BaseBoostWidgetProvider.EXTRA_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ).takeIf { it > 0 }
        val pendingResult = goAsync()
        BoostController.runBoostWithAnimation(context, targetWidgetId = widgetId) {
            pendingResult.finish()
        }
    }
}
