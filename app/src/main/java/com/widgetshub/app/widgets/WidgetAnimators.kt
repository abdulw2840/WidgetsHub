package com.widgetshub.app.widgets

import android.os.SystemClock
import android.view.animation.Interpolator
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay

/**
 * Wall-clock-paced RemoteViews animation driver.
 * Prevents frame piling if AppWidgetManager IPC stalls briefly and guarantees crisp landing on t = 1f.
 */
object WidgetAnimators {

    suspend fun animateTimeline(
        durationMs: Long,
        frameIntervalMs: Long = 36L,
        interpolator: Interpolator? = null,
        onFrame: suspend (rawT: Float, easedT: Float) -> Unit,
    ) {
        val startMs = SystemClock.uptimeMillis()
        while (true) {
            val nowMs = SystemClock.uptimeMillis()
            val rawT = if (durationMs <= 0L) {
                1f
            } else {
                ((nowMs - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            }
            val easedT = interpolator?.getInterpolation(rawT) ?: rawT
            onFrame(rawT, easedT)
            if (rawT >= 1f) break
            val frameCost = SystemClock.uptimeMillis() - nowMs
            val sleepMs = (frameIntervalMs - frameCost).coerceAtLeast(8L)
            delay(sleepMs)
        }
    }

    suspend fun animateWhileDeferred(
        deferred: Deferred<*>,
        maxWaitMs: Long,
        minVisualMs: Long = 280L,
        frameIntervalMs: Long = 40L,
        onFrame: suspend (elapsedMs: Long, step: Int) -> Unit,
    ) {
        val startMs = SystemClock.uptimeMillis()
        var step = 0
        while (true) {
            val frameStart = SystemClock.uptimeMillis()
            val elapsed = frameStart - startMs
            val done = deferred.isCompleted && elapsed >= minVisualMs
            if (done || elapsed >= maxWaitMs) break

            onFrame(elapsed, step)
            step++

            val frameCost = SystemClock.uptimeMillis() - frameStart
            val sleepMs = (frameIntervalMs - frameCost).coerceAtLeast(10L)
            delay(sleepMs)
        }
    }
}
