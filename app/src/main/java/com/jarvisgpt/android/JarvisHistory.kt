package com.jarvisgpt.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Private on-device command history; entries are not uploaded. */
object JarvisHistory {
    private const val PREFS = "jarvis_private_history"
    private const val KEY = "entries"
    private const val MAX_ENTRIES = 100

    @Synchronized
    fun add(context: Context, command: String, response: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = try { JSONArray(prefs.getString(KEY, "[]")) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().put("command", command.take(500)).put("response", response.take(1000)).put("time", System.currentTimeMillis()))
        for (i in 0 until minOf(current.length(), MAX_ENTRIES - 1)) current.optJSONObject(i)?.let { next.put(it) }
        prefs.edit().putString(KEY, next.toString()).apply()
    }

    @Synchronized
    fun format(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val entries = try { JSONArray(prefs.getString(KEY, "[]")) } catch (_: Exception) { JSONArray() }
        if (entries.length() == 0) return "Ainda não existem comandos guardados. Liga o modo mãos-livres ou usa os comandos rápidos."
        val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return buildString {
            for (i in 0 until entries.length()) {
                val item = entries.optJSONObject(i) ?: continue
                if (i > 0) append("\n\n")
                append(dateFormat.format(Date(item.optLong("time"))))
                append("\nTu: ").append(item.optString("command"))
                append("\nJARVIS: ").append(item.optString("response"))
            }
        }
    }

    @Synchronized
    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
