package com.widgetshub.app

import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetAnimators
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.boost.BoostController
import com.widgetshub.app.widgets.focus.FocusTimerController
import com.widgetshub.app.widgets.vitals.VitalsController
import com.widgetshub.app.widgets.weather.WeatherFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetHelpersTest {

    @Test
    fun surfaceDefaultOpacitiesMatchMode() {
        assertEquals(100, WidgetPrefs.getDefaultOpacityPct(WidgetPrefs.SURFACE_MODE_SOLID))
        assertEquals(50, WidgetPrefs.getDefaultOpacityPct(WidgetPrefs.SURFACE_MODE_TRANSLUCENT))
        assertEquals(38, WidgetPrefs.getDefaultOpacityPct(WidgetPrefs.SURFACE_MODE_LIQUID_GLASS))
    }

    @Test
    fun boostFormatSizeShortFormatsUnitsCleanly() {
        assertEquals("0 KB", BoostController.formatSizeShort(-40L))
        assertEquals("512 KB", BoostController.formatSizeShort(512L * 1024L))
        assertEquals("156 MB", BoostController.formatSizeShort(156L * 1024L * 1024L))
        assertEquals("2.5 GB", BoostController.formatSizeShort((2.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun focusFormatDurationRoundsUpSecondsCleanly() {
        assertEquals("25:00", FocusTimerController.formatDuration(25L * 60_000L))
        assertEquals("00:05", FocusTimerController.formatDuration(4_200L))
        assertEquals("00:00", FocusTimerController.formatDuration(0L))
    }

    @Test
    fun vitalsFormatTempSupportsCelsiusAndFahrenheit() {
        assertEquals("36.5°C", VitalsController.formatTemp(36.5f, fahrenheit = false))
        assertEquals("98°F", VitalsController.formatTemp(36.67f, fahrenheit = true))
    }

    @Test
    fun weatherForecastRoundTripsCleanly() {
        val sample = listOf(
            WeatherFormatter.ForecastDay("Today", 0, "31°", "22°"),
            WeatherFormatter.ForecastDay("Tue", 61, "28°", "20°"),
            WeatherFormatter.ForecastDay("Wed", 95, "26°", "19°"),
        )
        val encoded = WeatherFormatter.encodeForecast(sample)
        val decoded = WeatherFormatter.decodeForecast(encoded)
        assertEquals(sample, decoded)
        assertEquals("Today", WeatherFormatter.formatDayLabel("2026-12-07", 0))
        assertTrue(WeatherFormatter.formatDayLabel("2026-12-08", 1).isNotBlank())
    }

    @Test
    fun weatherHourlyAndRainRoundTrip() {
        val hours = listOf(
            WeatherFormatter.HourSlot(14, 2, "22°", 10, true),
            WeatherFormatter.HourSlot(23, 61, "-3°", 80, false),
        )
        assertEquals(hours, WeatherFormatter.decodeHourly(WeatherFormatter.encodeHourly(hours)))
        val days = listOf(WeatherFormatter.ForecastDay("Today", 61, "12°", "4°", 70))
        assertEquals(days, WeatherFormatter.decodeForecast(WeatherFormatter.encodeForecast(days)))
        // Caches written by v2.0.x (no rain field) still decode.
        assertEquals(-1, WeatherFormatter.decodeForecast("Today|0|31°|22°")[0].precipPct)
        assertEquals(-4, WeatherFormatter.parseTemp("-4°"))
        assertEquals(22, WeatherFormatter.parseTemp("22°C"))
    }

    @Test
    fun focusElapsedGuardRejectsPostRebootValues() {
        val total = 25L * 60_000L
        assertTrue(FocusTimerController.isRemainingElapsedValid(total, total))
        assertTrue(FocusTimerController.isRemainingElapsedValid(1_000L, total))
        assertFalse(FocusTimerController.isRemainingElapsedValid(0L, total))
        assertFalse(FocusTimerController.isRemainingElapsedValid(-500L, total))
        assertFalse(FocusTimerController.isRemainingElapsedValid(total + 60_000L, total))
    }

    @Test
    fun tactilePressScaleStartsAndLandsAtOneWithoutClipping() {
        assertEquals(1f, WidgetAnimators.tactilePressScale(0L, 200L, 0.028f), 0.0001f)
        val mid = WidgetAnimators.tactilePressScale(100L, 200L, 0.028f)
        assertEquals(0.972f, mid, 0.0005f)
        assertEquals(1f, WidgetAnimators.tactilePressScale(200L, 200L, 0.028f), 0.0001f)
        assertEquals(1f, WidgetAnimators.tactilePressScale(350L, 200L, 0.028f), 0.0001f)
    }

    @Test
    fun vitalsDisplaySignatureDetectsVisibleChangesOnly() {
        val base = VitalsController.VitalsSnapshot(
            batteryPct = 80,
            isCharging = false,
            batteryTempC = 32.1f,
            batteryWatts = 5.2f,
            currentMa = -450,
            thermalLabel = "Cool",
            socTempC = 36.4f,
            cpuMaxMhz = 1800,
            ramUsedPct = 55,
            ramFreeBytes = 4L * 1024 * 1024 * 1024,
            storageUsedPct = 42,
            storageFreeBytes = 64L * 1024 * 1024 * 1024,
            hasRootTelemetry = true,
        )
        assertEquals(
            VitalsController.signatureOf(base),
            VitalsController.signatureOf(base.copy(batteryWatts = 5.4f, cpuMaxMhz = 1820)),
        )
        assertNotEquals(
            VitalsController.signatureOf(base),
            VitalsController.signatureOf(base.copy(batteryPct = 79)),
        )
        assertNotEquals(
            VitalsController.signatureOf(base),
            VitalsController.signatureOf(base.copy(ramUsedPct = 56)),
        )
    }

    @Test
    fun orientationBoxDefaultsWhenOptionsMissing() {
        assertEquals(
            156f to 58f,
            WidgetSizeUtils.resolveOrientationBoxDp(null, isLandscape = false, 156f, 58f),
        )
        assertEquals(
            156f to 58f,
            WidgetSizeUtils.resolveOrientationBoxDp(null, isLandscape = true, 156f, 58f),
        )
    }
}
