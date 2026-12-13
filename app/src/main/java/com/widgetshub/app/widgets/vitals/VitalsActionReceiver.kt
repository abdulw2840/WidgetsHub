package com.widgetshub.app.widgets.vitals

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Unexported receiver refreshing System Vitals telemetry with wave animation on tap. */
class VitalsActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BaseVitalsWidgetProvider.ACTION_REFRESH_VITALS) return
        val pendingResult = goAsync()
        VitalsController.refreshWithAnimation(context) {
            pendingResult.finish()
        }
    }
}
