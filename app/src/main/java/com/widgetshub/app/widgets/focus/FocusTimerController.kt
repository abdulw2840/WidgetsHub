package com.widgetshub.app.widgets.focus

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Zero-drain Pomodoro / Deep-Work Focus Timer controller.
 * Combines wall-clock SystemClock.elapsedRealtime state + AlarmManager completion window
 * + smooth Canvas orbital ripple transitions off the Main thread.
 */
object FocusTimerController {

    private val presetsMin = intArrayOf(25, 15, 5)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var animJob: Job? = null

    data class FocusState(
        val running: Boolean,
        val endElapsedMs: Long,
        val remainingMs: Long,
        val totalMs: Long,
        val isBreakPhase: Boolean,
        val completedSessions: Int,
        val presetMinutes: Int,
    )

    internal fun isRemainingElapsedValid(leftMs: Long, totalMs: Long): Boolean =
        leftMs > 0L && leftMs <= totalMs + 5_000L

    fun readState(context: Context): FocusState {
        val app = context.applicationContext
        val preset = WidgetPrefs.getFocusPresetMinutes(app)
        val totalMs = preset * 60_000L
        var running = WidgetPrefs.isFocusRunning(app)
        var endElapsed = WidgetPrefs.getFocusEndElapsedMs(app)
        var remaining = WidgetPrefs.getFocusRemainingMs(app).coerceAtLeast(0L)
        var isBreak = WidgetPrefs.isFocusBreakPhase(app)
        val completed = WidgetPrefs.getFocusCompletedSessions(app)

        if (running) {
            val now = SystemClock.elapsedRealtime()
            val left = endElapsed - now
            // Guard against reboot resetting elapsedRealtime below the persisted endElapsedMs.
            if (!isRemainingElapsedValid(left, totalMs)) {
                running = false
                endElapsed = 0L
                remaining = totalMs
                cancelCompletionAlarm(app)
                WidgetPrefs.saveFocusState(app, false, 0L, totalMs, isBreak, completed)
            } else {
                remaining = left
            }
        }
        return FocusState(
            running = running,
            endElapsedMs = endElapsed,
            remainingMs = remaining,
            totalMs = totalMs,
            isBreakPhase = isBreak,
            completedSessions = completed,
            presetMinutes = preset,
        )
    }

    fun formatDuration(ms: Long): String {
        val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun togglePlayPause(
        context: Context,
        targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        val st = readState(app)
        WidgetHaptics.tap(app, strong = true)

        val isNowRunning: Boolean
        if (st.running) {
            val left = (st.endElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(1_000L)
            cancelCompletionAlarm(app)
            WidgetPrefs.saveFocusState(app, false, 0L, left, st.isBreakPhase, st.completedSessions)
            isNowRunning = false
        } else {
            val left = st.remainingMs.takeIf { it >= 1_000L } ?: st.totalMs
            val endAt = SystemClock.elapsedRealtime() + left
            WidgetPrefs.saveFocusState(app, true, endAt, left, st.isBreakPhase, st.completedSessions)
            scheduleCompletionAlarm(app, endAt)
            isNowRunning = true
        }

        // Avoid scaling the Canvas card behind the stationary XML Chronometer overlay while running.
        animateRipple(app, scaleCard = !isNowRunning, targetWidgetId = targetWidgetId, onFinished = onFinished)
    }

    fun resetOrCyclePreset(
        context: Context,
        targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        val st = readState(app)
        WidgetHaptics.tap(app, strong = false)
        cancelCompletionAlarm(app)

        if (st.running || st.remainingMs < st.totalMs - 1000L) {
            // Reset current session cleanly
            WidgetPrefs.saveFocusState(app, false, 0L, st.totalMs, st.isBreakPhase, st.completedSessions)
        } else {
            // Already idle & full: cycle 25m -> 15m -> 5m Break
            val curIdx = presetsMin.indexOfFirst { it == st.presetMinutes }
            val nextMin = presetsMin[(curIdx + 1) % presetsMin.size]
            val nextBreak = nextMin == 5
            WidgetPrefs.setFocusPresetMinutes(app, nextMin)
            WidgetPrefs.saveFocusState(app, false, 0L, nextMin * 60_000L, nextBreak, st.completedSessions)
        }
        animateRipple(app, scaleCard = true, targetWidgetId = targetWidgetId, onFinished = onFinished)
    }

    fun handleTimerCompleted(context: Context, onFinished: (() -> Unit)? = null) {
        val app = context.applicationContext
        val running = WidgetPrefs.isFocusRunning(app)
        val endAt = WidgetPrefs.getFocusEndElapsedMs(app)
        if (!running || SystemClock.elapsedRealtime() < endAt - 1500L) {
            onFinished?.invoke()
            return
        }

        val wasBreak = WidgetPrefs.isFocusBreakPhase(app)
        val completed = WidgetPrefs.getFocusCompletedSessions(app) + if (wasBreak) 0 else 1
        val nextBreak = !wasBreak
        val nextMinutes = if (nextBreak) 5 else 25
        WidgetPrefs.setFocusPresetMinutes(app, nextMinutes)
        WidgetPrefs.saveFocusState(
            app,
            running = false,
            endElapsedMs = 0L,
            remainingMs = nextMinutes * 60_000L,
            isBreakPhase = nextBreak,
            completedSessions = completed,
        )
        WidgetHaptics.complete(app)
        Toast.makeText(
            app,
            app.getString(if (wasBreak) R.string.focus_break_done else R.string.focus_session_done),
            Toast.LENGTH_SHORT,
        ).show()

        animateRipple(app, scaleCard = true, targetWidgetId = null, onFinished = onFinished)
    }

    private fun animateRipple(
        context: Context,
        scaleCard: Boolean,
        targetWidgetId: Int?,
        onFinished: (() -> Unit)? = null,
    ) {
        animJob?.cancel()
        animJob = scope.launch {
            try {
                WidgetAnimators.animateTimeline(
                    durationMs = 280L,
                    frameIntervalMs = 44L,
                    interpolator = WidgetAnimators.EMPHASIZED_DECEL,
                ) { rawT, _ ->
                    val pulse = if (scaleCard) 1f - sin(rawT * PI).toFloat() * 0.028f else 1f
                    WidgetRenderExecutor.runRender {
                        BaseFocusTimerWidgetProvider.updateAllActive(
                            context = context,
                            haloProgress = rawT,
                            pressScale = pulse,
                            onlyWidgetId = if (rawT < 1f) targetWidgetId else null,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                onFinished?.invoke()
            }
        }
    }

    fun scheduleCompletionAlarm(context: Context, triggerAtElapsedMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = completionPendingIntent(context)
        runCatching {
            am.setWindow(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsedMs,
                4_000L,
                pi,
            )
        }
    }

    fun cancelCompletionAlarm(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(completionPendingIntent(context)) }
    }

    private fun completionPendingIntent(context: Context): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            4100,
            Intent(context, FocusTimerActionReceiver::class.java).apply {
                action = BaseFocusTimerWidgetProvider.ACTION_FOCUS_COMPLETE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
