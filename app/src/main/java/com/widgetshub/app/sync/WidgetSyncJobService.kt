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
import com.widgetshub.app.widgets.ringer.RingerModeController
import com.widgetshub.app.widgets.toggles.BaseQuickTogglesWidgetProvider
import com.widgetshub.app.widgets.toggles.QuickTogglesController
import com.widgetshub.app.widgets.vitals.BaseVitalsWidgetProvider
import com.widgetshub.app.widgets.vitals.VitalsController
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
 * - [JOB_VITALS_PERIODIC]: persisted 15-minute fallback refresh for System Info widgets.
 */
class WidgetSyncJobService : JobService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartJob(params: JobParameters): Boolean {
        return when (params.jobId) {
            JOB_RINGER_URI -> {
                serviceScope.launch {
                    try {
                        val currentIndex = RingerModeController.getCurrentIndex(applicationContext)
                        if (!RingerModeController.isAnimating() &&
                            !RingerModeController.wasJustApplied(currentIndex)
                        ) {
                            WidgetRenderExecutor.runRender {
                                BaseRingerModeWidgetProvider.updateAllActive(applicationContext)
                            }
                        }
                    } finally {
                        // Finish before re-arming the same jobId so JobScheduler never cancels this run.
                        jobFinished(params, false)
                        ensureRingerSyncScheduled(applicationContext)
                    }
                }
                true
            }

            JOB_TOGGLES_URI -> {
                serviceScope.launch {
                    try {
                        if (!QuickTogglesController.isAnimating()) {
                            WidgetRenderExecutor.runRender {
                                BaseQuickTogglesWidgetProvider.updateAllActive(applicationContext)
                            }
                        }
                    } finally {
                        jobFinished(params, false)
                        syncTogglesSchedule(applicationContext)
                    }
                }
                true
            }

            JOB_BOOST_CALM_RESET -> {
                WidgetPrefs.clearBoostCelebration(applicationContext)
                serviceScope.launch {
                    try {
                        WidgetRenderExecutor.runRender {
                            BaseBoostWidgetProvider.updateAllActive(applicationContext, isCleaning = false)
                        }
                    } finally {
                        jobFinished(params, false)
                    }
                }
                true
            }

            JOB_WEATHER_PERIODIC -> {
                serviceScope.launch {
                    try {
                        WeatherWidgetUpdater.refreshAll(applicationContext, forceFetch = true)
                    } finally {
                        jobFinished(params, false)
                    }
                }
                true
            }

            JOB_VITALS_PERIODIC -> {
                serviceScope.launch {
                    try {
                        VitalsController.updateIfChanged(applicationContext, minIntervalMs = 0L)
                    } finally {
                        jobFinished(params, false)
                    }
                }
                true
            }

            else -> false
        }
    }

    override fun onStopJob(params: JobParameters): Boolean = when (params.jobId) {
        // TriggerContentUri jobs are re-armed explicitly after jobFinished; returning true triggers backoff.
        JOB_RINGER_URI, JOB_TOGGLES_URI -> false
        else -> true
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_RINGER_URI = 1001
        private const val JOB_WEATHER_PERIODIC = 1002
        private const val JOB_BOOST_CALM_RESET = 1003
        private const val JOB_TOGGLES_URI = 1004
        private const val JOB_VITALS_PERIODIC = 1005

        fun ensureAllScheduled(context: Context) {
            ensureRingerSyncScheduled(context)
            syncTogglesSchedule(context)
            syncWeatherSchedule(context)
            syncVitalsSchedule(context)
        }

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

        fun syncVitalsSchedule(context: Context) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
            if (!BaseVitalsWidgetProvider.hasAnyActiveWidgets(app)) {
                scheduler.cancel(JOB_VITALS_PERIODIC)
                return
            }
            if (scheduler.getPendingJob(JOB_VITALS_PERIODIC) != null) return

            val job = JobInfo.Builder(
                JOB_VITALS_PERIODIC,
                ComponentName(app, WidgetSyncJobService::class.java),
            )
                .setPeriodic(15 * 60_000L)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        }
    }
}
