package com.widgetshub.app.widgets.boost

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.widget.Toast
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.root.RootRingerService
import com.widgetshub.app.sync.WidgetSyncJobService
import com.widgetshub.app.widgets.PermissionPromptActivity
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Executes cache & memory cleanup across Root and Non-Root modes while driving silky
 * time-paced progress/RAM gauge animations off the Main thread across all active Boost widgets.
 */
object BoostController {

    data class MemorySnapshot(
        val totalBytes: Long,
        val availBytes: Long,
        val usedPct: Int,
    )

    data class CleanSummary(
        val freedBytes: Long,
        val killedApps: Int,
        val beforePct: Int,
        val afterPct: Int,
        val usedRoot: Boolean,
        val headline: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runningFlag = AtomicBoolean(false)

    fun readMemory(context: Context): MemorySnapshot {
        val am = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        if (am != null) {
            am.getMemoryInfo(info)
        }
        val total = info.totalMem.coerceAtLeast(1L)
        val avail = info.availMem.coerceIn(0L, total)
        val usedPct = (((total - avail).toFloat() / total.toFloat()) * 100f)
            .roundToInt()
            .coerceIn(1, 99)
        return MemorySnapshot(totalBytes = total, availBytes = avail, usedPct = usedPct)
    }

    fun formatSizeShort(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        val gb = safe / (1024f * 1024f * 1024f)
        if (gb >= 1f) return String.format(Locale.US, "%.1f GB", gb)
        val mb = safe / (1024f * 1024f)
        if (mb >= 1f) return String.format(Locale.US, "%.0f MB", mb)
        val kb = (safe / 1024f).roundToInt()
        return "$kb KB"
    }

    fun runBoostWithAnimation(
        context: Context,
        targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        if (!runningFlag.compareAndSet(false, true)) {
            onFinished?.invoke()
            return
        }

        WidgetHaptics.tap(app, strong = true)
        val before = readMemory(app)

        scope.launch {
            var broadcastReleased = false
            var landedClean = false
            fun releaseBroadcast() {
                if (!broadcastReleased) {
                    broadcastReleased = true
                    onFinished?.invoke()
                }
            }

            try {
                val cleaningLabel = app.getString(R.string.boost_cleaning)
                val cleanDeferred = async(Dispatchers.IO) {
                    withTimeoutOrNull(4200L) {
                        performCleanAndBoost(app, before)
                    } ?: fallbackLocalSummary(app, before)
                }

                // Smooth ~21fps comet arc spin with continuous tactile press curve and uniform resolution.
                WidgetAnimators.animateWhileDeferred(
                    deferred = cleanDeferred,
                    maxWaitMs = 4400L,
                    minVisualMs = 340L,
                    frameIntervalMs = 48L,
                ) { elapsedMs, _ ->
                    val sweep = ((elapsedMs * 0.42f) % 360f)
                    val phase = (elapsedMs / 380f) * kotlin.math.PI.toFloat()
                    val halo = ((elapsedMs % 560L) / 560f)
                    val scale = WidgetAnimators.tactilePressScale(elapsedMs, durationMs = 200L, depth = 0.028f)
                    WidgetRenderExecutor.runRender {
                        BaseBoostWidgetProvider.updateAllActive(
                            context = app,
                            displayPct = before.usedPct,
                            isCleaning = true,
                            sweepAngle = sweep,
                            sweepPhaseRad = phase,
                            haloProgress = halo,
                            pressScale = scale,
                            headlineOverride = cleaningLabel,
                            onlyWidgetId = targetWidgetId,
                        )
                    }
                }

                val summary = cleanDeferred.await()
                WidgetPrefs.saveBoostSummary(app, summary.headline, System.currentTimeMillis(), 4200L)
                WidgetHaptics.complete(app)

                // Smooth M3 Emphasized Decelerate drop of RAM % gauge (no card pop-out clipping).
                WidgetAnimators.animateTimeline(
                    durationMs = 340L,
                    frameIntervalMs = 44L,
                    interpolator = WidgetAnimators.EMPHASIZED_DECEL,
                ) { rawT, easedT ->
                    val interpPct = (summary.beforePct + (summary.afterPct - summary.beforePct) * easedT)
                        .roundToInt()
                        .coerceIn(1, 99)
                    WidgetRenderExecutor.runRender {
                        BaseBoostWidgetProvider.updateAllActive(
                            context = app,
                            displayPct = interpPct,
                            isCleaning = false,
                            sweepAngle = 0f,
                            haloProgress = rawT,
                            pressScale = 1f,
                            headlineOverride = summary.headline,
                            onlyWidgetId = if (rawT < 1f) targetWidgetId else null,
                        )
                    }
                }

                landedClean = true
                val toastMsg = if (summary.freedBytes > 0L) {
                    app.getString(R.string.boost_toast_freed, summary.headline)
                } else {
                    summary.headline
                }
                Toast.makeText(app, toastMsg, Toast.LENGTH_SHORT).show()

                // Schedule JobScheduler calm-reset + release goAsync() immediately so receiver never ANRs
                WidgetSyncJobService.scheduleBoostCalmReset(app, 4200L)
                releaseBroadcast()

                // If process remains alive, perform exact calm transition cleanly right when window closes
                delay(4250L)
                WidgetPrefs.clearBoostCelebration(app)
                WidgetRenderExecutor.runRender {
                    BaseBoostWidgetProvider.updateAllActive(app, isCleaning = false)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Handled in finally below so widgets never remain stuck on Cleaning
            } finally {
                if (!landedClean) {
                    WidgetPrefs.clearBoostCelebration(app)
                    withContext(NonCancellable) {
                        runCatching {
                            WidgetRenderExecutor.runRender {
                                BaseBoostWidgetProvider.updateAllActive(app, isCleaning = false)
                            }
                        }
                    }
                }
                runningFlag.set(false)
                releaseBroadcast()
            }
        }
    }

    private suspend fun performCleanAndBoost(
        context: Context,
        before: MemorySnapshot,
    ): CleanSummary {
        val rootManager = RootRingerManager.get(context)
        val cachedRoot = rootManager.getCachedRootState()
        val tryRoot = WidgetPrefs.wasRootKnownGranted(context) ||
            cachedRoot == true ||
            (cachedRoot == null && !rootManager.isSessionRootDenied() && !WidgetPrefs.isBoostNonRootPromptDismissed(context))

        if (tryRoot) {
            val bundle = rootManager.cleanJunkAndBoost()
            if (bundle != null) {
                val freedCache = bundle.getLong(RootRingerService.KEY_FREED_CACHE_BYTES, 0L)
                val freedRamBytes = bundle.getLong(RootRingerService.KEY_FREED_RAM_KB, 0L) * 1024L
                val totalFreed = freedCache + freedRamBytes
                val after = readMemory(context)
                val headline = if (totalFreed >= 512 * 1024L) {
                    context.getString(R.string.boost_freed_label, formatSizeShort(totalFreed))
                } else {
                    context.getString(R.string.boost_optimized)
                }
                return CleanSummary(
                    freedBytes = totalFreed,
                    killedApps = bundle.getInt(RootRingerService.KEY_KILLED_PROCESSES, 0),
                    beforePct = before.usedPct,
                    afterPct = after.usedPct,
                    usedRoot = true,
                    headline = headline,
                )
            }
        }

        return fallbackLocalSummary(context, before)
    }

    private fun fallbackLocalSummary(
        context: Context,
        before: MemorySnapshot,
    ): CleanSummary {
        var freedLocal = deleteDirContents(context.cacheDir) + deleteDirContents(context.codeCacheDir)
        context.externalCacheDir?.let { freedLocal += deleteDirContents(it) }

        val killed = killSafeBackgroundProcesses(context)
        runCatching { Runtime.getRuntime().gc() }
        val after = readMemory(context)
        val freedRam = (after.availBytes - before.availBytes).coerceAtLeast(0L)
        val totalFreed = freedLocal + freedRam

        val headline = when {
            totalFreed >= 1024 * 1024L ->
                context.getString(R.string.boost_freed_label, formatSizeShort(totalFreed))
            killed > 0 ->
                context.getString(R.string.boost_trimmed_apps, killed)
            else ->
                context.getString(R.string.boost_optimized)
        }
        return CleanSummary(
            freedBytes = totalFreed,
            killedApps = killed,
            beforePct = before.usedPct,
            afterPct = after.usedPct,
            usedRoot = false,
            headline = headline,
        )
    }

    private fun killSafeBackgroundProcesses(context: Context): Int {
        val am = context.getSystemService(ActivityManager::class.java) ?: return 0
        val ownPkg = context.packageName
        val targets = linkedSetOf<String>()

        if (PermissionPromptActivity.hasUsageStatsPermission(context)) {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            val stats = usm?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 6 * 3600_000L, now)
            stats?.forEach { stat ->
                val pkg = stat.packageName
                if (pkg != ownPkg && !pkg.startsWith("com.android.systemui")) {
                    targets.add(pkg)
                }
            }
        }

        if (targets.isEmpty()) {
            val pm = context.packageManager
            val apps = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            apps.forEach { info ->
                val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (!isSystem && info.packageName != ownPkg) {
                    targets.add(info.packageName)
                }
            }
        }

        var count = 0
        targets.take(40).forEach { pkg ->
            runCatching {
                am.killBackgroundProcesses(pkg)
                count++
            }
        }
        return count
    }

    private fun deleteDirContents(dir: File?): Long {
        if (dir == null || !dir.isDirectory) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) {
                freed += deleteDirContents(f)
                f.delete()
            } else {
                val len = f.length()
                if (f.delete()) freed += len
            }
        }
        return freed
    }
}
