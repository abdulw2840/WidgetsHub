package com.widgetshub.app.widgets.weather

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.widgetshub.app.widgets.WidgetHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Unexported receiver handling manual refresh taps from all 6 Weather widget variants. */
class WeatherActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WeatherWidgetUpdater.ACTION_REFRESH_WEATHER) return
        WidgetHaptics.tap(context)
        val pendingResult = goAsync()
        scope.launch {
            try {
                WeatherWidgetUpdater.refreshAll(
                    context = context.applicationContext,
                    forceFetch = true,
                    showToastFeedback = true,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
