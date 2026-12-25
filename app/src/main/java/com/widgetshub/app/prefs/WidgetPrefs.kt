package com.widgetshub.app.prefs

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.SharedPreferences
import com.widgetshub.app.widgets.WidgetThemeStyle

/** Lightweight preferences backed by SharedPreferences across all WidgetsHub providers. */
object WidgetPrefs {

    private const val PREFS_NAME = "widgets_hub_prefs"

    const val THEME_AUTO = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    const val SHAPE_AUTO = 0
    const val SHAPE_CIRCLE = 1

    const val BOOST_SHAPE_AUTO = SHAPE_AUTO
    const val BOOST_SHAPE_CIRCLE = SHAPE_CIRCLE

    const val SURFACE_MODE_DEFAULT = 0
    const val SURFACE_MODE_SOLID = 1
    const val SURFACE_MODE_TRANSLUCENT = 2
    const val SURFACE_MODE_LIQUID_GLASS = 3

    const val TEXT_CONTRAST_AUTO = 0
    const val TEXT_CONTRAST_LIGHT = 1
    const val TEXT_CONTRAST_DARK = 2

    private const val KEY_SURFACE_MODE_GLOBAL = "surface_mode_global"
    private const val KEY_SURFACE_OPACITY_GLOBAL = "surface_opacity_global"
    private const val KEY_TEXT_CONTRAST_GLOBAL = "text_contrast_global"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // --- Root / Permission Cache ---

    fun wasRootKnownGranted(context: Context): Boolean =
        prefs(context).getBoolean("root_known_granted", false)

    fun setRootKnownGranted(context: Context, granted: Boolean) {
        prefs(context).edit().putBoolean("root_known_granted", granted).apply()
    }

    fun isBoostNonRootPromptDismissed(context: Context): Boolean =
        prefs(context).getBoolean("boost_non_root_prompt_dismissed", false)

    fun setBoostNonRootPromptDismissed(context: Context, dismissed: Boolean) {
        prefs(context).edit().putBoolean("boost_non_root_prompt_dismissed", dismissed).apply()
    }

    fun isTogglesWritePromptDismissed(context: Context): Boolean =
        prefs(context).getBoolean("toggles_write_prompt_dismissed", false)

    fun setTogglesWritePromptDismissed(context: Context, dismissed: Boolean) {
        prefs(context).edit().putBoolean("toggles_write_prompt_dismissed", dismissed).apply()
    }

    // --- Global Appearance & Haptics ---

    fun getRingerTheme(context: Context): Int =
        prefs(context).getInt("ringer_theme_mode", THEME_AUTO)

    fun setRingerTheme(context: Context, mode: Int) {
        prefs(context).edit().putInt("ringer_theme_mode", mode).apply()
    }

    fun isRingerHapticsEnabled(context: Context): Boolean =
        prefs(context).getBoolean("ringer_haptics", true)

    fun setRingerHapticsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("ringer_haptics", enabled).apply()
    }

    /** Resolves provider theme variant for [widgetId] when configured from launcher Settings. */
    fun resolveWidgetThemeStyle(context: Context, widgetId: Int): WidgetThemeStyle {
        if (widgetId <= 0) return WidgetThemeStyle.COLOR
        val providerCls = runCatching {
            AppWidgetManager.getInstance(context.applicationContext)
                ?.getAppWidgetInfo(widgetId)
                ?.provider
                ?.className
        }.getOrNull().orEmpty()
        return when {
            providerCls.contains("LiquidGlass") -> WidgetThemeStyle.LIQUID_GLASS
            providerCls.contains("MaterialYou") -> WidgetThemeStyle.MATERIAL_YOU
            providerCls.contains("Monochrome") -> WidgetThemeStyle.MONOCHROME
            else -> WidgetThemeStyle.COLOR
        }
    }

    fun getRawSurfaceModeOverride(context: Context, widgetId: Int = -1): Int {
        val sp = prefs(context)
        val global = sp.getInt(KEY_SURFACE_MODE_GLOBAL, SURFACE_MODE_DEFAULT)
        return if (widgetId > 0) sp.getInt("surface_mode_id_$widgetId", global) else global
    }

    fun getEffectiveSurfaceMode(
        context: Context,
        widgetId: Int,
        themeStyle: WidgetThemeStyle,
    ): Int {
        val raw = getRawSurfaceModeOverride(context, widgetId)
        if (raw != SURFACE_MODE_DEFAULT) return raw
        return if (themeStyle == WidgetThemeStyle.LIQUID_GLASS) {
            SURFACE_MODE_LIQUID_GLASS
        } else {
            SURFACE_MODE_SOLID
        }
    }

    fun getDefaultOpacityPct(effectiveMode: Int): Int = when (effectiveMode) {
        SURFACE_MODE_LIQUID_GLASS -> 38
        SURFACE_MODE_TRANSLUCENT -> 50
        else -> 100
    }

    fun getSurfaceOpacityPct(
        context: Context,
        widgetId: Int,
        effectiveMode: Int,
    ): Int {
        val sp = prefs(context)
        val perWidget = if (widgetId > 0) sp.getInt("surface_opacity_id_$widgetId", -1) else -1
        if (perWidget in 0..100) return perWidget
        val rawOverride = getRawSurfaceModeOverride(context, widgetId)
        val globalOpacity = sp.getInt(KEY_SURFACE_OPACITY_GLOBAL, -1)
        if (rawOverride != SURFACE_MODE_DEFAULT && globalOpacity in 0..100) {
            return globalOpacity
        }
        return getDefaultOpacityPct(effectiveMode)
    }

    fun getTextContrastMode(context: Context, widgetId: Int = -1): Int {
        val sp = prefs(context)
        val global = sp.getInt(KEY_TEXT_CONTRAST_GLOBAL, TEXT_CONTRAST_AUTO)
        return if (widgetId > 0) sp.getInt("text_contrast_id_$widgetId", global) else global
    }

    fun saveSurfaceAppearance(
        context: Context,
        widgetId: Int,
        surfaceMode: Int,
        opacityPct: Int,
        textContrastMode: Int,
        applyToAll: Boolean,
    ) {
        val sp = prefs(context)
        val clampedOpacity = opacityPct.coerceIn(0, 100)
        val editor = sp.edit()
        if (widgetId > 0) {
            editor.putInt("surface_mode_id_$widgetId", surfaceMode)
            editor.putInt("surface_opacity_id_$widgetId", clampedOpacity)
            editor.putInt("text_contrast_id_$widgetId", textContrastMode)
        }
        if (applyToAll || widgetId <= 0) {
            sp.all.keys.forEach { key ->
                if (
                    key.startsWith("surface_mode_id_") ||
                    key.startsWith("surface_opacity_id_") ||
                    key.startsWith("text_contrast_id_")
                ) {
                    editor.remove(key)
                }
            }
            editor.putInt(KEY_SURFACE_MODE_GLOBAL, surfaceMode)
            if (surfaceMode == SURFACE_MODE_DEFAULT) {
                editor.remove(KEY_SURFACE_OPACITY_GLOBAL)
            } else {
                editor.putInt(KEY_SURFACE_OPACITY_GLOBAL, clampedOpacity)
            }
            editor.putInt(KEY_TEXT_CONTRAST_GLOBAL, textContrastMode)
        }
        editor.apply()
    }

    // --- Digital Clock Widget ---

    fun isClockShowDate(context: Context): Boolean =
        prefs(context).getBoolean("clock_show_date", true)

    fun setClockShowDate(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean("clock_show_date", show).apply()
    }

    fun isClockDarkText(context: Context): Boolean =
        prefs(context).getBoolean("clock_dark_text", false)

    fun getClockFont(context: Context, widgetId: Int = -1): Int {
        val sp = prefs(context)
        val def = sp.getInt("clock_font_id", 0)
        return if (widgetId > 0) sp.getInt("clock_font_id_$widgetId", def) else def
    }

    fun setClockFont(context: Context, fontId: Int, widgetId: Int = -1) {
        val editor = prefs(context).edit().putInt("clock_font_id", fontId)
        if (widgetId > 0) {
            editor.putInt("clock_font_id_$widgetId", fontId)
        }
        editor.apply()
    }

    // --- Dynamic Weather Pill & Square Forecast Widgets ---

    fun getWeatherCity(context: Context): String {
        val sealed = SensitivePrefsCrypto.getDecrypted(context, "enc_weather_city").trim()
        if (sealed.isNotEmpty()) return sealed
        val legacy = prefs(context).getString("weather_city", "")?.trim().orEmpty()
        if (legacy.isNotEmpty()) {
            SensitivePrefsCrypto.putEncrypted(context, "enc_weather_city", legacy)
            prefs(context).edit().remove("weather_city").apply()
        }
        return legacy
    }

    fun setWeatherCity(context: Context, city: String) {
        val cleaned = city.trim()
        SensitivePrefsCrypto.putEncrypted(context, "enc_weather_city", cleaned)
        prefs(context).edit().remove("weather_city").apply()
    }

    fun isWeatherFahrenheit(context: Context): Boolean =
        prefs(context).getBoolean("weather_fahrenheit", false)

    fun setWeatherFahrenheit(context: Context, fahrenheit: Boolean) {
        prefs(context).edit().putBoolean("weather_fahrenheit", fahrenheit).apply()
    }

    fun getWeatherRefreshMinutes(context: Context): Int =
        prefs(context).getInt("weather_refresh_minutes", 30)

    fun setWeatherRefreshMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt("weather_refresh_minutes", minutes).apply()
    }

    fun getCachedTemp(context: Context): String =
        prefs(context).getString("weather_cached_temp", "").orEmpty()

    fun getCachedCondition(context: Context): String =
        prefs(context).getString("weather_cached_condition", "").orEmpty()

    fun getCachedResolvedCity(context: Context): String {
        val sealed = SensitivePrefsCrypto.getDecrypted(context, "enc_weather_resolved_city")
        if (sealed.isNotEmpty()) return sealed
        val legacy = prefs(context).getString("weather_cached_resolved_city", "").orEmpty()
        if (legacy.isNotEmpty()) {
            SensitivePrefsCrypto.putEncrypted(context, "enc_weather_resolved_city", legacy)
            prefs(context).edit().remove("weather_cached_resolved_city").apply()
        }
        return legacy
    }

    fun getCachedCode(context: Context): Int =
        prefs(context).getInt("weather_cached_code", 0)

    fun getCachedIsDay(context: Context): Boolean =
        prefs(context).getBoolean("weather_cached_is_day", true)

    fun getCachedHighTemp(context: Context): String =
        prefs(context).getString("weather_cached_high", "").orEmpty()

    fun getCachedLowTemp(context: Context): String =
        prefs(context).getString("weather_cached_low", "").orEmpty()

    fun getCachedFeelsLike(context: Context): String =
        prefs(context).getString("weather_cached_feels_like", "").orEmpty()

    fun getCachedHumidity(context: Context): String =
        prefs(context).getString("weather_cached_humidity", "").orEmpty()

    fun getCachedForecast(context: Context): String =
        prefs(context).getString("weather_cached_forecast", "").orEmpty()

    fun getCachedHourly(context: Context): String =
        prefs(context).getString("weather_cached_hourly", "").orEmpty()

    fun getCachedSunrise(context: Context): String =
        prefs(context).getString("weather_cached_sunrise", "").orEmpty()

    fun getCachedSunset(context: Context): String =
        prefs(context).getString("weather_cached_sunset", "").orEmpty()

    fun getCachedWind(context: Context): String =
        prefs(context).getString("weather_cached_wind", "").orEmpty()

    fun getCachedPrecipToday(context: Context): Int =
        prefs(context).getInt("weather_cached_precip_today", -1)

    fun saveCachedWeather(
        context: Context,
        temp: String,
        condition: String,
        resolvedCity: String,
        code: Int,
        isDay: Boolean,
        highTemp: String,
        lowTemp: String,
        feelsLike: String,
        humidity: String,
        forecastEncoded: String,
        hourlyEncoded: String = "",
        sunrise: String = "",
        sunset: String = "",
        wind: String = "",
        precipToday: Int = -1,
    ) {
        SensitivePrefsCrypto.putEncrypted(context, "enc_weather_resolved_city", resolvedCity)
        prefs(context).edit()
            .remove("weather_cached_resolved_city")
            .putString("weather_cached_temp", temp)
            .putString("weather_cached_condition", condition)
            .putInt("weather_cached_code", code)
            .putBoolean("weather_cached_is_day", isDay)
            .putString("weather_cached_high", highTemp)
            .putString("weather_cached_low", lowTemp)
            .putString("weather_cached_feels_like", feelsLike)
            .putString("weather_cached_humidity", humidity)
            .putString("weather_cached_forecast", forecastEncoded)
            .putString("weather_cached_hourly", hourlyEncoded)
            .putString("weather_cached_sunrise", sunrise)
            .putString("weather_cached_sunset", sunset)
            .putString("weather_cached_wind", wind)
            .putInt("weather_cached_precip_today", precipToday)
            .apply()
    }

    // --- Boost & Clean Widgets ---

    fun getBoostLastStatus(context: Context): String =
        prefs(context).getString("boost_last_status", "").orEmpty()

    fun getBoostLastTimestamp(context: Context): Long =
        prefs(context).getLong("boost_last_timestamp", 0L)

    fun getBoostCelebrationUntil(context: Context): Long =
        prefs(context).getLong("boost_celebration_until", 0L)

    fun saveBoostSummary(
        context: Context,
        summary: String,
        timestampMs: Long,
        celebrationDurationMs: Long = 4200L,
    ) {
        prefs(context).edit()
            .putString("boost_last_status", summary)
            .putLong("boost_last_timestamp", timestampMs)
            .putLong("boost_celebration_until", timestampMs + celebrationDurationMs)
            .apply()
    }

    fun clearBoostCelebration(context: Context) {
        prefs(context).edit().putLong("boost_celebration_until", 0L).apply()
    }

    fun getBoostShape(context: Context, widgetId: Int = -1): Int {
        val sp = prefs(context)
        val fallback = sp.getInt("boost_shape_mode", BOOST_SHAPE_AUTO)
        if (widgetId > 0) {
            return sp.getInt("boost_shape_mode_$widgetId", fallback)
        }
        return fallback
    }

    fun setBoostShape(context: Context, shape: Int, widgetId: Int = -1) {
        val editor = prefs(context).edit().putInt("boost_shape_mode", shape)
        if (widgetId > 0) {
            editor.putInt("boost_shape_mode_$widgetId", shape)
        }
        editor.apply()
    }

    // --- System Vitals Telemetry Widgets ---

    fun isVitalsFahrenheit(context: Context): Boolean =
        prefs(context).getBoolean("vitals_fahrenheit", false)

    fun setVitalsFahrenheit(context: Context, fahrenheit: Boolean) {
        prefs(context).edit().putBoolean("vitals_fahrenheit", fahrenheit).apply()
    }

    fun isVitalsShowPower(context: Context): Boolean =
        prefs(context).getBoolean("vitals_show_power", true)

    fun setVitalsShowPower(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean("vitals_show_power", show).apply()
    }

    fun isVitalsShowBattery(context: Context): Boolean =
        prefs(context).getBoolean("vitals_show_battery", true)

    fun isVitalsShowCpu(context: Context): Boolean =
        prefs(context).getBoolean("vitals_show_cpu", true)

    fun isVitalsShowRam(context: Context): Boolean =
        prefs(context).getBoolean("vitals_show_ram", true)

    fun isVitalsShowStorage(context: Context): Boolean =
        prefs(context).getBoolean("vitals_show_storage", true)

    fun setVitalsVisibleItems(
        context: Context,
        showBattery: Boolean,
        showCpu: Boolean,
        showRam: Boolean,
        showStorage: Boolean,
    ) {
        val safeBattery = if (!showBattery && !showCpu && !showRam && !showStorage) true else showBattery
        prefs(context).edit()
            .putBoolean("vitals_show_battery", safeBattery)
            .putBoolean("vitals_show_cpu", showCpu)
            .putBoolean("vitals_show_ram", showRam)
            .putBoolean("vitals_show_storage", showStorage)
            .apply()
    }

    fun getCachedCpuMaxMhz(context: Context): Int =
        prefs(context).getInt("vitals_cpu_max_mhz", 0)

    fun getCachedSocTempC(context: Context): Float =
        prefs(context).getFloat("vitals_soc_temp_c", Float.NaN)

    fun saveCachedVitalsCpu(context: Context, cpuMaxMhz: Int, socTempC: Float) {
        prefs(context).edit()
            .putInt("vitals_cpu_max_mhz", cpuMaxMhz)
            .putFloat("vitals_soc_temp_c", socTempC)
            .apply()
    }

    // --- Quick Toggles Capsule Widgets ---

    fun isTorchCachedOn(context: Context): Boolean =
        prefs(context).getBoolean("toggles_torch_on", false)

    fun setTorchCachedOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("toggles_torch_on", on).apply()
    }

    fun getSavedScreenTimeoutMs(context: Context): Int =
        prefs(context).getInt("toggles_saved_timeout_ms", 60_000)

    fun setSavedScreenTimeoutMs(context: Context, timeoutMs: Int) {
        prefs(context).edit().putInt("toggles_saved_timeout_ms", timeoutMs).apply()
    }

    fun isCaffeineActive(context: Context): Boolean =
        prefs(context).getBoolean("toggles_caffeine_active", false)

    fun setCaffeineActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean("toggles_caffeine_active", active).apply()
    }

    // --- Focus Pomodoro Timer Widgets ---

    const val FOCUS_PHASE_FOCUS = 0
    const val FOCUS_PHASE_SHORT_BREAK = 1
    const val FOCUS_PHASE_LONG_BREAK = 2

    /** Legacy single preset (v2.0.x). Still written so older readers stay consistent. */
    fun getFocusPresetMinutes(context: Context): Int =
        prefs(context).getInt("focus_preset_minutes", 25).coerceIn(1, 90)

    fun setFocusPresetMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt("focus_preset_minutes", minutes.coerceIn(1, 90)).apply()
    }

    fun getFocusLengthMin(context: Context): Int {
        val sp = prefs(context)
        val stored = sp.getInt("focus_len_min", -1)
        if (stored in 1..180) return stored
        // First run after the update: keep a custom focus length the user picked in v2.0.x.
        val legacy = sp.getInt("focus_preset_minutes", 25)
        val wasBreak = sp.getBoolean("focus_break_phase", false)
        return if (!wasBreak && legacy in 10..90) legacy else 25
    }

    fun getFocusShortBreakMin(context: Context): Int =
        prefs(context).getInt("focus_short_min", 5).coerceIn(1, 60)

    fun getFocusLongBreakMin(context: Context): Int =
        prefs(context).getInt("focus_long_min", 15).coerceIn(1, 90)

    fun getFocusRounds(context: Context): Int =
        prefs(context).getInt("focus_rounds", 4).coerceIn(2, 6)

    fun isFocusAutoStart(context: Context): Boolean =
        prefs(context).getBoolean("focus_auto_start", false)

    fun saveFocusPlan(
        context: Context,
        focusMin: Int,
        shortBreakMin: Int,
        longBreakMin: Int,
        rounds: Int,
        autoStart: Boolean,
    ) {
        prefs(context).edit()
            .putInt("focus_len_min", focusMin.coerceIn(1, 180))
            .putInt("focus_short_min", shortBreakMin.coerceIn(1, 60))
            .putInt("focus_long_min", longBreakMin.coerceIn(1, 90))
            .putInt("focus_rounds", rounds.coerceIn(2, 6))
            .putBoolean("focus_auto_start", autoStart)
            .apply()
    }

    fun getFocusPhaseMinutes(context: Context, phase: Int): Int = when (phase) {
        FOCUS_PHASE_SHORT_BREAK -> getFocusShortBreakMin(context)
        FOCUS_PHASE_LONG_BREAK -> getFocusLongBreakMin(context)
        else -> getFocusLengthMin(context)
    }

    fun getFocusPhase(context: Context): Int {
        val sp = prefs(context)
        if (sp.contains("focus_phase")) {
            return sp.getInt("focus_phase", FOCUS_PHASE_FOCUS)
                .coerceIn(FOCUS_PHASE_FOCUS, FOCUS_PHASE_LONG_BREAK)
        }
        return if (sp.getBoolean("focus_break_phase", false)) FOCUS_PHASE_SHORT_BREAK else FOCUS_PHASE_FOCUS
    }

    /** Focus rounds finished in the current cycle (resets after the long break). */
    fun getFocusCyclePos(context: Context): Int =
        prefs(context).getInt("focus_cycle_pos", 0).coerceAtLeast(0)

    fun isFocusRunning(context: Context): Boolean =
        prefs(context).getBoolean("focus_running", false)

    fun getFocusEndElapsedMs(context: Context): Long =
        prefs(context).getLong("focus_end_elapsed_ms", 0L)

    fun getFocusRemainingMs(context: Context): Long =
        prefs(context).getLong("focus_remaining_ms", -1L)

    fun isFocusBreakPhase(context: Context): Boolean =
        getFocusPhase(context) != FOCUS_PHASE_FOCUS

    private fun todayKey(): Long = java.time.LocalDate.now().toEpochDay()

    fun getFocusTodayCount(context: Context): Int {
        val sp = prefs(context)
        return if (sp.getLong("focus_today_day", -1L) == todayKey()) sp.getInt("focus_today_count", 0) else 0
    }

    fun getFocusTodayMs(context: Context): Long {
        val sp = prefs(context)
        return if (sp.getLong("focus_today_day", -1L) == todayKey()) sp.getLong("focus_today_ms", 0L) else 0L
    }

    fun addFocusToday(context: Context, focusMs: Long) {
        val count = getFocusTodayCount(context) + 1
        val ms = getFocusTodayMs(context) + focusMs.coerceAtLeast(0L)
        prefs(context).edit()
            .putLong("focus_today_day", todayKey())
            .putInt("focus_today_count", count)
            .putLong("focus_today_ms", ms)
            .putInt("focus_completed_sessions", prefs(context).getInt("focus_completed_sessions", 0) + 1)
            .apply()
    }

    fun getFocusShape(context: Context, widgetId: Int = -1): Int {
        val sp = prefs(context)
        return if (widgetId > 0) {
            sp.getInt("focus_shape_mode_$widgetId", sp.getInt("focus_shape_mode", SHAPE_AUTO))
        } else {
            sp.getInt("focus_shape_mode", SHAPE_AUTO)
        }
    }

    fun setFocusShape(context: Context, shape: Int, widgetId: Int = -1) {
        val editor = prefs(context).edit()
        if (widgetId > 0) {
            editor.putInt("focus_shape_mode_$widgetId", shape)
        } else {
            editor.putInt("focus_shape_mode", shape)
        }
        editor.apply()
    }

    fun saveFocusState(
        context: Context,
        running: Boolean,
        endElapsedMs: Long,
        remainingMs: Long,
        phase: Int,
        cyclePos: Int = getFocusCyclePos(context),
    ) {
        prefs(context).edit()
            .putBoolean("focus_running", running)
            .putLong("focus_end_elapsed_ms", endElapsedMs)
            .putLong("focus_remaining_ms", remainingMs.coerceAtLeast(0L))
            .putInt("focus_phase", phase)
            .putBoolean("focus_break_phase", phase != FOCUS_PHASE_FOCUS)
            .putInt("focus_cycle_pos", cyclePos.coerceAtLeast(0))
            .putInt("focus_preset_minutes", getFocusPhaseMinutes(context, phase).coerceIn(1, 90))
            .apply()
    }

    /** Removes all per-widget-ID overrides when widgets are deleted from the launcher. */
    fun clearWidgetIds(context: Context, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val editor = prefs(context).edit()
        for (id in appWidgetIds) {
            if (id <= 0) continue
            editor.remove("surface_mode_id_$id")
                .remove("surface_opacity_id_$id")
                .remove("text_contrast_id_$id")
                .remove("clock_font_id_$id")
                .remove("boost_shape_mode_$id")
                .remove("focus_shape_mode_$id")
        }
        editor.apply()
    }
}
