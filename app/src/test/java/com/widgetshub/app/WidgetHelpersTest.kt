package com.widgetshub.app

import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.boost.BoostController
import com.widgetshub.app.widgets.focus.FocusTimerController
import com.widgetshub.app.widgets.vitals.VitalsController
import com.widgetshub.app.widgets.weather.WeatherFormatter
import org.junit.Assert.assertEquals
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
}
