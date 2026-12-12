package com.jarvisgpt.android

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Open-Meteo forecast integration used directly by the Android app. */
object WeatherRepository {
    private const val BASE_URL = "https://api.open-meteo.com/v1/forecast"
    private val executor = Executors.newSingleThreadExecutor()

    data class Forecast(
        val temperature: String,
        val apparentTemperature: String,
        val humidity: String,
        val wind: String,
        val condition: String,
        val todayMax: String,
        val todayMin: String,
        val rainChance: String,
        val sunrise: String,
        val sunset: String,
        val timezone: String
    )

    fun fetchMaputo(onResult: (Result<Forecast>) -> Unit) {
        executor.execute {
            try {
                val url = URL(
                    "$BASE_URL?latitude=-25.9692&longitude=32.5732" +
                        "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,wind_speed_10m,wind_direction_10m,wind_gusts_10m" +
                        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
                        "&forecast_days=7&timezone=auto&temperature_unit=celsius&wind_speed_unit=kmh&precipitation_unit=mm"
                )
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 20000
                    setRequestProperty("Accept", "application/json")
                }
                val code: Int
                val response: String
                try {
                    code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                } finally {
                    connection.disconnect()
                }
                if (code !in 200..299) throw IllegalStateException("Open-Meteo respondeu HTTP $code: ${response.take(250)}")

                val root = JSONObject(response)
                val current = root.getJSONObject("current")
                val daily = root.getJSONObject("daily")
                val forecast = Forecast(
                    temperature = "${current.optString("temperature_2m")} °C",
                    apparentTemperature = "${current.optString("apparent_temperature")} °C",
                    humidity = "${current.optString("relative_humidity_2m")}%",
                    wind = "${current.optString("wind_speed_10m")} km/h",
                    condition = weatherDescription(current.optInt("weather_code", -1)),
                    todayMax = "${daily.optJSONArray("temperature_2m_max")?.optString(0) ?: "N/D"} °C",
                    todayMin = "${daily.optJSONArray("temperature_2m_min")?.optString(0) ?: "N/D"} °C",
                    rainChance = "${daily.optJSONArray("precipitation_probability_max")?.optString(0) ?: "N/D"}%",
                    sunrise = daily.optJSONArray("sunrise")?.optString(0) ?: "N/D",
                    sunset = daily.optJSONArray("sunset")?.optString(0) ?: "N/D",
                    timezone = root.optString("timezone", "hora local")
                )
                onResult(Result.success(forecast))
            } catch (error: Exception) {
                onResult(Result.failure(error))
            }
        }
    }

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> "Céu limpo"
        1 -> "Maioritariamente limpo"
        2 -> "Parcialmente nublado"
        3 -> "Encoberto"
        45, 48 -> "Nevoeiro"
        51, 53, 55 -> "Chuvisco"
        56, 57 -> "Chuvisco gelado"
        61, 63, 65 -> "Chuva"
        66, 67 -> "Chuva gelada"
        71, 73, 75, 77 -> "Neve"
        80, 81, 82 -> "Aguaceiros"
        85, 86 -> "Aguaceiros de neve"
        95 -> "Trovoada"
        96, 99 -> "Trovoada com granizo"
        else -> "Condição não disponível"
    }
}
