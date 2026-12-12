package com.jarvisgpt.android

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * Direct Android-app integration with the public Copernicus STAC API.
 * This class does not call the JARVIS MCP server.
 */
object SatelliteRepository {
    private const val BASE_URL = "https://stac.dataspace.copernicus.eu/v1"
    private val executor = Executors.newSingleThreadExecutor()

    data class Scene(
        val id: String,
        val dateTime: String,
        val cloudCover: String,
        val platform: String,
        val thumbnail: String?
    )

    fun searchMaputo(
        onResult: (Result<List<Scene>>) -> Unit
    ) {
        executor.execute {
            try {
                val end = LocalDate.now()
                val start = end.minusDays(30)
                val body = JSONObject()
                    .put("collections", org.json.JSONArray().put("sentinel-2-l2a"))
                    .put("bbox", org.json.JSONArray()
                        .put(32.45).put(-26.10).put(32.80).put(-25.70))
                    .put("datetime", "${start}T00:00:00Z/${end}T23:59:59Z")
                    .put("limit", 8)
                    .put("query", JSONObject().put("eo:cloud_cover",
                        JSONObject().put("lte", 40)))

                val connection = (URL("$BASE_URL/search").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 25000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/geo+json, application/json")
                }

                val responseCode: Int
                val responseText: String
                try {
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    responseCode = connection.responseCode
                    val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                    responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                } finally {
                    connection.disconnect()
                }

                if (responseCode !in 200..299) {
                    throw IllegalStateException("Copernicus respondeu HTTP $responseCode: ${responseText.take(300)}")
                }

                val json = JSONObject(responseText)
                val features = json.optJSONArray("features")
                val scenes = mutableListOf<Scene>()
                if (features != null) {
                    for (i in 0 until features.length()) {
                        val item = features.optJSONObject(i) ?: continue
                        val props = item.optJSONObject("properties") ?: JSONObject()
                        val assets = item.optJSONObject("assets") ?: JSONObject()
                        // Only expose lightweight preview assets. Never label a full-resolution
                        // scientific data file as a thumbnail; those files can be very large.
                        var thumbnail: String? = null
                        val keys = assets.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            if (!key.contains("thumbnail", true) && !key.contains("preview", true) &&
                                !key.contains("overview", true)) continue
                            val asset = assets.optJSONObject(key) ?: continue
                            val href = asset.optString("href").takeIf { it.startsWith("https://") }
                            if (href != null) {
                                thumbnail = href
                                break
                            }
                        }
                        scenes += Scene(
                            id = item.optString("id", "Cena ${i + 1}"),
                            dateTime = props.optString("datetime", "Data desconhecida"),
                            cloudCover = if (props.has("eo:cloud_cover")) props.optString("eo:cloud_cover") + "%" else "N/D",
                            platform = props.optString("platform", "Sentinel-2"),
                            thumbnail = thumbnail
                        )
                    }
                }
                onResult(Result.success(scenes.sortedByDescending { it.dateTime }))
            } catch (error: Exception) {
                onResult(Result.failure(error))
            }
        }
    }
}
