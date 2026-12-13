package com.widgetshub.app.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.Settings
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.boost.BaseBoostWidgetProvider
import com.widgetshub.app.widgets.ringer.BaseRingerModeWidgetProvider
import com.widgetshub.app.widgets.toggles.BaseQuickTogglesWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Notification-free background sync:
 * - [JOB_RINGER_URI]: wakes on mode_ringer / zen_mode changes for live Ringer pills.
 * - [JOB_WEATHER_PERIODIC]: periodic Open-Meteo weather refresh.
 * - [JOB_BOOST_CALM_RESET]: one-shot calm state transition so "Freed XXX MB" cleanly reverts.
 * - [JOB_TOGGLES_URI]: wakes on accelerometer_rotation / screen_off_timeout changes.
 */
class WidgetSyncJobService : JobService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartJob(params: JobParameters): Boolean {
        return when (params.jobId) {
            JOB_RINGER_URI -> {
                ensureRingerSyncScheduled(applicationContext)
                serviceScope.launch {
                    WidgetRenderExecutor.runRender {
                        BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
                    }
                    jobFinished(params, false)
                }
                true
            }

            JOB_TOGGLES_URI -> {
                syncTogglesSchedule(applicationContext)
                serviceScope.launch {
                    WidgetRenderExecutor.runRender {
                        BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
                    }
                    jobFinished(params, false)
                }
                true
            }

            JOB_BOOST_CALM_RESET -> {
                WidgetPrefs.clearBoostCelebration(applicationContext)
                serviceScope.launch {
                    WidgetRenderExecutor.runRender {
                        BaseBoostWidgetProvider.updateAllActive(applicationContext, isCleaning = false)
                    }
                    jobFinished(params, false)
                }
                true
            }

            JOB_WEATHER_PERIODIC -> {
                serviceScope.launch {
                    WeatherWidgetUpdater.refreshAll(applicationContext, forceFetch = true)
                    jobFinished(params, false)
                }
                true
            }

            else -> false
        }
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_RINGER_URI = 1001
        private const val JOB_WEATHER_PERIODIC = 1002
        private const val JOB_BOOST_CALM_RESET = 1003
        private const val JOB_TOGGLES_URI = 1004

        fun ensureRingerSyncScheduled(context: Context) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
            if (!BaseRingerModeWidgetProvider.hasAnyActiveWidgets(app)) {
                scheduler.cancel(JOB_RINGER_URI)
                return
            }

            val builder = JobInfo.Builder(
                JOB_RINGER_URI,
                ComponentName(app, WidgetSyncJobService::class.java),
            )
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        Settings.Global.getUriFor("mode_ringer"),
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                    ),
                )
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        Settings.System.getUriFor("mode_ringer"),
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                    ),
                )
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        Uri.withAppendedPath(Settings.Global.CONTENT_URI, "zen_mode"),
                        0,
                    ),
                )
                .setTriggerContentUpdateDelay(50L)
                .setTriggerContentMaxDelay(300L)

            scheduler.schedule(builder.build())
        }

        fun syncTogglesSchedule(context: Context) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
            if (!BaseQuickTogglesWidgetProvider.hasAnyActiveWidgets(app)) {
                scheduler.cancel(JOB_TOGGLES_URI)
                return
            }

            val builder = JobInfo.Builder(
                JOB_TOGGLES_URI,
                ComponentName(app, WidgetSyncJobService::class.java),
            )
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION),
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                    ),
                )
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        Settings.System.getUriFor(Settings.System.SCREEN_OFF_TIMEOUT),
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                    ),
                )
                .setTriggerContentUpdateDelay(60L)
                .setTriggerContentMaxDelay(350L)

            scheduler.schedule(builder.build())
        }

        fun scheduleBoostCalmReset(context: Context, delayMs: Long = 4200L) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
            scheduler.cancel(JOB_BOOST_CALM_RESET)
            val job = JobInfo.Builder(
                JOB_BOOST_CALM_RESET,
                ComponentName(app, WidgetSyncJobService::class.java),
            )
                .setMinimumLatency(delayMs.coerceAtLeast(1000L))
                .setOverrideDeadline(delayMs.coerceAtLeast(1000L) + 1500L)
                .build()
            scheduler.schedule(job)
        }

        fun syncWeatherSchedule(context: Context) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
            val intervalMinutes = WidgetPrefs.getWeatherRefreshMinutes(app)
            val city = WidgetPrefs.getWeatherCity(app)
            if (!WeatherWidgetUpdater.hasAnyActiveWidgets(app) || intervalMinutes <= 0 || city.isEmpty()) {
                scheduler.cancel(JOB_WEATHER_PERIODIC)
                return
            }

            val intervalMs = (intervalMinutes * 60_000L).coerceAtLeast(15 * 60_000L)
            val job = JobInfo.Builder(
                JOB_WEATHER_PERIODIC,
                ComponentName(app, WidgetSyncJobService::class.java),
            )
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(intervalMs)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        }
    }
}
