package com.widgetshub.app.widgets

import android.os.SystemClock
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay

/**
 * Wall-clock-paced RemoteViews animation driver.
 * Uses realistic Binder frame pacing (~22fps) so launcher queues never pile up or stutter,
 * and guarantees crisp landing on t = 1f.
 */
object WidgetAnimators {

    /** Material 3 Emphasized Decelerate curve: brisk takeoff, velvety zero-slam settle. */
    val EMPHASIZED_DECEL: Interpolator by lazy { PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f) }

    /** Smooth symmetric ease-in-out curve for subtle pulses and state flips. */
    val STANDARD: Interpolator by lazy { PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f) }

    /** Smooth tactile press-in and release curve in [1 - depth, 1], with no single-frame snaps. */
    fun tactilePressScale(elapsedMs: Long, durationMs: Long = 200L, depth: Float = 0.028f): Float {
        if (durationMs <= 0L || elapsedMs >= durationMs) return 1f
        val t = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        return 1f - sin(t * PI).toFloat() * depth
    }

    suspend fun animateTimeline(
        durationMs: Long,
        frameIntervalMs: Long = 44L,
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
            val sleepMs = (frameIntervalMs - frameCost).coerceAtLeast(12L)
            delay(sleepMs)
        }
    }

    suspend fun animateWhileDeferred(
        deferred: Deferred<*>,
        maxWaitMs: Long,
        minVisualMs: Long = 280L,
        frameIntervalMs: Long = 48L,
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
            val sleepMs = (frameIntervalMs - frameCost).coerceAtLeast(14L)
            delay(sleepMs)
        }
    }
}
