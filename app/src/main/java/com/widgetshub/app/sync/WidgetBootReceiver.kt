package com.widgetshub.app.sync

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.boost.BaseBoostWidgetProvider
import com.widgetshub.app.widgets.clock.ClockWidgetProvider
import com.widgetshub.app.widgets.focus.BaseFocusTimerWidgetProvider
import com.widgetshub.app.widgets.focus.FocusTimerController
import com.widgetshub.app.widgets.mclock.AnalogMClockProvider
import com.widgetshub.app.widgets.mclock.renderMClock
import com.widgetshub.app.widgets.ringer.BaseRingerModeWidgetProvider
import com.widgetshub.app.widgets.toggles.BaseQuickTogglesWidgetProvider
import com.widgetshub.app.widgets.vitals.BaseVitalsWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherWidgetUpdater

/**
 * Restores JobScheduler content triggers, non-wakeup clock/vitals schedules, and fresh widget
 * renders after device reboot or app update.
 */
class WidgetBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val app = context.applicationContext
        val pendingResult = goAsync()
        WidgetRenderExecutor.launchRender {
            try {
                // Reconcile any elapsedRealtime-backed Focus timer invalidated by reboot.
                FocusTimerController.readState(app)
                WidgetSyncJobService.ensureAllScheduled(app)
                ClockWidgetProvider.syncMinuteTickSchedule(app)
                BaseVitalsWidgetProvider.syncLiveSchedule(app)

                BaseRingerModeWidgetProvider.updateAllActive(app)
                WeatherWidgetUpdater.renderAllCached(app)
                BaseBoostWidgetProvider.updateAllActive(app)
                BaseVitalsWidgetProvider.updateAllActive(app)
                BaseQuickTogglesWidgetProvider.updateAllActive(app)
                BaseFocusTimerWidgetProvider.updateAllActive(app)
                ClockWidgetProvider.updateAll(app)

                val mgr = AppWidgetManager.getInstance(app)
                if (mgr != null) {
                    val mclockIds = mgr.getAppWidgetIds(ComponentName(app, AnalogMClockProvider::class.java))
                    mclockIds.forEach { id -> renderMClock(app, mgr, id) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
