package com.widgetshub.app.widgets.vitals

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.root.RootRingerManager
import com.widgetshub.app.root.RootRingerService
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetHaptics
import com.widgetshub.app.widgets.WidgetRenderExecutor
import com.widgetshub.app.widgets.boost.BoostController
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.roundToInt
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
 * Reads live Battery, Thermal, RAM, Storage, and optional Root SoC/CPU frequency telemetry.
 * Supports unchanged-snapshot coalescing for screen-on live updates without redundant IPC,
 * and smooth M3 tactile pulse animations on tap.
 */
object VitalsController {

    data class VitalsSnapshot(
        val batteryPct: Int,
        val isCharging: Boolean,
        val batteryTempC: Float,
        val batteryWatts: Float?,
        val currentMa: Int?,
        val thermalLabel: String,
        val socTempC: Float?,
        val cpuMaxMhz: Int,
        val ramUsedPct: Int,
        val ramFreeBytes: Long,
        val storageUsedPct: Int,
        val storageFreeBytes: Long,
        val hasRootTelemetry: Boolean,
    )

    internal data class DisplaySignature(
        val batteryPct: Int,
        val isCharging: Boolean,
        val battTempTenths: Int,
        val wattsWhole: Int,
        val currentMaRounded: Int,
        val thermalLabel: String,
        val socTempTenths: Int,
        val cpuGhzTenths: Int,
        val ramUsedPct: Int,
        val storageFreeTenthsGb: Int,
        val storageUsedPct: Int,
    )

    internal fun signatureOf(snap: VitalsSnapshot): DisplaySignature = DisplaySignature(
        batteryPct = snap.batteryPct,
        isCharging = snap.isCharging,
        battTempTenths = (snap.batteryTempC * 10f).roundToInt(),
        wattsWhole = snap.batteryWatts?.roundToInt() ?: -1,
        currentMaRounded = snap.currentMa ?: Int.MIN_VALUE,
        thermalLabel = snap.thermalLabel,
        socTempTenths = snap.socTempC?.let { (it * 10f).roundToInt() } ?: -1,
        cpuGhzTenths = (snap.cpuMaxMhz / 100f).roundToInt(),
        ramUsedPct = snap.ramUsedPct,
        storageFreeTenthsGb = ((snap.storageFreeBytes / (1024f * 1024f * 1024f)) * 10f).roundToInt(),
        storageUsedPct = snap.storageUsedPct,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refreshing = AtomicBoolean(false)
    private val lastRenderElapsedMs = AtomicLong(0L)
    private val lastRootReadElapsedMs = AtomicLong(0L)

    @Volatile
    private var lastSignature: DisplaySignature? = null

    fun readLocalSnapshot(context: Context): VitalsSnapshot {
        val batteryIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280) ?: 280
        val batteryTempC = (rawTemp / 10f).coerceIn(0f, 95f)
        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0

        val bm = context.getSystemService(BatteryManager::class.java)
        val battPct = when {
            level >= 0 && scale > 0 -> ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
            bm != null -> bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
            else -> 50
        }

        val rawCurrentUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
        val currentMa = if (rawCurrentUa != Int.MIN_VALUE && rawCurrentUa != 0) {
            // Android vendors report uA; handle rare mA outliers sensibly
            if (kotlin.math.abs(rawCurrentUa) > 15_000) rawCurrentUa / 1000 else rawCurrentUa
        } else {
            null
        }
        val watts = if (currentMa != null && voltageMv > 2000) {
            (kotlin.math.abs(currentMa) * (voltageMv / 1000f)) / 1000f
        } else {
            null
        }

        val mem = BoostController.readMemory(context)
        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val totalStorage = stat?.totalBytes?.coerceAtLeast(1L) ?: 1L
        val freeStorage = stat?.availableBytes?.coerceIn(0L, totalStorage) ?: 0L
        val storageUsedPct = (((totalStorage - freeStorage).toFloat() / totalStorage.toFloat()) * 100f)
            .roundToInt()
            .coerceIn(1, 99)

        val publicCpuMhz = readPublicMaxCpuMhz()
        val publicSocTemp = readPublicThermalTempC()
        val cachedCpuMhz = WidgetPrefs.getCachedCpuMaxMhz(context)
        val cachedSocTemp = WidgetPrefs.getCachedSocTempC(context)
        val localCpuMhz = if (publicCpuMhz > 0) publicCpuMhz else cachedCpuMhz
        val socTemp = publicSocTemp ?: cachedSocTemp.takeIf { !it.isNaN() }

        val thermalLabel = resolveThermalLabel(context, socTemp ?: batteryTempC)
        val hasRoot = WidgetPrefs.wasRootKnownGranted(context) ||
            RootRingerManager.get(context).getCachedRootState() == true

        return VitalsSnapshot(
            batteryPct = battPct,
            isCharging = isCharging,
            batteryTempC = batteryTempC,
            batteryWatts = watts,
            currentMa = currentMa,
            thermalLabel = thermalLabel,
            socTempC = socTemp,
            cpuMaxMhz = localCpuMhz,
            ramUsedPct = mem.usedPct,
            ramFreeBytes = mem.availBytes,
            storageUsedPct = storageUsedPct,
            storageFreeBytes = freeStorage,
            hasRootTelemetry = hasRoot && (cachedCpuMhz > 0 || !cachedSocTemp.isNaN()),
        )
    }

    /**
     * Updates System Info widgets only if displayed values changed since the last render.
     * Optionally reads UID-0 SoC/CPU telemetry ONLY when RootService is already connected
     * (never spawns `su` implicitly in the background).
     */
    suspend fun updateIfChanged(
        context: Context,
        minIntervalMs: Long = 5_000L,
        allowLiveRootIfBound: Boolean = false,
    ) {
        val app = context.applicationContext
        if (refreshing.get()) return
        if (!BaseVitalsWidgetProvider.hasAnyActiveWidgets(app)) return

        val nowMs = SystemClock.elapsedRealtime()
        if (minIntervalMs > 0L && nowMs - lastRenderElapsedMs.get() < minIntervalMs) {
            return
        }

        if (allowLiveRootIfBound &&
            RootRingerManager.get(app).hasLiveService() &&
            nowMs - lastRootReadElapsedMs.get() >= ROOT_LIVE_READ_INTERVAL_MS
        ) {
            lastRootReadElapsedMs.set(nowMs)
            withTimeoutOrNull(1_500L) {
                RootRingerManager.get(app).readHardwareVitals()
            }?.let { bundle ->
                val cpuMhz = bundle.getInt(RootRingerService.KEY_CPU_MAX_MHZ, 0)
                val socTemp = bundle.getFloat(RootRingerService.KEY_SOC_TEMP_C, Float.NaN)
                if (cpuMhz > 0 || !socTemp.isNaN()) {
                    WidgetPrefs.saveCachedVitalsCpu(app, cpuMhz, socTemp)
                }
            }
        }

        val sig = withContext(Dispatchers.IO) { signatureOf(readLocalSnapshot(app)) }
        if (sig == lastSignature) return

        lastSignature = sig
        lastRenderElapsedMs.set(nowMs)
        WidgetRenderExecutor.runRender {
            BaseVitalsWidgetProvider.updateAllActive(app)
        }
    }

    fun markRendered(snapshot: VitalsSnapshot) {
        lastSignature = signatureOf(snapshot)
        lastRenderElapsedMs.set(SystemClock.elapsedRealtime())
    }

    fun formatTemp(tempC: Float, fahrenheit: Boolean): String {
        return if (fahrenheit) {
            val f = tempC * 9f / 5f + 32f
            String.format(Locale.US, "%.0f°F", f)
        } else {
            String.format(Locale.US, "%.1f°C", tempC)
        }
    }

    fun refreshWithAnimation(
        context: Context,
        targetWidgetId: Int? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        if (!refreshing.compareAndSet(false, true)) {
            onFinished?.invoke()
            return
        }

        WidgetHaptics.tap(app, strong = false)
        scope.launch {
            try {
                val rootKnown = WidgetPrefs.wasRootKnownGranted(app) ||
                    RootRingerManager.get(app).getCachedRootState() == true
                val hwDeferred = if (rootKnown) {
                    async(Dispatchers.IO) {
                        withTimeoutOrNull(2_000L) {
                            RootRingerManager.get(app).readHardwareVitals()
                        }
                    }
                } else {
                    null
                }

                // Single smooth 320ms tactile pulse + gentle bar breath (0.80 -> 1.0, never wipes to 18%).
                WidgetAnimators.animateTimeline(
                    durationMs = 320L,
                    frameIntervalMs = 44L,
                    interpolator = WidgetAnimators.EMPHASIZED_DECEL,
                ) { rawT, easedT ->
                    val wave = 0.80f + easedT * 0.20f
                    val press = 1f - sin(rawT * PI).toFloat() * 0.026f
                    WidgetRenderExecutor.runRender {
                        BaseVitalsWidgetProvider.updateAllActive(
                            context = app,
                            waveProgress = wave,
                            haloProgress = rawT,
                            pressScale = press,
                            onlyWidgetId = if (rawT < 1f) targetWidgetId else null,
                        )
                    }
                }

                hwDeferred?.await()?.let { bundle ->
                    val cpuMhz = bundle.getInt(RootRingerService.KEY_CPU_MAX_MHZ, 0)
                    val socTemp = bundle.getFloat(RootRingerService.KEY_SOC_TEMP_C, Float.NaN)
                    if (cpuMhz > 0 || !socTemp.isNaN()) {
                        WidgetPrefs.saveCachedVitalsCpu(app, cpuMhz, socTemp)
                        lastRootReadElapsedMs.set(SystemClock.elapsedRealtime())
                    }
                }

                WidgetHaptics.complete(app)
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                withContext(NonCancellable) {
                    runCatching {
                        val snap = readLocalSnapshot(app)
                        markRendered(snap)
                        WidgetRenderExecutor.runRender {
                            BaseVitalsWidgetProvider.updateAllActive(app)
                        }
                    }
                }
                refreshing.set(false)
                onFinished?.invoke()
            }
        }
    }

    private fun resolveThermalLabel(context: Context, tempC: Float): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(PowerManager::class.java)
            when (pm?.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_SEVERE,
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY -> return "Hot"
                PowerManager.THERMAL_STATUS_MODERATE -> return "Warm"
                PowerManager.THERMAL_STATUS_LIGHT -> return "Mild"
            }
        }
        return when {
            tempC >= 43f -> "Warm"
            tempC >= 37f -> "Nominal"
            else -> "Cool"
        }
    }

    private fun readPublicMaxCpuMhz(): Int {
        var maxKhz = 0
        val cpuRoot = File("/sys/devices/system/cpu")
        val children = runCatching { cpuRoot.listFiles() }.getOrNull() ?: return 0
        for (entry in children) {
            val name = entry.name
            if (!name.startsWith("cpu") || name.length <= 3) continue
            val c3 = name[3]
            if (c3 < '0' || c3 > '9') continue
            val f = File(entry, "cpufreq/scaling_cur_freq")
            val line = runCatching { if (f.canRead()) f.readText().trim() else "" }.getOrDefault("")
            val khz = line.toIntOrNull() ?: 0
            if (khz > maxKhz) maxKhz = khz
        }
        return maxKhz / 1000
    }

    private fun readPublicThermalTempC(): Float? {
        val thermalRoot = File("/sys/class/thermal")
        val zones = runCatching { thermalRoot.listFiles() }.getOrNull() ?: return null
        var best: Float? = null
        for (dir in zones) {
            if (!dir.name.startsWith("thermal_zone")) continue
            val type = runCatching {
                File(dir, "type").takeIf { it.canRead() }?.readText()?.trim().orEmpty()
            }.getOrDefault("").lowercase(Locale.US)
            if (type.contains("cpu") || type.contains("soc") || type.contains("tsens") || type.contains("skin")) {
                val raw = runCatching {
                    File(dir, "temp").takeIf { it.canRead() }?.readText()?.trim()?.toIntOrNull()
                }.getOrNull() ?: continue
                val deg = when {
                    raw > 1000 -> raw / 1000f
                    raw > 150 -> raw / 10f
                    else -> raw.toFloat()
                }
                if (deg in 12f..115f && (best == null || deg > best)) {
                    best = deg
                }
            }
        }
        return best
    }

    private const val ROOT_LIVE_READ_INTERVAL_MS = 30_000L
}
