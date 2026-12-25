package com.widgetshub.app.widgets.focus

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Unexported receiver driving Focus Timer start/pause, reset/skip, minute ticks and completion. */
class FocusTimerActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val widgetId = intent.getIntExtra(
            BaseFocusTimerWidgetProvider.EXTRA_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ).takeIf { it > 0 }
        when (intent.action) {
            BaseFocusTimerWidgetProvider.ACTION_FOCUS_TOGGLE -> {
                val pendingResult = goAsync()
                FocusTimerController.togglePlayPause(context, targetWidgetId = widgetId) {
                    pendingResult.finish()
                }
            }

            BaseFocusTimerWidgetProvider.ACTION_FOCUS_RESET -> {
                val pendingResult = goAsync()
                FocusTimerController.resetOrSkip(context, targetWidgetId = widgetId) {
                    pendingResult.finish()
                }
            }

            BaseFocusTimerWidgetProvider.ACTION_FOCUS_TICK -> FocusTimerController.handleTick(context)

            BaseFocusTimerWidgetProvider.ACTION_FOCUS_COMPLETE -> {
                val pendingResult = goAsync()
                FocusTimerController.handleTimerCompleted(context) { pendingResult.finish() }
            }
        }
    }
}
