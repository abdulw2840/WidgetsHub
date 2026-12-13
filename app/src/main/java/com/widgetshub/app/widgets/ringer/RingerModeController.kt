package com.widgetshub.app.widgets.ringer

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.animation.OvershootInterpolator
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Switches ringer mode seamlessly between Silent (0), Vibrate (1), and Sound (2):
 * - Rooted: calls UID-0 setRingerModeInternal (Silent without turning on Do Not Disturb).
 * - Non-root: uses AudioManager + Notification Policy access, and opens PermissionPromptActivity
 *   when DND policy access has not yet been granted.
 * Drives ~28fps wall-clock-paced spring slide animations off the Main thread.
 */
object RingerModeController {

    const val INDEX_SILENT = 0
    const val INDEX_VIBRATE = 1
    const val INDEX_SOUND = 2

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val overshoot = OvershootInterpolator(1.22f)
    private var activeAnimJob: Job? = null

    fun indexToRingerMode(index: Int): Int = when (index.coerceIn(0, 2)) {
        INDEX_SILENT -> AudioManager.RINGER_MODE_SILENT
        INDEX_VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
        else -> AudioManager.RINGER_MODE_NORMAL
    }

    fun ringerModeToIndex(ringerMode: Int): Int = when (ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> INDEX_SILENT
        AudioManager.RINGER_MODE_VIBRATE -> INDEX_VIBRATE
        else -> INDEX_SOUND
    }

    fun getCurrentIndex(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java) ?: return INDEX_SOUND
        return ringerModeToIndex(am.ringerMode)
    }

    fun applyWithAnimation(
        context: Context,
        targetIndex: Int,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        val startIndex = getCurrentIndex(app)
        val clamped = targetIndex.coerceIn(0, 2)
        WidgetHaptics.tap(app, strong = clamped != startIndex)

        activeAnimJob?.cancel()
        activeAnimJob = controllerScope.launch {
            try {
                val applyDeferred = async(Dispatchers.IO) {
                    applyRingerMode(app, indexToRingerMode(clamped))
                }

                val startPos = startIndex.toFloat()
                val endPos = clamped.toFloat()
                // Smooth 260ms wall-clock spring puck slide + squash-pop curve (~28fps)
                WidgetAnimators.animateTimeline(
                    durationMs = 260L,
                    frameIntervalMs = 34L,
                    interpolator = overshoot,
                ) { rawT, easedT ->
                    val pos = startPos + (endPos - startPos) * easedT
                    val scale = 1f + sin(rawT * PI).toFloat() * 0.085f
                    WidgetRenderExecutor.runRender {
                        BaseRingerModeWidgetProvider.updateAllActive(
                            context = app,
                            overrideIndex = clamped,
                            thumbPos = pos,
                            thumbScale = scale,
                            iconAnimProgress = rawT,
                            maxDimPx = if (rawT < 1f) 700 else 960,
                        )
                    }
                }

                val result = applyDeferred.await()
                val actualIndex = ringerModeToIndex(result.actualMode)
                if (actualIndex != clamped) {
                    WidgetRenderExecutor.runRender {
                        BaseRingerModeWidgetProvider.updateAllActive(
                            context = app,
                            overrideIndex = actualIndex,
                            thumbPos = actualIndex.toFloat(),
                            thumbScale = 1f,
                            iconAnimProgress = 1f,
                        )
                    }
                }
                if (!result.succeeded && result.needsDndOrRootPrompt) {
                    runCatching {
                        app.startActivity(
                            PermissionPromptActivity.createIntent(
                                app,
                                PermissionPromptActivity.MODE_RINGER_DND,
                            ),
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

    private data class ApplyResult(
        val succeeded: Boolean,
        val actualMode: Int,
        val needsDndOrRootPrompt: Boolean,
    )

    private suspend fun applyRingerMode(context: Context, targetMode: Int): ApplyResult {
        val am = context.getSystemService(AudioManager::class.java)
            ?: return ApplyResult(false, AudioManager.RINGER_MODE_NORMAL, false)

        if (am.ringerMode == targetMode) {
            return ApplyResult(true, targetMode, false)
        }

        val rootManager = RootRingerManager.get(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val hasDndPolicy = nm?.isNotificationPolicyAccessGranted == true
        val cachedRoot = rootManager.getCachedRootState()

        val shouldTryRoot = WidgetPrefs.wasRootKnownGranted(context) ||
            cachedRoot == true ||
            (cachedRoot == null && !rootManager.isSessionRootDenied() && targetMode == AudioManager.RINGER_MODE_SILENT && !hasDndPolicy)

        if (shouldTryRoot) {
            val applied = rootManager.setRingerModeInternal(targetMode)
            if (applied) {
                if (am.ringerMode != targetMode) delay(35L)
                return ApplyResult(true, am.ringerMode, false)
            }
            if (am.ringerMode == targetMode) {
                return ApplyResult(true, targetMode, false)
            }
        }

        // Non-root safe path for Vibrate & Sound.
        if (targetMode != AudioManager.RINGER_MODE_SILENT) {
            runCatching { am.ringerMode = targetMode }
            return ApplyResult(am.ringerMode == targetMode, am.ringerMode, false)
        }

        // Non-root Silent path via reflective internal method (if ROM allows).
        if (tryInProcessInternalMode(am, AudioManager.RINGER_MODE_SILENT) &&
            !isZenModeEnabled(context) &&
            am.ringerMode == AudioManager.RINGER_MODE_SILENT
        ) {
            return ApplyResult(true, am.ringerMode, false)
        }

        // Non-root DND Policy Access path: allow Silent cleanly once user granted DND access.
        if (hasDndPolicy) {
            runCatching { am.ringerMode = AudioManager.RINGER_MODE_SILENT }
            if (am.ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return ApplyResult(true, am.ringerMode, false)
            }
        }

        return ApplyResult(
            succeeded = false,
            actualMode = am.ringerMode,
            needsDndOrRootPrompt = true,
        )
    }

    private fun tryInProcessInternalMode(am: AudioManager, mode: Int): Boolean {
        return try {
            val method = AudioManager::class.java.getMethod(
                "setRingerModeInternal",
                Int::class.javaPrimitiveType,
            )
            method.invoke(am, mode)
            am.ringerMode == mode
        } catch (_: Throwable) {
            false
        }
    }

    private fun isZenModeEnabled(context: Context): Boolean {
        return try {
            Settings.Global.getInt(context.contentResolver, "zen_mode", 0) != 0
        } catch (_: Throwable) {
            false
        }
    }
}
