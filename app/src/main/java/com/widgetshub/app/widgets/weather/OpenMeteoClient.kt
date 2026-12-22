package com.widgetshub.app.widgets.weather

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Open-Meteo geocoding + current + 4-day daily forecast client. */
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
    )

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

                val unitParam = if (useFahrenheit) "&temperature_unit=fahrenheit" else ""
                val weatherJson = httpGet(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=4$unitParam&timezone=auto",
                )
                val root = JSONObject(weatherJson)
                val current = root.getJSONObject("current")
                val temp = current.getDouble("temperature_2m").roundToInt()
                val code = current.optInt("weather_code", 0)
                val isDay = current.optInt("is_day", 1) == 1
                val feelsLikeVal = current.optDouble("apparent_temperature", temp.toDouble()).roundToInt()
                val humidityVal = current.optInt("relative_humidity_2m", -1)
                val condition = WeatherFormatter.wmoToConditionLabel(code, isDay)
                val unitSuffix = if (useFahrenheit) "°F" else "°C"

                val daily = root.optJSONObject("daily")
                val forecastList = ArrayList<WeatherFormatter.ForecastDay>(4)
                var todayHigh = ""
                var todayLow = ""
                if (daily != null) {
                    val times = daily.optJSONArray("time")
                    val codes = daily.optJSONArray("weather_code")
                    val maxTemps = daily.optJSONArray("temperature_2m_max")
                    val minTemps = daily.optJSONArray("temperature_2m_min")
                    val count = times?.length() ?: 0
                    for (i in 0 until count.coerceAtMost(4)) {
                        val maxStr = "${maxTemps?.optDouble(i)?.roundToInt() ?: temp}°"
                        val minStr = "${minTemps?.optDouble(i)?.roundToInt() ?: temp}°"
                        if (i == 0) {
                            todayHigh = maxStr
                            todayLow = minStr
                        }
                        val label = WeatherFormatter.formatDayLabel(times?.optString(i).orEmpty(), i)
                        val dayCode = codes?.optInt(i, code) ?: code
                        forecastList.add(
                            WeatherFormatter.ForecastDay(
                                dayLabel = label,
                                wmoCode = dayCode,
                                highTemp = maxStr,
                                lowTemp = minStr,
                            ),
                        )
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
                )
            }.getOrNull()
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
