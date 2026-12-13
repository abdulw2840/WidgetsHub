package com.widgetshub.app.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.widgetshub.app.prefs.WidgetPrefs
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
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
 * Manages cached UID-0 [RootRingerService] binding via libsu.
 * Never probes `su` implicitly in background; only checks/binds on explicit user action or verify.
 */
class RootRingerManager private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bindMutex = Mutex()
    @Volatile
    private var serviceDeferred: Deferred<IRootRingerService>? = null

    @Volatile
    private var sessionRootDenied: Boolean = false

    /** Non-intrusive check: returns null if root has not been probed yet. */
    fun getCachedRootState(): Boolean? = Shell.isAppGrantedRoot()

    fun isSessionRootDenied(): Boolean = sessionRootDenied

    suspend fun requestOrCheckRoot(explicitUserProbe: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            if (!explicitUserProbe && sessionRootDenied && !WidgetPrefs.wasRootKnownGranted(appContext)) {
                return@withContext false
            }
            if (runCatching { Shell.getShell().isRoot }.getOrDefault(false)) {
                sessionRootDenied = false
                WidgetPrefs.setRootKnownGranted(appContext, true)
                return@withContext true
            }
            runCatching { Shell.getCachedShell()?.close() }
            if (runCatching { Shell.getShell().isRoot }.getOrDefault(false)) {
                sessionRootDenied = false
                WidgetPrefs.setRootKnownGranted(appContext, true)
                return@withContext true
            }
            val suOk = withTimeoutOrNull(2500L) {
                probeSuDirectWithTimeout()
            } == true
            sessionRootDenied = !suOk
            WidgetPrefs.setRootKnownGranted(appContext, suOk)
            suOk
        }

    private fun probeSuDirectWithTimeout(): Boolean {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", "id")
                .redirectErrorStream(true)
                .start()
            process.inputStream.bufferedReader().use { it.readText() }
            if (process.waitFor(2200L, TimeUnit.MILLISECONDS)) {
                process.exitValue() == 0
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        } finally {
            runCatching {
                if (process?.isAlive == true) process.destroyForcibly()
            }
        }
    }

    suspend fun setRingerModeInternal(mode: Int): Boolean =
        withRootService("setRingerMode", 2500L, false) { it.setRingerModeInternal(mode) }

    suspend fun cleanJunkAndBoost(): Bundle? =
        withRootService("cleanJunkAndBoost", 4500L, null) { it.cleanJunkAndBoost() }

    suspend fun readHardwareVitals(): Bundle? =
        withRootService("readHardwareVitals", 1800L, null) { it.readHardwareVitals() }

    suspend fun setSystemIntSetting(key: String, value: Int): Boolean =
        withRootService("setSystemIntSetting", 2200L, false) {
            it.setSystemIntSetting(key, value)
        }

    private suspend inline fun <T> withRootService(
        @Suppress("UNUSED_PARAMETER") tag: String,
        callTimeoutMs: Long,
        fallback: T,
        crossinline call: (IRootRingerService) -> T,
    ): T = withContext(Dispatchers.IO) {
        if (!requestOrCheckRoot()) return@withContext fallback
        repeat(2) { attempt ->
            try {
                val service = getService()
                val deferredCall = scope.async(Dispatchers.IO) { call(service) }
                val result = withTimeoutOrNull(callTimeoutMs) {
                    deferredCall.await()
                }
                if (result != null) return@withContext result
                deferredCall.cancel()
                invalidateService()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                invalidateService()
            }
            if (attempt == 0) {
                invalidateService()
            }
        }
        fallback
    }

    private suspend fun invalidateService() {
        bindMutex.withLock {
            serviceDeferred?.cancel()
            serviceDeferred = null
        }
    }

    private suspend fun getService(): IRootRingerService {
        val deferred = bindMutex.withLock {
            val existing = serviceDeferred
            if (existing != null && existing.isActive) {
                existing
            } else {
                scope.async {
                    bindImpl {
                        scope.launchCatchingInvalidate()
                    }
                }.also { serviceDeferred = it }
            }
        }
        return withTimeoutOrNull(4000L) {
            deferred.await()
        } ?: run {
            invalidateService()
            throw IllegalStateException("Timed out binding RootRingerService")
        }
    }

    private fun CoroutineScope.launchCatchingInvalidate() {
        // Non-suspending reset invoked from Binder death callback
        serviceDeferred = null
    }

    private suspend fun bindImpl(onDisconnected: () -> Unit): IRootRingerService {
        return withContext(Dispatchers.Main.immediate) {
            val intent = Intent(appContext, RootRingerService::class.java)
            suspendCancellableCoroutine { cont ->
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, service: IBinder) {
                        if (cont.isActive) {
                            cont.resume(IRootRingerService.Stub.asInterface(service))
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName) {
                        onDisconnected()
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException("RootService disconnected"))
                        }
                    }
                }
                cont.invokeOnCancellation {
                    if (Looper.myLooper() == Looper.getMainLooper()) {
                        runCatching { RootService.unbind(connection) }
                    } else {
                        mainHandler.post { runCatching { RootService.unbind(connection) } }
                    }
                    onDisconnected()
                }
                try {
                    RootService.bind(intent, connection)
                } catch (t: Throwable) {
                    onDisconnected()
                    if (cont.isActive) {
                        cont.resumeWithException(t)
                    }
                }
            }
        }
    }

    companion object {
        @Volatile
        private var instance: RootRingerManager? = null

        fun get(context: Context): RootRingerManager {
            return instance ?: synchronized(this) {
                instance ?: RootRingerManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
