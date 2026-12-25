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
 * Zero-drain Pomodoro controller: Focus → short break → … → long break every N rounds.
 * The countdown text is a live Chronometer; the ring is redrawn once a minute by a
 * non-wakeup alarm, and the phase ends with a single inexact wakeup alarm.
 */
object FocusTimerController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var animJob: Job? = null

    data class FocusState(
        val running: Boolean,
        val endElapsedMs: Long,
        val remainingMs: Long,
        val totalMs: Long,
        val phase: Int,
        val cyclePos: Int,
        val rounds: Int,
        val todayCount: Int,
        val todayFocusMs: Long,
        val presetMinutes: Int,
    ) {
        val isBreakPhase: Boolean get() = phase != WidgetPrefs.FOCUS_PHASE_FOCUS
        val completedSessions: Int get() = todayCount

        /** True when the phase has started (running or paused part-way). */
        val isInProgress: Boolean get() = running || remainingMs < totalMs - 1_000L
    }

    internal fun isRemainingElapsedValid(leftMs: Long, totalMs: Long): Boolean =
        leftMs > 0L && leftMs <= totalMs + 5_000L

    fun readState(context: Context): FocusState {
        val app = context.applicationContext
        val phase = WidgetPrefs.getFocusPhase(app)
        val minutes = WidgetPrefs.getFocusPhaseMinutes(app, phase)
        val totalMs = minutes * 60_000L
        val rounds = WidgetPrefs.getFocusRounds(app)
        val cyclePos = WidgetPrefs.getFocusCyclePos(app).coerceAtMost(rounds)
        var running = WidgetPrefs.isFocusRunning(app)
        var endElapsed = WidgetPrefs.getFocusEndElapsedMs(app)
        val stored = WidgetPrefs.getFocusRemainingMs(app)
        var remaining = if (stored in 1..totalMs) stored else totalMs

        if (running) {
            val left = endElapsed - SystemClock.elapsedRealtime()
            // Guard against reboot resetting elapsedRealtime below the persisted endElapsedMs.
            if (!isRemainingElapsedValid(left, totalMs)) {
                running = false
                endElapsed = 0L
                remaining = totalMs
                cancelAlarms(app)
                WidgetPrefs.saveFocusState(app, false, 0L, totalMs, phase, cyclePos)
            } else {
                remaining = left
            }
        }
        return FocusState(
            running = running,
            endElapsedMs = endElapsed,
            remainingMs = remaining,
            totalMs = totalMs,
            phase = phase,
            cyclePos = cyclePos,
            rounds = rounds,
            todayCount = WidgetPrefs.getFocusTodayCount(app),
            todayFocusMs = WidgetPrefs.getFocusTodayMs(app),
            presetMinutes = minutes,
        )
    }

    fun formatDuration(ms: Long): String {
        val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun phaseLabelRes(phase: Int): Int = when (phase) {
        WidgetPrefs.FOCUS_PHASE_SHORT_BREAK -> R.string.focus_phase_short
        WidgetPrefs.FOCUS_PHASE_LONG_BREAK -> R.string.focus_phase_long
        else -> R.string.focus_phase_focus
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
            cancelAlarms(app)
            WidgetPrefs.saveFocusState(app, false, 0L, left, st.phase, st.cyclePos)
            isNowRunning = false
        } else {
            startPhase(app, st.phase, st.cyclePos, st.remainingMs.takeIf { it >= 1_000L } ?: st.totalMs)
            isNowRunning = true
        }
        // Avoid scaling the card behind the stationary Chronometer overlay while running.
        animateRipple(app, scaleCard = !isNowRunning, targetWidgetId = targetWidgetId, onFinished = onFinished)
    }

    /** Resets a started phase; on an untouched phase it skips ahead to the next one. */
    fun resetOrSkip(
        context: Context,
        targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        val st = readState(app)
        WidgetHaptics.tap(app, strong = false)
        cancelAlarms(app)

        if (st.isInProgress) {
            WidgetPrefs.saveFocusState(app, false, 0L, st.totalMs, st.phase, st.cyclePos)
        } else {
            val (nextPhase, nextPos) = when (st.phase) {
                WidgetPrefs.FOCUS_PHASE_FOCUS ->
                    if (st.cyclePos + 1 >= st.rounds) {
                        WidgetPrefs.FOCUS_PHASE_LONG_BREAK to st.cyclePos
                    } else {
                        WidgetPrefs.FOCUS_PHASE_SHORT_BREAK to st.cyclePos
                    }
                WidgetPrefs.FOCUS_PHASE_LONG_BREAK -> WidgetPrefs.FOCUS_PHASE_FOCUS to 0
                else -> WidgetPrefs.FOCUS_PHASE_FOCUS to st.cyclePos
            }
            val nextMs = WidgetPrefs.getFocusPhaseMinutes(app, nextPhase) * 60_000L
            WidgetPrefs.saveFocusState(app, false, 0L, nextMs, nextPhase, nextPos)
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

        val phase = WidgetPrefs.getFocusPhase(app)
        val rounds = WidgetPrefs.getFocusRounds(app)
        val cyclePos = WidgetPrefs.getFocusCyclePos(app)
        val nextPhase: Int
        val nextPos: Int
        val message: String
        when (phase) {
            WidgetPrefs.FOCUS_PHASE_FOCUS -> {
                WidgetPrefs.addFocusToday(app, WidgetPrefs.getFocusLengthMin(app) * 60_000L)
                nextPos = (cyclePos + 1).coerceAtMost(rounds)
                if (nextPos >= rounds) {
                    nextPhase = WidgetPrefs.FOCUS_PHASE_LONG_BREAK
                    message = app.getString(R.string.focus_done_long, WidgetPrefs.getFocusLongBreakMin(app))
                } else {
                    nextPhase = WidgetPrefs.FOCUS_PHASE_SHORT_BREAK
                    message = app.getString(R.string.focus_done_short, WidgetPrefs.getFocusShortBreakMin(app))
                }
            }
            WidgetPrefs.FOCUS_PHASE_LONG_BREAK -> {
                nextPhase = WidgetPrefs.FOCUS_PHASE_FOCUS
                nextPos = 0
                message = app.getString(R.string.focus_break_over)
            }
            else -> {
                nextPhase = WidgetPrefs.FOCUS_PHASE_FOCUS
                nextPos = cyclePos
                message = app.getString(R.string.focus_break_over)
            }
        }

        val nextMs = WidgetPrefs.getFocusPhaseMinutes(app, nextPhase) * 60_000L
        cancelAlarms(app)
        if (WidgetPrefs.isFocusAutoStart(app)) {
            startPhase(app, nextPhase, nextPos, nextMs)
        } else {
            WidgetPrefs.saveFocusState(app, false, 0L, nextMs, nextPhase, nextPos)
        }
        WidgetHaptics.complete(app)
        Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        animateRipple(app, scaleCard = true, targetWidgetId = null, onFinished = onFinished)
    }

    /** Called once a minute (non-wakeup) while running so the ring keeps up with the countdown. */
    fun handleTick(context: Context) {
        val app = context.applicationContext
        val st = readState(app)
        if (!st.running) return
        WidgetRenderExecutor.launchRender {
            BaseFocusTimerWidgetProvider.updateAllActive(app)
        }
        scheduleTick(app, st.endElapsedMs)
    }

    /** Applies new durations from settings; an untouched or paused phase restarts at the new length. */
    fun onPlanChanged(context: Context) {
        val app = context.applicationContext
        if (WidgetPrefs.isFocusRunning(app)) return
        val phase = WidgetPrefs.getFocusPhase(app)
        val cyclePos = WidgetPrefs.getFocusCyclePos(app).coerceAtMost(WidgetPrefs.getFocusRounds(app))
        val totalMs = WidgetPrefs.getFocusPhaseMinutes(app, phase) * 60_000L
        WidgetPrefs.saveFocusState(app, false, 0L, totalMs, phase, cyclePos)
    }

    private fun startPhase(app: Context, phase: Int, cyclePos: Int, durationMs: Long) {
        val endAt = SystemClock.elapsedRealtime() + durationMs
        WidgetPrefs.saveFocusState(app, true, endAt, durationMs, phase, cyclePos)
        scheduleCompletionAlarm(app, endAt)
        scheduleTick(app, endAt)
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
                    durationMs = 300L,
                    frameIntervalMs = 44L,
                    interpolator = WidgetAnimators.EMPHASIZED_DECEL,
                ) { rawT, _ ->
                    val pulse = if (scaleCard) 1f - sin(rawT * PI).toFloat() * 0.03f else 1f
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
        runCatching {
            am.setWindow(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsedMs,
                4_000L,
                actionPendingIntent(context, BaseFocusTimerWidgetProvider.ACTION_FOCUS_COMPLETE, 4100),
            )
        }
    }

    private fun scheduleTick(context: Context, endAtElapsedMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val next = SystemClock.elapsedRealtime() + TICK_MS
        if (next >= endAtElapsedMs - 2_000L) return
        runCatching {
            // Non-wakeup: costs nothing while the screen is off and catches up when it turns on.
            am.setWindow(
                AlarmManager.ELAPSED_REALTIME,
                next,
                5_000L,
                actionPendingIntent(context, BaseFocusTimerWidgetProvider.ACTION_FOCUS_TICK, 4101),
            )
        }
    }

    fun cancelCompletionAlarm(context: Context) = cancelAlarms(context)

    private fun cancelAlarms(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            am.cancel(actionPendingIntent(context, BaseFocusTimerWidgetProvider.ACTION_FOCUS_COMPLETE, 4100))
            am.cancel(actionPendingIntent(context, BaseFocusTimerWidgetProvider.ACTION_FOCUS_TICK, 4101))
        }
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, FocusTimerActionReceiver::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private const val TICK_MS = 60_000L
}
