package com.widgetshub.app.widgets.focus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Unexported receiver driving Focus Timer start/pause, reset/preset cycle, and completion. */
class FocusTimerActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            BaseFocusTimerWidgetProvider.ACTION_FOCUS_TOGGLE -> {
                val pendingResult = goAsync()
                FocusTimerController.togglePlayPause(context) { pendingResult.finish() }
            }

            BaseFocusTimerWidgetProvider.ACTION_FOCUS_RESET -> {
                val pendingResult = goAsync()
                FocusTimerController.resetOrCyclePreset(context) { pendingResult.finish() }
            }

            BaseFocusTimerWidgetProvider.ACTION_FOCUS_COMPLETE -> {
                val pendingResult = goAsync()
                FocusTimerController.handleTimerCompleted(context) { pendingResult.finish() }
            }
        }
    }
}
