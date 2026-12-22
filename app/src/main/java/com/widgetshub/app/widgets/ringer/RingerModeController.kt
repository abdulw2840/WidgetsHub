package com.widgetshub.app.widgets.ringer

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Switches ringer mode seamlessly between Silent (0), Vibrate (1), and Sound (2):
 * - Rooted: calls UID-0 setRingerModeInternal (Silent without turning on Do Not Disturb).
 * - Non-root: uses AudioManager + Notification Policy access, routing Silent taps directly to
 *   PermissionPromptActivity when DND policy access has not yet been granted.
 * Drives smooth, wall-clock-paced M3 Emphasized Decelerate puck glides without wall-slamming,
 * mid-animation broadcast stomping, or goAsync timeouts.
 */
object RingerModeController {

    const val INDEX_SILENT = 0
    const val INDEX_VIBRATE = 1
    const val INDEX_SOUND = 2

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val animGen = AtomicLong(0L)
    private var activeAnimJob: Job? = null

    @Volatile
    private var animating: Boolean = false

    @Volatile
    private var currentVisualPos: Float? = null

    fun isAnimating(): Boolean = animating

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
        targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        val actualStartIndex = getCurrentIndex(app)
        val clamped = targetIndex.coerceIn(0, 2)
        val startPos = currentVisualPos ?: actualStartIndex.toFloat()
        val endPos = clamped.toFloat()
        val gen = animGen.incrementAndGet()
        animating = true
        currentVisualPos = startPos

        WidgetHaptics.tap(app, strong = clamped != actualStartIndex)

        activeAnimJob?.cancel()
        activeAnimJob = controllerScope.launch {
            try {
                val applyDeferred = async(Dispatchers.IO) {
                    withTimeoutOrNull(4_500L) {
                        applyRingerMode(app, indexToRingerMode(clamped))
                    } ?: ApplyResult(
                        succeeded = false,
                        actualMode = indexToRingerMode(getCurrentIndex(app)),
                        needsDndOrRootPrompt = clamped == INDEX_SILENT,
                    )
                }

                // Brisk 240ms glide (~23fps) with uniform resolution and zero outer-wall clamping.
                val distance = abs(endPos - startPos)
                val durationMs = if (distance < 0.05f) 180L else 240L
                WidgetAnimators.animateTimeline(
                    durationMs = durationMs,
                    frameIntervalMs = 42L,
                    interpolator = WidgetAnimators.EMPHASIZED_DECEL,
                ) { rawT, easedT ->
                    val pos = startPos + (endPos - startPos) * easedT
                    currentVisualPos = pos
                    val scale = 1f + sin(rawT * PI).toFloat() * 0.042f
                    val onlyId = if (rawT < 1f) targetWidgetId else null
                    WidgetRenderExecutor.runRender {
                        BaseRingerModeWidgetProvider.updateAllActive(
                            context = app,
                            overrideIndex = clamped,
                            thumbPos = pos,
                            thumbScale = scale,
                            iconAnimProgress = rawT,
                            onlyWidgetId = onlyId,
                        )
                    }
                }

                val result = applyDeferred.await()
                val actualIndex = ringerModeToIndex(result.actualMode)
                if (actualIndex != clamped) {
                    // Gracefully glide back to the real hardware mode instead of snapping.
                    WidgetAnimators.animateTimeline(
                        durationMs = 190L,
                        frameIntervalMs = 42L,
                        interpolator = WidgetAnimators.EMPHASIZED_DECEL,
                    ) { rawT, easedT ->
                        val backPos = endPos + (actualIndex.toFloat() - endPos) * easedT
                        currentVisualPos = backPos
                        WidgetRenderExecutor.runRender {
                            BaseRingerModeWidgetProvider.updateAllActive(
                                context = app,
                                overrideIndex = actualIndex,
                                thumbPos = backPos,
                                thumbScale = 1f,
                                iconAnimProgress = rawT,
                                onlyWidgetId = if (rawT < 1f) targetWidgetId else null,
                            )
                        }
                    }
                }

                if (!result.succeeded && result.needsDndOrRootPrompt) {
                    // Background startActivity is blocked on Android 10+; inform user and
                    // refresh PendingIntents so the next Silent tap opens PermissionPromptActivity.
                    Toast.makeText(app, R.string.ringer_root_unavailable, Toast.LENGTH_SHORT).show()
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (gen == animGen.get()) {
                    animating = false
                    currentVisualPos = null
                    // Always commit one authoritative read from AudioManager so the widget never lies or sticks.
                    withContext(NonCancellable) {
                        runCatching {
                            WidgetRenderExecutor.runRender {
                                BaseRingerModeWidgetProvider.updateAllActive(app)
                            }
                        }
                    }
                }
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
