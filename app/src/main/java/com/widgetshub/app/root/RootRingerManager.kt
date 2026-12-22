package com.widgetshub.app.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import com.widgetshub.app.prefs.WidgetPrefs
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
 * Manages a single reusable UID-0 [RootRingerService] binding via libsu with liveness checks,
 * proper unbinding, and bounded timeouts so idle wakes never leak binders or stall broadcasts.
 * Never probes `su` implicitly in the background.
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
    private var sessionRootDenied: Boolean = false

    /** Non-intrusive check: returns null if root has not been probed yet. */
    fun getCachedRootState(): Boolean? = Shell.isAppGrantedRoot()

    fun isSessionRootDenied(): Boolean = sessionRootDenied

    /** True only when a UID-0 RootService binder is already connected and alive. */
    fun hasLiveService(): Boolean {
        val current = boundConnection ?: return false
        return isBinderHealthy(current.service)
    }

    suspend fun requestOrCheckRoot(explicitUserProbe: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            rootCheckMutex.withLock {
                if (!explicitUserProbe && sessionRootDenied && !WidgetPrefs.wasRootKnownGranted(appContext)) {
                    return@withLock false
                }

                // Fast path: reuse an already-live root shell without blocking or closing it.
                val cached = runCatching { Shell.getCachedShell() }.getOrNull()
                if (cached != null && cached.isAlive && cached.isRoot) {
                    sessionRootDenied = false
                    WidgetPrefs.setRootKnownGranted(appContext, true)
                    return@withLock true
                }

                // Bounded shell lookup so a stalled root daemon after idle cannot trigger ANR.
                val shellResult: Boolean? = withTimeoutOrNull(2200L) {
                    scope.async(Dispatchers.IO) {
                        runCatching { Shell.getShell().isRoot }.getOrDefault(false)
                    }.await()
                }
                if (shellResult == true) {
                    sessionRootDenied = false
                    WidgetPrefs.setRootKnownGranted(appContext, true)
                    return@withLock true
                }

                // Only reset cached shell if the lookup actually returned false (not if it hung).
                if (shellResult == false) {
                    runCatching { Shell.getCachedShell()?.close() }
                }

                val suResult: Boolean? = withTimeoutOrNull(2400L) {
                    probeSuDirectWithTimeout()
                }
                when (suResult) {
                    true -> {
                        sessionRootDenied = false
                        WidgetPrefs.setRootKnownGranted(appContext, true)
                        true
                    }

                    false -> {
                        // Definitive denial or su missing.
                        sessionRootDenied = true
                        WidgetPrefs.setRootKnownGranted(appContext, false)
                        invalidateService(null)
                        false
                    }

                    null -> {
                        // Transient timeout (e.g., cold wake from Doze): never erase prior grant.
                        if (explicitUserProbe) {
                            sessionRootDenied = true
                            WidgetPrefs.setRootKnownGranted(appContext, false)
                        }
                        false
                    }
                }
            }
        }

    /** Returns true if granted, false if definitively denied/missing, null if timed out. */
    private fun probeSuDirectWithTimeout(): Boolean? {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", "id")
                .redirectErrorStream(true)
                .start()
            if (process.waitFor(2100L, TimeUnit.MILLISECONDS)) {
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

    suspend fun setRingerModeInternal(mode: Int): Boolean =
        withRootService("setRingerMode", 2200L, false) { it.setRingerModeInternal(mode) }

    suspend fun cleanJunkAndBoost(): Bundle? =
        withRootService("cleanJunkAndBoost", 4200L, null) { it.cleanJunkAndBoost() }

    suspend fun readHardwareVitals(): Bundle? =
        withRootService("readHardwareVitals", 1600L, null) { it.readHardwareVitals() }

    suspend fun setSystemIntSetting(key: String, value: Int): Boolean =
        withRootService("setSystemIntSetting", 2000L, false) {
            it.setSystemIntSetting(key, value)
        }

    private suspend inline fun <T> withRootService(
        @Suppress("UNUSED_PARAMETER") tag: String,
        callTimeoutMs: Long,
        fallback: T,
        crossinline call: (IRootRingerService) -> T,
    ): T = withContext(Dispatchers.IO) {
        val startMs = SystemClock.uptimeMillis()
        if (!requestOrCheckRoot()) return@withContext fallback

        var attempts = 0
        while (attempts < 2) {
            attempts++
            var current: BoundConnection? = null
            try {
                current = getService()
                val service = current.service
                val deferredCall = scope.async(Dispatchers.IO) { call(service) }
                val result = withTimeoutOrNull(callTimeoutMs) {
                    deferredCall.await()
                }
                if (result != null) {
                    return@withContext result
                }
                // Timed out: drop the stuck connection and avoid burning another retry inside goAsync.
                deferredCall.cancel()
                invalidateService(current)
                return@withContext fallback
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: RemoteException) {
                invalidateService(current)
                if (SystemClock.uptimeMillis() - startMs > 3200L) {
                    return@withContext fallback
                }
            } catch (_: Throwable) {
                invalidateService(current)
                return@withContext fallback
            }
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
        if (staleToUnbind != null) {
            unbindOnMain(staleToUnbind!!)
        }

        return withTimeoutOrNull(2800L) {
            deferred.await()
        } ?: run {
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
                    onDisconnected(connection)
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
