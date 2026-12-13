package com.widgetshub.app

import android.app.Application
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.boost.BaseBoostWidgetProvider
import com.widgetshub.app.widgets.clock.ClockWidgetProvider
import com.widgetshub.app.widgets.focus.BaseFocusTimerWidgetProvider
import com.widgetshub.app.widgets.ringer.BaseRingerModeWidgetProvider
import com.widgetshub.app.widgets.toggles.BaseQuickTogglesWidgetProvider
import com.widgetshub.app.widgets.vitals.BaseVitalsWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Registers runtime listeners for live ringer, torch, power, light/dark, and Monet wallpaper
 * updates while the process is active, and keeps JobScheduler triggers armed.
 */
class WidgetsHubApp : Application() {

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun refreshAllVisualWidgets() {
        WidgetRenderExecutor.launchRender {
            BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
            WeatherWidgetUpdater.renderAllCached(applicationContext)
            BaseBoostWidgetProvider.updateAllActive(applicationContext)
            BaseVitalsWidgetProvider.updateAllActive(applicationContext)
            BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
            BaseFocusTimerWidgetProvider.updateAllActive(applicationContext)
            ClockWidgetProvider.updateAll(applicationContext)
        }
    }

    private val systemChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    WidgetRenderExecutor.launchRender {
                        BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
                    }
                }

                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                Intent.ACTION_USER_PRESENT -> {
                    WidgetRenderExecutor.launchRender {
                        BaseVitalsWidgetProvider.updateAllActive(applicationContext)
                        ClockWidgetProvider.updateAll(applicationContext)
                    }
                }

                Intent.ACTION_TIME_TICK,
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED -> {
                    WidgetRenderExecutor.launchRender {
                        ClockWidgetProvider.updateAll(applicationContext)
                    }
                }

                Intent.ACTION_CONFIGURATION_CHANGED -> refreshAllVisualWidgets()
            }
        }
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (WidgetPrefs.isTorchCachedOn(applicationContext) != enabled) {
                WidgetPrefs.setTorchCachedOn(applicationContext, enabled)
                if (BaseQuickTogglesWidgetProvider.hasAnyActiveWidgets(applicationContext)) {
                    WidgetRenderExecutor.launchRender {
                        BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            systemChangeReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        runCatching {
            getSystemService(CameraManager::class.java)
                ?.registerTorchCallback(torchCallback, mainHandler)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                WallpaperManager.getInstance(this).addOnColorsChangedListener(
                    { _, _ -> refreshAllVisualWidgets() },
                    mainHandler,
                )
            }
        }
        WidgetSyncJobService.ensureRingerSyncScheduled(this)
        WidgetSyncJobService.syncTogglesSchedule(this)
        ClockWidgetProvider.syncMinuteTickSchedule(this)
    }

    companion object {
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
