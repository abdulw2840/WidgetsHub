package com.widgetshub.app.widgets.weather

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.widgetshub.app.widgets.WidgetHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Unexported receiver handling manual refresh taps from all 8 Weather widget variants. */
class WeatherActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WeatherWidgetUpdater.ACTION_REFRESH_WEATHER) return
        val widgetId = intent.getIntExtra(
            WeatherWidgetUpdater.EXTRA_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ).takeIf { it > 0 }
        WidgetHaptics.tap(context)
        val pendingResult = goAsync()
        scope.launch {
            try {
                WeatherWidgetUpdater.refreshAll(
                    context = context.applicationContext,
                    forceFetch = true,
                    showToastFeedback = true,
                    targetWidgetId = widgetId,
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
