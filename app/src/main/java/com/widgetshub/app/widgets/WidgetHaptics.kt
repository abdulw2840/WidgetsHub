package com.widgetshub.app.widgets

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.widgetshub.app.prefs.WidgetPrefs

/** Unified tactile haptic helper across all WidgetsHub interactions. */
object WidgetHaptics {

    fun tap(context: Context, strong: Boolean = true) {
        if (!WidgetPrefs.isRingerHapticsEnabled(context)) return
        vibrate(context, if (strong) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK, if (strong) 14L else 8L)
    }

    fun complete(context: Context) {
        if (!WidgetPrefs.isRingerHapticsEnabled(context)) return
        vibrate(context, VibrationEffect.EFFECT_HEAVY_CLICK, 18L)
    }

    private fun vibrate(context: Context, effectId: Int, fallbackMs: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            } ?: return
            if (!vibrator.hasVibrator()) return
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(effectId)
            } else {
                VibrationEffect.createOneShot(fallbackMs, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
        }
    }
}
