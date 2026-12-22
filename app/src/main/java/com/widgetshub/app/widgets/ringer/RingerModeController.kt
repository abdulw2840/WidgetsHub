package com.widgetshub.app.widgets.ringer

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Switches ringer mode instantaneously between Silent (0), Vibrate (1), and Sound (2):
 * - Vibrate & Sound use native `AudioManager.ringerMode` first (< 1ms, no root IPC needed),
 *   falling back to root only if the ROM blocks the change.
 * - Silent tries live RootService Binder (~2ms) or persistent root shell `cmd audio set-ringer-mode`
 *   (~10ms, avoiding background `RootService.bind()` hangs on Android 15/16 + KernelSU), and falls
 *   back to DND Policy Access when granted.
 * Commits a single active-orientation RemoteViews immediately (no multi-frame 0.9MB Binder storm).
 */
object RingerModeController {

    const val INDEX_SILENT = 0
    const val INDEX_VIBRATE = 1
    const val INDEX_SOUND = 2

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val animGen = AtomicLong(0L)
    private var activeJob: Job? = null

    @Volatile
    private var animating: Boolean = false

    @Volatile
    private var lastCommittedIndex: Int = -1

    @Volatile
    private var lastCommittedElapsedMs: Long = 0L

    fun isAnimating(): Boolean = animating

    /** True when the given mode was just committed by our own tap (suppresses redundant JobScheduler redraw). */
    fun wasJustApplied(index: Int): Boolean {
        val elapsed = SystemClock.elapsedRealtime() - lastCommittedElapsedMs
        return index == lastCommittedIndex && elapsed in 0L..2_000L
    }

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
        @Suppress("UNUSED_PARAMETER") targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        val startIndex = getCurrentIndex(app)
        val clamped = targetIndex.coerceIn(0, 2)
        val gen = animGen.incrementAndGet()
        animating = true

        WidgetHaptics.tap(app, strong = clamped != startIndex)

        activeJob?.cancel()
        activeJob = controllerScope.launch {
            var committed = false
            try {
                val targetMode = indexToRingerMode(clamped)
                // Instant native fast path for Vibrate & Sound (< 1ms, no thread hop or root wait).
                val result = if (targetMode != AudioManager.RINGER_MODE_SILENT) {
                    applyFastNonSilent(app, targetMode)
                } else {
                    withTimeoutOrNull(3_200L) {
                        applyRingerMode(app, targetMode)
                    } ?: ApplyResult(
                        succeeded = false,
                        actualMode = indexToRingerMode(getCurrentIndex(app)),
                        needsDndOrRootPrompt = true,
                    )
                }

                if (gen != animGen.get()) return@launch
                val actualIndex = ringerModeToIndex(result.actualMode)
                lastCommittedIndex = actualIndex
                lastCommittedElapsedMs = SystemClock.elapsedRealtime()

                // Single crisp active-orientation RemoteViews commit (cuts Binder traffic ~16x vs 7x dual-size frames).
                WidgetRenderExecutor.runRender {
                    BaseRingerModeWidgetProvider.updateAllActive(
                        context = app,
                        overrideIndex = actualIndex,
                        thumbPos = actualIndex.toFloat(),
                        thumbScale = 1f,
                        iconAnimProgress = 1f,
                        onlyActiveOrientation = true,
                    )
                }
                committed = true

                if (!result.succeeded && result.needsDndOrRootPrompt) {
                    Toast.makeText(app, R.string.ringer_root_unavailable, Toast.LENGTH_SHORT).show()
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (gen == animGen.get()) {
                    animating = false
                    if (!committed) {
                        withContext(NonCancellable) {
                            runCatching {
                                val actualIndex = getCurrentIndex(app)
                                lastCommittedIndex = actualIndex
                                lastCommittedElapsedMs = SystemClock.elapsedRealtime()
                                WidgetRenderExecutor.runRender {
                                    BaseRingerModeWidgetProvider.updateAllActive(
                                        context = app,
                                        overrideIndex = actualIndex,
                                        onlyActiveOrientation = true,
                                    )
                                }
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

    private suspend fun applyFastNonSilent(context: Context, targetMode: Int): ApplyResult {
        val am = context.getSystemService(AudioManager::class.java)
            ?: return ApplyResult(false, AudioManager.RINGER_MODE_NORMAL, false)
        if (am.ringerMode == targetMode) {
            return ApplyResult(true, targetMode, false)
        }
        runCatching { am.ringerMode = targetMode }
        if (am.ringerMode == targetMode) {
            return ApplyResult(true, targetMode, false)
        }
        // Fallback through root only if the ROM blocked direct AudioManager.setRingerMode.
        return applyRingerMode(context, targetMode)
    }

    private suspend fun applyRingerMode(context: Context, targetMode: Int): ApplyResult {
        val am = context.getSystemService(AudioManager::class.java)
            ?: return ApplyResult(false, AudioManager.RINGER_MODE_NORMAL, false)

        if (am.ringerMode == targetMode) {
            return ApplyResult(true, targetMode, false)
        }

        // Fast non-root path for Vibrate & Sound.
        if (targetMode != AudioManager.RINGER_MODE_SILENT) {
            runCatching { am.ringerMode = targetMode }
            if (am.ringerMode == targetMode) {
                return ApplyResult(true, targetMode, false)
            }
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
                if (am.ringerMode != targetMode) delay(25L)
                val nowMode = am.ringerMode
                if (nowMode == targetMode) {
                    return ApplyResult(true, nowMode, false)
                }
            }
            if (am.ringerMode == targetMode) {
                return ApplyResult(true, targetMode, false)
            }
        }

        if (targetMode != AudioManager.RINGER_MODE_SILENT) {
            return ApplyResult(am.ringerMode == targetMode, am.ringerMode, false)
        }

        // Non-root DND Policy Access path for Silent (avoids blocked AudioHardening reflection).
        if (hasDndPolicy) {
            runCatching { am.ringerMode = AudioManager.RINGER_MODE_SILENT }
            if (am.ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return ApplyResult(true, am.ringerMode, false)
            }
        }

        // Legacy reflective fallback only when neither root nor DND policy access succeeded.
        if (tryInProcessInternalMode(am, AudioManager.RINGER_MODE_SILENT) &&
            !isZenModeEnabled(context) &&
            am.ringerMode == AudioManager.RINGER_MODE_SILENT
        ) {
            return ApplyResult(true, am.ringerMode, false)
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
