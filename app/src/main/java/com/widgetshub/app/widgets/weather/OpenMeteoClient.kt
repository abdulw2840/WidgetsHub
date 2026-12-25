package com.widgetshub.app.widgets.weather

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Open-Meteo geocoding + current conditions, next hours and a 4-day forecast (no API key). */
object OpenMeteoClient {

    data class WeatherResult(
        val tempText: String,
        val conditionLabel: String,
        val resolvedCity: String,
        val code: Int,
        val isDay: Boolean,
        val highTemp: String,
        val lowTemp: String,
        val feelsLike: String,
        val humidity: String,
        val forecastEncoded: String,
        val hourlyEncoded: String = "",
        val sunrise: String = "",
        val sunset: String = "",
        val wind: String = "",
        val precipToday: Int = -1,
    )

    private const val HOURS = 12

    suspend fun fetchWeather(city: String, useFahrenheit: Boolean): WeatherResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(city.trim(), "UTF-8")
                val geoJson = httpGet(
                    "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json",
                )
                val results = JSONObject(geoJson).optJSONArray("results") ?: return@withContext null
                if (results.length() == 0) return@withContext null

                val first = results.getJSONObject(0)
                val lat = first.getDouble("latitude")
                val lon = first.getDouble("longitude")
                val resolvedName = first.optString("name", city.trim()).ifBlank { city.trim() }

                val unitParam = if (useFahrenheit) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""
                val weatherJson = httpGet(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,wind_speed_10m" +
                        "&hourly=temperature_2m,weather_code,precipitation_probability,is_day" +
                        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
                        "&forecast_days=4&forecast_hours=${HOURS + 2}$unitParam&timezone=auto",
                )
                val root = JSONObject(weatherJson)
                val current = root.getJSONObject("current")
                val temp = current.getDouble("temperature_2m").roundToInt()
                val code = current.optInt("weather_code", 0)
                val isDay = current.optInt("is_day", 1) == 1
                val feelsLikeVal = current.optDouble("apparent_temperature", temp.toDouble()).roundToInt()
                val humidityVal = current.optInt("relative_humidity_2m", -1)
                val windVal = current.optDouble("wind_speed_10m", Double.NaN)
                val currentTime = current.optString("time", "")
                val condition = WeatherFormatter.wmoToConditionLabel(code, isDay)
                val unitSuffix = if (useFahrenheit) "°F" else "°C"

                // Daily
                val daily = root.optJSONObject("daily")
                val forecastList = ArrayList<WeatherFormatter.ForecastDay>(4)
                var todayHigh = ""
                var todayLow = ""
                var precipToday = -1
                var sunrise = ""
                var sunset = ""
                if (daily != null) {
                    val times = daily.optJSONArray("time")
                    val codes = daily.optJSONArray("weather_code")
                    val maxTemps = daily.optJSONArray("temperature_2m_max")
                    val minTemps = daily.optJSONArray("temperature_2m_min")
                    val pops = daily.optJSONArray("precipitation_probability_max")
                    val count = times?.length() ?: 0
                    for (i in 0 until count.coerceAtMost(4)) {
                        val maxStr = "${maxTemps.numberOr(i, temp.toDouble()).roundToInt()}°"
                        val minStr = "${minTemps.numberOr(i, temp.toDouble()).roundToInt()}°"
                        val pop = pops.intOr(i, -1)
                        if (i == 0) {
                            todayHigh = maxStr
                            todayLow = minStr
                            precipToday = pop
                        }
                        forecastList.add(
                            WeatherFormatter.ForecastDay(
                                dayLabel = WeatherFormatter.formatDayLabel(times?.optString(i).orEmpty(), i),
                                wmoCode = codes.intOr(i, code),
                                highTemp = maxStr,
                                lowTemp = minStr,
                                precipPct = pop,
                            ),
                        )
                    }
                    sunrise = daily.optJSONArray("sunrise")?.optString(0).orEmpty().substringAfter('T', "")
                    sunset = daily.optJSONArray("sunset")?.optString(0).orEmpty().substringAfter('T', "")
                }

                // Hourly, starting at the current hour at the location.
                val hours = ArrayList<WeatherFormatter.HourSlot>(HOURS)
                val hourly = root.optJSONObject("hourly")
                val hTimes = hourly?.optJSONArray("time")
                if (hourly != null && hTimes != null) {
                    val temps = hourly.optJSONArray("temperature_2m")
                    val codes = hourly.optJSONArray("weather_code")
                    val pops = hourly.optJSONArray("precipitation_probability")
                    val days = hourly.optJSONArray("is_day")
                    val nowHourKey = currentTime.take(13) // yyyy-MM-ddTHH
                    val count = hTimes.length()
                    var i = 0
                    while (i < count && nowHourKey.isNotEmpty() && hTimes.optString(i).take(13) < nowHourKey) i++
                    while (i < count && hours.size < HOURS) {
                        val hour = hTimes.optString(i).substringAfter('T', "").take(2).toIntOrNull()
                        if (hour != null) {
                            hours.add(
                                WeatherFormatter.HourSlot(
                                    hour = hour,
                                    wmoCode = codes.intOr(i, code),
                                    temp = "${temps.numberOr(i, temp.toDouble()).roundToInt()}°",
                                    precipPct = pops.intOr(i, -1),
                                    isDay = days.intOr(i, 1) == 1,
                                ),
                            )
                        }
                        i++
                    }
                }

                WeatherResult(
                    tempText = "$temp$unitSuffix",
                    conditionLabel = condition,
                    resolvedCity = resolvedName,
                    code = code,
                    isDay = isDay,
                    highTemp = todayHigh,
                    lowTemp = todayLow,
                    feelsLike = "$feelsLikeVal°",
                    humidity = if (humidityVal >= 0) "$humidityVal%" else "",
                    forecastEncoded = WeatherFormatter.encodeForecast(forecastList),
                    hourlyEncoded = WeatherFormatter.encodeHourly(hours),
                    sunrise = sunrise,
                    sunset = sunset,
                    wind = if (windVal.isNaN()) "" else "${windVal.roundToInt()} ${if (useFahrenheit) "mph" else "km/h"}",
                    precipToday = precipToday,
                )
            }.getOrNull()
        }

    private fun JSONArray?.numberOr(i: Int, fallback: Double): Double {
        if (this == null || i >= length() || isNull(i)) return fallback
        return optDouble(i, fallback).takeIf { !it.isNaN() } ?: fallback
    }

    private fun JSONArray?.intOr(i: Int, fallback: Int): Int {
        if (this == null || i >= length() || isNull(i)) return fallback
        return optInt(i, fallback)
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            requestMethod = "GET"
        }
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
