package com.widgetshub.app.widgets.weather

import android.content.Context
import com.widgetshub.app.prefs.WidgetPrefs

/** Everything a weather widget draws, read once from the encrypted cache (or sample data). */
data class WeatherData(
    val hasCity: Boolean,
    val city: String,
    val temp: String,
    val condition: String,
    val code: Int,
    val isDay: Boolean,
    val high: String,
    val low: String,
    val feelsLike: String,
    val humidity: String,
    val wind: String,
    val precipToday: Int,
    val sunrise: String,
    val sunset: String,
    val days: List<WeatherFormatter.ForecastDay>,
    val hours: List<WeatherFormatter.HourSlot>,
    val isSample: Boolean = false,
) {
    val hasData: Boolean get() = hasCity && temp.isNotEmpty()

    companion object {
        fun fromPrefs(context: Context): WeatherData {
            val city = WidgetPrefs.getWeatherCity(context)
            val hasCity = city.isNotEmpty()
            val code = WidgetPrefs.getCachedCode(context)
            val isDay = WidgetPrefs.getCachedIsDay(context)
            return WeatherData(
                hasCity = hasCity,
                city = if (hasCity) WidgetPrefs.getCachedResolvedCity(context).ifBlank { city } else "",
                temp = if (hasCity) WidgetPrefs.getCachedTemp(context) else "",
                condition = WidgetPrefs.getCachedCondition(context)
                    .ifBlank { WeatherFormatter.wmoToConditionLabel(code, isDay) },
                code = code,
                isDay = isDay,
                high = WidgetPrefs.getCachedHighTemp(context),
                low = WidgetPrefs.getCachedLowTemp(context),
                feelsLike = WidgetPrefs.getCachedFeelsLike(context),
                humidity = WidgetPrefs.getCachedHumidity(context),
                wind = WidgetPrefs.getCachedWind(context),
                precipToday = WidgetPrefs.getCachedPrecipToday(context),
                sunrise = WidgetPrefs.getCachedSunrise(context),
                sunset = WidgetPrefs.getCachedSunset(context),
                days = WeatherFormatter.decodeForecast(WidgetPrefs.getCachedForecast(context)),
                hours = WeatherFormatter.decodeHourly(WidgetPrefs.getCachedHourly(context)),
            )
        }

        /** Shown in the app's widget gallery before a city is set, so previews look real. */
        fun sample(fahrenheit: Boolean): WeatherData {
            fun t(c: Int) = if (fahrenheit) "${(c * 9 / 5) + 32}°" else "$c°"
            val unit = if (fahrenheit) "°F" else "°C"
            val nowTemp = 22
            return WeatherData(
                hasCity = true,
                city = "Lisbon",
                temp = "${if (fahrenheit) (nowTemp * 9 / 5) + 32 else nowTemp}$unit",
                condition = "Partly Cloudy",
                code = 2,
                isDay = true,
                high = t(25),
                low = t(16),
                feelsLike = t(23),
                humidity = "58%",
                wind = if (fahrenheit) "8 mph" else "13 km/h",
                precipToday = 20,
                sunrise = "07:48",
                sunset = "17:22",
                days = listOf(
                    WeatherFormatter.ForecastDay("Today", 2, t(25), t(16), 20),
                    WeatherFormatter.ForecastDay("Fri", 61, t(21), t(15), 70),
                    WeatherFormatter.ForecastDay("Sat", 3, t(19), t(13), 30),
                    WeatherFormatter.ForecastDay("Sun", 0, t(23), t(14), 0),
                ),
                hours = listOf(
                    WeatherFormatter.HourSlot(14, 2, t(22), 10, true),
                    WeatherFormatter.HourSlot(15, 2, t(23), 10, true),
                    WeatherFormatter.HourSlot(16, 3, t(22), 20, true),
                    WeatherFormatter.HourSlot(17, 61, t(20), 40, true),
                    WeatherFormatter.HourSlot(18, 61, t(19), 50, false),
                    WeatherFormatter.HourSlot(19, 3, t(18), 30, false),
                ),
                isSample = true,
            )
        }
    }
}
