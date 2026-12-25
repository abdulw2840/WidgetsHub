package com.widgetshub.app.widgets.weather

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Weather condition labels and compact forecast serialization (daily + hourly). */
object WeatherFormatter {

    data class ForecastDay(
        val dayLabel: String,
        val wmoCode: Int,
        val highTemp: String,
        val lowTemp: String,
        val precipPct: Int = -1,
    )

    /** One hourly step: [hour] is 0-23 local time at the forecast location. */
    data class HourSlot(
        val hour: Int,
        val wmoCode: Int,
        val temp: String,
        val precipPct: Int,
        val isDay: Boolean,
    )

    private val isoDateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun wmoToConditionLabel(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "Sunny" else "Clear"
        1 -> if (isDay) "Mostly Sunny" else "Mostly Clear"
        2 -> "Partly Cloudy"
        3 -> "Overcast"
        45, 48 -> "Foggy"
        51 -> "Light Drizzle"
        53, 55, 56, 57 -> "Drizzle"
        61 -> "Light Rain"
        63 -> "Rain"
        65, 66, 67 -> "Heavy Rain"
        71 -> "Light Snow"
        73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow Showers"
        95 -> "Thunderstorm"
        96, 99 -> "Severe Storm"
        else -> if (isDay) "Clear" else "Clear Night"
    }

    fun formatDayLabel(isoDate: String, index: Int): String {
        if (index == 0) return "Today"
        return runCatching {
            val date = LocalDate.parse(isoDate, isoDateFormatter)
            DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(date)
        }.getOrDefault(isoDate.takeLast(2))
    }

    /** Parses "23°" / "-4°" into a number (null when missing). */
    fun parseTemp(text: String): Int? =
        text.trim().removeSuffix("F").removeSuffix("C").removeSuffix("°").trim().toIntOrNull()

    fun encodeForecast(days: List<ForecastDay>): String {
        return days.joinToString(separator = ";") { day ->
            val safeLabel = day.dayLabel.replace("|", " ").replace(";", " ")
            "$safeLabel|${day.wmoCode}|${day.highTemp}|${day.lowTemp}|${day.precipPct}"
        }
    }

    fun decodeForecast(raw: String): List<ForecastDay> {
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { entry ->
            val parts = entry.split("|")
            if (parts.size < 4) return@mapNotNull null
            ForecastDay(
                dayLabel = parts[0],
                wmoCode = parts[1].toIntOrNull() ?: 0,
                highTemp = parts[2],
                lowTemp = parts[3],
                precipPct = parts.getOrNull(4)?.toIntOrNull() ?: -1,
            )
        }
    }

    fun encodeHourly(slots: List<HourSlot>): String =
        slots.joinToString(separator = ";") { s ->
            "${s.hour}|${s.wmoCode}|${s.temp}|${s.precipPct}|${if (s.isDay) 1 else 0}"
        }

    fun decodeHourly(raw: String): List<HourSlot> {
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { entry ->
            val p = entry.split("|")
            if (p.size < 5) return@mapNotNull null
            HourSlot(
                hour = p[0].toIntOrNull()?.coerceIn(0, 23) ?: return@mapNotNull null,
                wmoCode = p[1].toIntOrNull() ?: 0,
                temp = p[2],
                precipPct = p[3].toIntOrNull() ?: -1,
                isDay = p[4] == "1",
            )
        }
    }
}
