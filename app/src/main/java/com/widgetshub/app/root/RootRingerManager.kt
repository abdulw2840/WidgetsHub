package com.widgetshub.app.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetAppearanceHelper
import com.widgetshub.app.widgets.WidgetRenderExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Manages privileged root actions for WidgetsHub:
 * - Fast persistent `Shell.cmd(...)` path for allowlisted 1-shot commands (`cmd audio`, `settings`)
 *   so background BroadcastReceivers never stall waiting on `RootService.bind()` (which can time out
 *   from background on Android 15/16 + KernelSU).
 * - Single reusable UID-0 [RootRingerService] binding with liveness checks, proper unbinding, and
 *   a cooldown window after failed binds.
 * Root is used automatically: it is checked when the app or a settings sheet opens and when
 * the user taps a root-capable widget action, and a denial is retried after a short pause, so a
 * grant made later in the root manager is picked up without any extra button.
 */
class RootRingerManager private constructor(private val appContext: Context) {

    private data class BoundConnection(
        val connection: ServiceConnection,
        val service: IRootRingerService,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val rootCheckMutex = Mutex()
    private val bindMutex = Mutex()

    @Volatile
    private var boundConnection: BoundConnection? = null

    @Volatile
    private var pendingBind: Deferred<BoundConnection>? = null

    @Volatile
    private var lastDeniedElapsedMs: Long = 0L

    @Volatile
    private var lastProbeElapsedMs: Long = 0L

    @Volatile
    private var bindCooldownUntilElapsedMs: Long = 0L

    /** Non-intrusive check: returns null if root has not been probed yet in this process. */
    fun getCachedRootState(): Boolean? = Shell.isAppGrantedRoot()

    /** True when root is known to work (live root shell or last probe succeeded). */
    fun isRootActive(): Boolean =
        Shell.isAppGrantedRoot() == true || WidgetPrefs.wasRootKnownGranted(appContext)

    /**
     * True when a root-capable action may probe `su` now. Root is picked up automatically as soon
     * as it is granted: a denied probe is retried after a short pause instead of being remembered
     * for the whole process lifetime.
     */
    fun shouldAttemptRoot(): Boolean {
        if (isRootActive()) return true
        val denied = lastDeniedElapsedMs
        return denied == 0L || SystemClock.elapsedRealtime() - denied >= RETRY_AFTER_DENIED_MS
    }

    /** True only when a UID-0 RootService binder is already connected and alive. */
    fun hasLiveService(): Boolean {
        val current = boundConnection ?: return false
        return isBinderHealthy(current.service)
    }

    /**
     * Foreground check used when the app or a widget settings sheet is opened. Probes at most
     * once every [FOREGROUND_PROBE_INTERVAL_MS] and refreshes widgets when root becomes active.
     */
    suspend fun refreshRootState(force: Boolean = false): Boolean {
        val now = SystemClock.elapsedRealtime()
        val interval = if (isRootActive()) FOREGROUND_PROBE_INTERVAL_MS else IDLE_PROBE_INTERVAL_MS
        if (!force && lastProbeElapsedMs != 0L && now - lastProbeElapsedMs < interval) {
            return isRootActive()
        }
        return requestOrCheckRoot(explicitUserProbe = true)
    }

    /**
     * Checks for root, requesting it from the root manager if needed.
     * [explicitUserProbe] = true when the user is looking at WidgetsHub (app, settings sheet,
     * permission prompt): waits longer so a root manager grant dialog can be answered.
     */
    suspend fun requestOrCheckRoot(explicitUserProbe: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            rootCheckMutex.withLock {
                val wasActive = WidgetPrefs.wasRootKnownGranted(appContext)
                if (explicitUserProbe) {
                    bindCooldownUntilElapsedMs = 0L
                }

                // Fast path: reuse an already-live root shell without blocking or closing it.
                val cached = runCatching { Shell.getCachedShell() }.getOrNull()
                if (cached != null && cached.isAlive && cached.isRoot) {
                    return@withLock markGranted(wasActive)
                }
                if (!explicitUserProbe && !shouldAttemptRoot()) {
                    return@withLock false
                }
                lastProbeElapsedMs = SystemClock.elapsedRealtime()

                // Drop a cached non-root shell so a fresh `su` request can pick up a new grant.
                if (cached != null && (!cached.isAlive || !cached.isRoot)) {
                    runCatching { cached.close() }
                }

                // Bounded shell lookup so a stalled root daemon after idle cannot trigger ANR.
                val shellTimeout = if (explicitUserProbe) 12_000L else 1_800L
                val shellResult: Boolean? = withTimeoutOrNull(shellTimeout) {
                    scope.async(Dispatchers.IO) {
                        runCatching { Shell.getShell().isRoot }.getOrDefault(false)
                    }.await()
                }
                if (shellResult == true) {
                    return@withLock markGranted(wasActive)
                }
                if (shellResult == false) {
                    runCatching { Shell.getCachedShell()?.close() }
                }

                val suResult: Boolean? = withTimeoutOrNull(2000L) {
                    probeSuDirectWithTimeout()
                }
                when (suResult) {
                    true -> markGranted(wasActive)

                    false -> {
                        lastDeniedElapsedMs = SystemClock.elapsedRealtime()
                        WidgetPrefs.setRootKnownGranted(appContext, false)
                        invalidateService(null)
                        if (wasActive) onRootStateChanged()
                        false
                    }

                    null -> {
                        if (explicitUserProbe) {
                            lastDeniedElapsedMs = SystemClock.elapsedRealtime()
                        }
                        false
                    }
                }
            }
        }

    private fun markGranted(wasActive: Boolean): Boolean {
        lastDeniedElapsedMs = 0L
        WidgetPrefs.setRootKnownGranted(appContext, true)
        if (!wasActive) onRootStateChanged()
        return true
    }

    /** Re-renders every widget so root-dependent labels and modes update right away. */
    private fun onRootStateChanged() {
        WidgetRenderExecutor.launchRender {
            WidgetAppearanceHelper.refreshAllWidgets(appContext)
        }
    }

    /** Returns true if granted, false if definitively denied/missing, null if timed out. */
    private fun probeSuDirectWithTimeout(): Boolean? {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", "id")
                .redirectErrorStream(true)
                .start()
            if (process.waitFor(1800L, TimeUnit.MILLISECONDS)) {
                process.inputStream.bufferedReader().use { it.readText() }
                process.exitValue() == 0
            } else {
                null
            }
        } catch (_: SecurityException) {
            false
        } catch (_: java.io.IOException) {
            false
        } catch (_: Throwable) {
            null
        } finally {
            runCatching {
                if (process?.isAlive == true) process.destroyForcibly()
            }
        }
    }

    /**
     * Switches ringer mode via the fastest working root backend:
     * 1. Already-connected RootService Binder (~2ms)
     * 2. Persistent libsu root shell `cmd audio set-ringer-mode` (~10ms, avoids background bind hang)
     * 3. RootService bind fallback (only when not on cooldown)
     */
    suspend fun setRingerModeInternal(mode: Int): Boolean = withContext(Dispatchers.IO) {
        val modeArg = when (mode) {
            AudioManager.RINGER_MODE_SILENT -> "SILENT"
            AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE"
            AudioManager.RINGER_MODE_NORMAL -> "NORMAL"
            else -> return@withContext false
        }

        // 1. Live Binder if already connected.
        val live = boundConnection
        if (live != null && isBinderHealthy(live.service)) {
            val ok = runCatching { live.service.setRingerModeInternal(mode) }.getOrDefault(false)
            if (ok) return@withContext true
            invalidateService(live)
        }

        // 2. Fast persistent root shell command (no app_process spawn or background broadcast).
        if (requestOrCheckRoot()) {
            val shellOk = runShellAllowlisted("cmd audio set-ringer-mode $modeArg", 1200L)
            if (shellOk) return@withContext true
        } else {
            return@withContext false
        }

        // 3. RootService fallback only if not cooling down from a recent bind timeout.
        withRootService("setRingerMode", 1400L, false) { it.setRingerModeInternal(mode) }
    }

    suspend fun cleanJunkAndBoost(): Bundle? =
        withRootService("cleanJunkAndBoost", 4200L, null) { it.cleanJunkAndBoost() }

    suspend fun readHardwareVitals(): Bundle? =
        withRootService("readHardwareVitals", 1600L, null) { it.readHardwareVitals() }

    suspend fun setSystemIntSetting(key: String, value: Int): Boolean = withContext(Dispatchers.IO) {
        val clamped = when (key) {
            "accelerometer_rotation" -> if (value == 0) 0 else 1
            "screen_off_timeout" -> value.coerceIn(15_000, 1_800_000)
            else -> return@withContext false
        }

        val live = boundConnection
        if (live != null && isBinderHealthy(live.service)) {
            val ok = runCatching { live.service.setSystemIntSetting(key, clamped) }.getOrDefault(false)
            if (ok) return@withContext true
            invalidateService(live)
        }

        if (requestOrCheckRoot()) {
            val shellOk = runShellAllowlisted("settings put system $key $clamped", 1000L)
            if (shellOk) return@withContext true
        } else {
            return@withContext false
        }

        withRootService("setSystemIntSetting", 1400L, false) {
            it.setSystemIntSetting(key, clamped)
        }
    }

    private suspend fun runShellAllowlisted(cmd: String, timeoutMs: Long): Boolean {
        return withTimeoutOrNull(timeoutMs) {
            scope.async(Dispatchers.IO) {
                runCatching {
                    val shell = Shell.getCachedShell()?.takeIf { it.isAlive && it.isRoot }
                        ?: Shell.getShell().takeIf { it.isRoot }
                        ?: return@runCatching false
                    shell.newJob().add(cmd).exec().isSuccess
                }.getOrDefault(false)
            }.await()
        } ?: false
    }

    private suspend inline fun <T> withRootService(
        @Suppress("UNUSED_PARAMETER") tag: String,
        callTimeoutMs: Long,
        fallback: T,
        crossinline call: (IRootRingerService) -> T,
    ): T = withContext(Dispatchers.IO) {
        // Fast path: skip shell probe when the UID-0 binder is already live.
        val existing = boundConnection
        if (existing != null && isBinderHealthy(existing.service)) {
            try {
                val deferredCall = scope.async(Dispatchers.IO) { call(existing.service) }
                val res = withTimeoutOrNull(callTimeoutMs) { deferredCall.await() }
                if (res != null) return@withContext res
                deferredCall.cancel()
                invalidateService(existing)
                return@withContext fallback
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: RemoteException) {
                invalidateService(existing)
            } catch (_: Throwable) {
                invalidateService(existing)
                return@withContext fallback
            }
        }

        if (SystemClock.elapsedRealtime() < bindCooldownUntilElapsedMs) {
            return@withContext fallback
        }
        if (!requestOrCheckRoot()) return@withContext fallback

        var current: BoundConnection? = null
        try {
            current = getService()
            val deferredCall = scope.async(Dispatchers.IO) { call(current.service) }
            val result = withTimeoutOrNull(callTimeoutMs) { deferredCall.await() }
            if (result != null) return@withContext result
            deferredCall.cancel()
            invalidateService(current)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            invalidateService(current)
        }
        fallback
    }

    private fun isBinderHealthy(service: IRootRingerService): Boolean =
        runCatching {
            val binder = service.asBinder()
            binder != null && binder.isBinderAlive && binder.pingBinder()
        }.getOrDefault(false)

    private fun unbindOnMain(connection: ServiceConnection) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { RootService.unbind(connection) }
        } else {
            mainHandler.post { runCatching { RootService.unbind(connection) } }
        }
    }

    private suspend fun invalidateService(expected: BoundConnection?) {
        val toUnbind = bindMutex.withLock {
            val current = boundConnection
            val stalePending = pendingBind
            if (expected == null) {
                boundConnection = null
                pendingBind = null
                stalePending?.cancel()
                current?.connection
            } else if (current === expected) {
                boundConnection = null
                current.connection
            } else {
                null
            }
        }
        if (toUnbind != null) {
            unbindOnMain(toUnbind)
        }
    }

    private suspend fun getService(): BoundConnection {
        if (SystemClock.elapsedRealtime() < bindCooldownUntilElapsedMs) {
            throw IllegalStateException("RootRingerService bind cooling down")
        }
        var staleToUnbind: ServiceConnection? = null
        val deferred = bindMutex.withLock {
            val current = boundConnection
            if (current != null) {
                if (isBinderHealthy(current.service)) {
                    return@getService current
                }
                boundConnection = null
                staleToUnbind = current.connection
            }

            val existing = pendingBind
            if (existing != null && existing.isActive) {
                existing
            } else {
                val createdDeferred = scope.async {
                    val created = bindImpl { disconnectedConn ->
                        if (boundConnection?.connection === disconnectedConn) {
                            boundConnection = null
                        }
                    }
                    bindMutex.withLock {
                        val previous = boundConnection
                        boundConnection = created
                        if (previous != null && previous.connection !== created.connection) {
                            unbindOnMain(previous.connection)
                        }
                        if (pendingBind?.isActive != true) {
                            pendingBind = null
                        }
                    }
                    created
                }
                pendingBind = createdDeferred
                createdDeferred
            }
        }
        staleToUnbind?.let { unbindOnMain(it) }

        return withTimeoutOrNull(1200L) {
            deferred.await()
        } ?: run {
            bindCooldownUntilElapsedMs = SystemClock.elapsedRealtime() + BIND_COOLDOWN_MS
            bindMutex.withLock {
                if (pendingBind === deferred) {
                    pendingBind = null
                }
            }
            deferred.cancel()
            throw IllegalStateException("Timed out binding RootRingerService")
        }
    }

    private suspend fun bindImpl(
        onDisconnected: (ServiceConnection) -> Unit,
    ): BoundConnection {
        return withContext(Dispatchers.Main.immediate) {
            val intent = Intent(appContext, RootRingerService::class.java)
            suspendCancellableCoroutine { cont ->
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, service: IBinder) {
                        val stub = IRootRingerService.Stub.asInterface(service)
                        if (stub == null || !service.isBinderAlive) {
                            unbindOnMain(this)
                            if (cont.isActive) {
                                cont.resumeWithException(IllegalStateException("Dead RootService binder"))
                            }
                            return
                        }
                        if (cont.isActive) {
                            cont.resume(BoundConnection(this, stub))
                        } else {
                            unbindOnMain(this)
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName) {
                        onDisconnected(this)
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException("RootService disconnected"))
                        }
                    }
                }
                cont.invokeOnCancellation {
                    unbindOnMain(connection)
                    onDisconnected(connection)
                }
                try {
                    RootService.bind(intent, connection)
                } catch (t: Throwable) {
                    bindCooldownUntilElapsedMs = SystemClock.elapsedRealtime() + BIND_COOLDOWN_MS
                    onDisconnected(connection)
                    if (cont.isActive) {
                        cont.resumeWithException(t)
                    }
                }
            }
        }
    }

    companion object {
        private const val BIND_COOLDOWN_MS = 60_000L
        private const val RETRY_AFTER_DENIED_MS = 15_000L
        private const val FOREGROUND_PROBE_INTERVAL_MS = 10_000L
        private const val IDLE_PROBE_INTERVAL_MS = 30_000L

        @Volatile
        private var instance: RootRingerManager? = null

        fun get(context: Context): RootRingerManager {
            return instance ?: synchronized(this) {
                instance ?: RootRingerManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
