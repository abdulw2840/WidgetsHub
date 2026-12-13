package com.widgetshub.app.widgets.vitals

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.view.animation.OvershootInterpolator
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
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * Reads live Battery, Thermal, RAM, Storage, and optional Root SoC/CPU frequency telemetry
 * without background polling drain, and drives smooth radar/dot-wave animations on tap.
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refreshing = AtomicBoolean(false)
    private val sweepOvershoot = OvershootInterpolator(1.06f)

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
            val normalizedMa = if (kotlin.math.abs(rawCurrentUa) > 15_000) rawCurrentUa / 1000 else rawCurrentUa
            normalizedMa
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

    fun formatTemp(tempC: Float, fahrenheit: Boolean): String {
        return if (fahrenheit) {
            val f = tempC * 9f / 5f + 32f
            String.format(Locale.US, "%.0f°F", f)
        } else {
            String.format(Locale.US, "%.1f°C", tempC)
        }
    }

    fun refreshWithAnimation(context: Context, onFinished: (() -> Unit)? = null) {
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
                    async(Dispatchers.IO) { RootRingerManager.get(app).readHardwareVitals() }
                } else {
                    null
                }

                // Smooth cascade from 0.18 -> 1.0 across rings, storage bar & dot LEDs
                WidgetAnimators.animateTimeline(
                    durationMs = 260L,
                    frameIntervalMs = 34L,
                ) { rawT, _ ->
                    val wave = 0.18f + rawT * 0.42f
                    WidgetRenderExecutor.runRender {
                        BaseVitalsWidgetProvider.updateAllActive(
                            context = app,
                            waveProgress = wave,
                            pressScale = if (rawT < 0.25f) 0.965f else 1f,
                            maxDimPx = 680,
                        )
                    }
                }

                hwDeferred?.await()?.let { bundle ->
                    val cpuMhz = bundle.getInt(RootRingerService.KEY_CPU_MAX_MHZ, 0)
                    val socTemp = bundle.getFloat(RootRingerService.KEY_SOC_TEMP_C, Float.NaN)
                    if (cpuMhz > 0 || !socTemp.isNaN()) {
                        WidgetPrefs.saveCachedVitalsCpu(app, cpuMhz, socTemp)
                    }
                }

                WidgetHaptics.complete(app)

                // Spring settle landing on fresh snapshot (~280ms)
                WidgetAnimators.animateTimeline(
                    durationMs = 280L,
                    frameIntervalMs = 34L,
                    interpolator = sweepOvershoot,
                ) { rawT, easedT ->
                    val wave = 0.60f + easedT.coerceIn(0f, 1.08f) * 0.40f
                    WidgetRenderExecutor.runRender {
                        BaseVitalsWidgetProvider.updateAllActive(
                            context = app,
                            waveProgress = wave,
                            haloProgress = rawT,
                            pressScale = 1f,
                            maxDimPx = if (rawT < 1f) 680 else 960,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                runCatching {
                    WidgetRenderExecutor.runRender {
                        BaseVitalsWidgetProvider.updateAllActive(app)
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
        for (i in 0 until 8) {
            val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
            val line = runCatching { if (f.canRead()) f.readText().trim() else "" }.getOrDefault("")
            val khz = line.toIntOrNull() ?: 0
            if (khz > maxKhz) maxKhz = khz
        }
        return maxKhz / 1000
    }

    private fun readPublicThermalTempC(): Float? {
        for (i in 0 until 20) {
            val dir = File("/sys/class/thermal/thermal_zone$i")
            val type = runCatching { File(dir, "type").takeIf { it.canRead() }?.readText()?.trim().orEmpty() }
                .getOrDefault("").lowercase(Locale.US)
            if (type.contains("cpu") || type.contains("soc") || type.contains("skin")) {
                val raw = runCatching { File(dir, "temp").takeIf { it.canRead() }?.readText()?.trim()?.toIntOrNull() }
                    .getOrNull() ?: continue
                val deg = if (raw > 1000) raw / 1000f else raw.toFloat()
                if (deg in 12f..115f) return deg
            }
        }
        return null
    }
}
