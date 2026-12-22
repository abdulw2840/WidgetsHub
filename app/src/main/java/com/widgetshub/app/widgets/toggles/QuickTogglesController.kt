package com.widgetshub.app.widgets.toggles

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.provider.Settings
import android.widget.Toast
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Hardware control capsule driving Flashlight/Torch, Auto-Rotate lock, and 30m Caffeine screen-on.
 * - Torch works out-of-the-box with CameraManager (no CAMERA permission needed).
 * - Rotate & Caffeine use UID-0 root when granted, or WRITE_SETTINGS (routing taps directly to
 *   PermissionPromptActivity when neither is available).
 */
object QuickTogglesController {

    const val SLOT_TORCH = 0
    const val SLOT_ROTATE = 1
    const val SLOT_CAFFEINE = 2

    private const val CAFFEINE_TIMEOUT_MS = 1_800_000 // 30 minutes

    data class ToggleState(
        val torchOn: Boolean,
        val autoRotateOn: Boolean,
        val caffeineOn: Boolean,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val busy = AtomicBoolean(false)

    @Volatile
    private var animating: Boolean = false

    fun isAnimating(): Boolean = animating

    fun readState(context: Context): ToggleState {
        val rotateOn = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        }.getOrDefault(false)
        val timeoutMs = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
        }.getOrDefault(60_000)
        val caffeineOn = WidgetPrefs.isCaffeineActive(context) && timeoutMs >= CAFFEINE_TIMEOUT_MS
        if (!caffeineOn && WidgetPrefs.isCaffeineActive(context) && timeoutMs < CAFFEINE_TIMEOUT_MS) {
            WidgetPrefs.setCaffeineActive(context, false)
        }
        return ToggleState(
            torchOn = WidgetPrefs.isTorchCachedOn(context),
            autoRotateOn = rotateOn,
            caffeineOn = caffeineOn,
        )
    }

    fun toggleWithAnimation(
        context: Context,
        slot: Int,
        targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        if (!busy.compareAndSet(false, true)) {
            onFinished?.invoke()
            return
        }

        animating = true
        WidgetHaptics.tap(app, strong = true)
        val initialState = readState(app)

        scope.launch {
            try {
                val actionDeferred = async(Dispatchers.IO) {
                    withTimeoutOrNull(4_500L) {
                        executeToggle(app, slot, initialState)
                    } ?: ToggleOutcome(succeeded = false, needsWritePrompt = slot != SLOT_TORCH)
                }

                val optimisticState = when (slot) {
                    SLOT_TORCH -> initialState.copy(torchOn = !initialState.torchOn)
                    SLOT_ROTATE -> initialState.copy(autoRotateOn = !initialState.autoRotateOn)
                    else -> initialState.copy(caffeineOn = !initialState.caffeineOn)
                }

                // Brisk 260ms M3 Emphasized Decelerate pulse-in (~23fps) that never clips card borders.
                WidgetAnimators.animateTimeline(
                    durationMs = 260L,
                    frameIntervalMs = 42L,
                    interpolator = WidgetAnimators.EMPHASIZED_DECEL,
                ) { rawT, easedT ->
                    val pressScale = 1f - sin(rawT * PI).toFloat() * 0.042f
                    WidgetRenderExecutor.runRender {
                        BaseQuickTogglesWidgetProvider.updateAllActive(
                            context = app,
                            stateOverride = optimisticState,
                            animSlot = slot,
                            animProgress = rawT,
                            slotScale = pressScale,
                            iconEased = easedT,
                            onlyWidgetId = if (rawT < 1f) targetWidgetId else null,
                            onlyActiveOrientation = rawT < 1f,
                        )
                    }
                }

                val outcome = actionDeferred.await()

                if (outcome.needsWritePrompt) {
                    // Android 10+ blocks startActivity from BroadcastReceiver; inform user and let
                    // updated PendingIntents route the next tap directly to PermissionPromptActivity.
                    Toast.makeText(app, R.string.toggles_status_torch_only, Toast.LENGTH_SHORT).show()
                } else if (outcome.toastText != null) {
                    Toast.makeText(app, outcome.toastText, Toast.LENGTH_SHORT).show()
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                animating = false
                withContext(NonCancellable) {
                    runCatching {
                        WidgetRenderExecutor.runRender {
                            BaseQuickTogglesWidgetProvider.updateAllActive(app)
                        }
                    }
                }
                busy.set(false)
                onFinished?.invoke()
            }
        }
    }

    private data class ToggleOutcome(
        val succeeded: Boolean,
        val needsWritePrompt: Boolean = false,
        val toastText: String? = null,
    )

    private suspend fun executeToggle(
        context: Context,
        slot: Int,
        before: ToggleState,
    ): ToggleOutcome {
        return when (slot) {
            SLOT_TORCH -> toggleTorch(context, !before.torchOn)
            SLOT_ROTATE -> toggleAutoRotate(context, !before.autoRotateOn)
            else -> toggleCaffeine(context, !before.caffeineOn)
        }
    }

    private fun toggleTorch(context: Context, targetOn: Boolean): ToggleOutcome {
        val cm = context.getSystemService(CameraManager::class.java)
            ?: return ToggleOutcome(false, toastText = context.getString(R.string.toggles_torch_unavailable))
        val flashId = runCatching {
            cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val lens = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && lens == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull() ?: return ToggleOutcome(
            false,
            toastText = context.getString(R.string.toggles_torch_unavailable),
        )

        return try {
            cm.setTorchMode(flashId, targetOn)
            WidgetPrefs.setTorchCachedOn(context, targetOn)
            ToggleOutcome(true)
        } catch (_: Throwable) {
            ToggleOutcome(false, toastText = context.getString(R.string.toggles_torch_unavailable))
        }
    }

    private suspend fun toggleAutoRotate(context: Context, targetOn: Boolean): ToggleOutcome {
        val value = if (targetOn) 1 else 0
        val ok = writeSystemInt(context, Settings.System.ACCELEROMETER_ROTATION, value)
        return if (ok) {
            ToggleOutcome(
                succeeded = true,
                toastText = context.getString(
                    if (targetOn) R.string.toggles_rotate_on else R.string.toggles_rotate_off,
                ),
            )
        } else {
            ToggleOutcome(succeeded = false, needsWritePrompt = true)
        }
    }

    private suspend fun toggleCaffeine(context: Context, enable: Boolean): ToggleOutcome {
        if (enable) {
            val current = runCatching {
                Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
            }.getOrDefault(60_000)
            if (current in 15_000 until CAFFEINE_TIMEOUT_MS) {
                WidgetPrefs.setSavedScreenTimeoutMs(context, current)
            }
            val ok = writeSystemInt(context, Settings.System.SCREEN_OFF_TIMEOUT, CAFFEINE_TIMEOUT_MS)
            if (ok) {
                WidgetPrefs.setCaffeineActive(context, true)
                return ToggleOutcome(true, toastText = context.getString(R.string.toggles_caffeine_on))
            }
            return ToggleOutcome(false, needsWritePrompt = true)
        } else {
            val restoreMs = WidgetPrefs.getSavedScreenTimeoutMs(context).coerceIn(15_000, 600_000)
            val ok = writeSystemInt(context, Settings.System.SCREEN_OFF_TIMEOUT, restoreMs)
            if (ok) {
                WidgetPrefs.setCaffeineActive(context, false)
                return ToggleOutcome(true, toastText = context.getString(R.string.toggles_caffeine_off))
            }
            return ToggleOutcome(false, needsWritePrompt = true)
        }
    }

    private suspend fun writeSystemInt(context: Context, key: String, value: Int): Boolean {
        val rootManager = RootRingerManager.get(context)
        val cachedRoot = rootManager.getCachedRootState()
        val canTryRoot = WidgetPrefs.wasRootKnownGranted(context) || cachedRoot == true
        if (canTryRoot && rootManager.setSystemIntSetting(key, value)) {
            return true
        }
        if (Settings.System.canWrite(context)) {
            return runCatching {
                Settings.System.putInt(context.contentResolver, key, value)
            }.getOrDefault(false)
        }
        if (cachedRoot == null && !rootManager.isSessionRootDenied() && !WidgetPrefs.isTogglesWritePromptDismissed(context)) {
            if (rootManager.setSystemIntSetting(key, value)) {
                return true
            }
        }
        return false
    }
}
