package com.widgetshub.app.widgets.ringer

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Unexported receiver handling explicit PendingIntent clicks from all 4 Ringer widget variants.
 */
class RingerModeActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val targetIndex = when (intent.action) {
            BaseRingerModeWidgetProvider.ACTION_SET_SILENT -> RingerModeController.INDEX_SILENT
            BaseRingerModeWidgetProvider.ACTION_SET_VIBRATE -> RingerModeController.INDEX_VIBRATE
            BaseRingerModeWidgetProvider.ACTION_SET_SOUND -> RingerModeController.INDEX_SOUND
            else -> return
        }
        val widgetId = intent.getIntExtra(
            BaseRingerModeWidgetProvider.EXTRA_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ).takeIf { it > 0 }

        val pendingResult = goAsync()
        RingerModeController.applyWithAnimation(context, targetIndex, targetWidgetId = widgetId) {
            pendingResult.finish()
        }
    }
}
