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
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.google.android.material.color.DynamicColors
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.boost.BaseBoostWidgetProvider
import com.widgetshub.app.widgets.clock.ClockWidgetProvider
import com.widgetshub.app.widgets.focus.BaseFocusTimerWidgetProvider
import com.widgetshub.app.widgets.ringer.BaseRingerModeWidgetProvider
import com.widgetshub.app.widgets.ringer.RingerModeController
import com.widgetshub.app.widgets.toggles.BaseQuickTogglesWidgetProvider
import com.widgetshub.app.widgets.toggles.QuickTogglesController
import com.widgetshub.app.widgets.vitals.BaseVitalsWidgetProvider
import com.widgetshub.app.widgets.vitals.VitalsController
import com.widgetshub.app.widgets.weather.WeatherWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Registers runtime listeners for live ringer, torch, power, battery, screen-on System Info,
 * light/dark, and Monet wallpaper updates while the process is active, and keeps JobScheduler
 * and non-wakeup alarms armed.
 */
class WidgetsHubApp : Application() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var vitalsTickerJob: Job? = null

    private fun isScreenInteractive(): Boolean =
        runCatching { getSystemService(PowerManager::class.java)?.isInteractive }.getOrNull() ?: true

    private fun refreshAllVisualWidgets() {
        WidgetRenderExecutor.launchRender {
            if (!RingerModeController.isAnimating()) {
                BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
            }
            WeatherWidgetUpdater.renderAllCached(applicationContext)
            BaseBoostWidgetProvider.updateAllActive(applicationContext)
            BaseVitalsWidgetProvider.updateAllActive(applicationContext)
            if (!QuickTogglesController.isAnimating()) {
                BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
            }
            BaseFocusTimerWidgetProvider.updateAllActive(applicationContext)
            ClockWidgetProvider.updateAll(applicationContext)
        }
    }

    private fun startVitalsTickerIfNeeded() {
        if (vitalsTickerJob?.isActive == true) return
        if (!isScreenInteractive()) return
        if (!BaseVitalsWidgetProvider.hasAnyActiveWidgets(applicationContext)) return
        vitalsTickerJob = appScope.launch {
            while (isActive) {
                delay(VITALS_LIVE_INTERVAL_MS)
                if (!isScreenInteractive() || !BaseVitalsWidgetProvider.hasAnyActiveWidgets(applicationContext)) {
                    break
                }
                VitalsController.updateIfChanged(
                    context = applicationContext,
                    minIntervalMs = 5_000L,
                    allowLiveRootIfBound = true,
                )
            }
            vitalsTickerJob = null
        }
    }

    private fun stopVitalsTicker() {
        vitalsTickerJob?.cancel()
        vitalsTickerJob = null
    }

    private val systemChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    // Never stomp on an active tap slide animation; the controller commits final state.
                    if (!RingerModeController.isAnimating()) {
                        WidgetRenderExecutor.launchRender {
                            BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
                        }
                    }
                }

                Intent.ACTION_BATTERY_CHANGED -> {
                    if (isScreenInteractive() && BaseVitalsWidgetProvider.hasAnyActiveWidgets(applicationContext)) {
                        appScope.launch {
                            VitalsController.updateIfChanged(applicationContext, minIntervalMs = 3_000L)
                        }
                    }
                }

                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_SCREEN_ON -> {
                    WidgetRenderExecutor.launchRender {
                        if (!RingerModeController.isAnimating()) {
                            BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
                        }
                        BaseVitalsWidgetProvider.updateAllActive(applicationContext)
                        BaseBoostWidgetProvider.updateAllActive(applicationContext)
                        if (!QuickTogglesController.isAnimating()) {
                            BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
                        }
                        BaseFocusTimerWidgetProvider.updateAllActive(applicationContext)
                        ClockWidgetProvider.updateAll(applicationContext)
                    }
                    startVitalsTickerIfNeeded()
                }

                Intent.ACTION_SCREEN_OFF -> stopVitalsTicker()

                Intent.ACTION_TIME_TICK -> {
                    WidgetRenderExecutor.launchRender {
                        ClockWidgetProvider.updateAll(applicationContext)
                    }
                    if (isScreenInteractive()) {
                        appScope.launch {
                            VitalsController.updateIfChanged(
                                context = applicationContext,
                                minIntervalMs = 2_000L,
                                allowLiveRootIfBound = true,
                            )
                        }
                        startVitalsTickerIfNeeded()
                    }
                }

                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED -> {
                    WidgetRenderExecutor.launchRender {
                        ClockWidgetProvider.updateAll(applicationContext)
                    }
                }

                Intent.ACTION_CONFIGURATION_CHANGED -> {
                    com.widgetshub.app.widgets.WidgetCanvasUtils.invalidateWallpaperHintCache()
                    refreshAllVisualWidgets()
                }
            }
        }
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (WidgetPrefs.isTorchCachedOn(applicationContext) != enabled) {
                WidgetPrefs.setTorchCachedOn(applicationContext, enabled)
                if (!QuickTogglesController.isAnimating() &&
                    BaseQuickTogglesWidgetProvider.hasAnyActiveWidgets(applicationContext)
                ) {
                    WidgetRenderExecutor.launchRender {
                        BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Material You colours for the app screens and settings sheets (Android 12+).
        DynamicColors.applyToActivitiesIfAvailable(this)
        val filter = IntentFilter().apply {
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            systemChangeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        runCatching {
            getSystemService(CameraManager::class.java)
                ?.registerTorchCallback(torchCallback, mainHandler)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                WallpaperManager.getInstance(this).addOnColorsChangedListener(
                    { _, _ ->
                        com.widgetshub.app.widgets.WidgetCanvasUtils.invalidateWallpaperHintCache()
                        refreshAllVisualWidgets()
                    },
                    mainHandler,
                )
            }
        }
        WidgetSyncJobService.ensureAllScheduled(this)
        ClockWidgetProvider.syncMinuteTickSchedule(this)
        BaseVitalsWidgetProvider.syncLiveSchedule(this)
        refreshAllVisualWidgets()
        startVitalsTickerIfNeeded()
        WidgetRenderExecutor.launchRender {
            com.widgetshub.app.ui.LauncherIcon.reconcile(applicationContext)
            com.widgetshub.app.ui.WidgetPreviewPublisher.publishIfNeeded(applicationContext)
        }
    }

    companion object {
        private const val VITALS_LIVE_INTERVAL_MS = 10_000L
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
