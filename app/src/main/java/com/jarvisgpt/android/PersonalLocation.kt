package com.jarvisgpt.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Privacy-first last-known location. No background tracking or network upload. */
object PersonalLocation {
    fun readLastKnown(context: Context): String? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val candidates = mutableListOf<Location>()
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            try {
                if (manager.isProviderEnabled(provider)) manager.getLastKnownLocation(provider)?.let(candidates::add)
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            }
        }
        val fix = candidates.maxByOrNull { it.time } ?: return null
        val ageMinutes = (System.currentTimeMillis() - fix.time).coerceAtLeast(0L) / 60_000L
        val accuracy = if (fix.hasAccuracy()) "Precisão aproximada: ${fix.accuracy.toInt()} metros." else "Precisão não indicada."
        val timestamp = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault()).format(Date(fix.time))
        val freshness = if (ageMinutes <= 15) "Localização recente." else "Atenção: esta posição pode estar desatualizada."
        return "Latitude: %.5f\nLongitude: %.5f\n%s\nData da posição: %s.\n%s".format(Locale.US, fix.latitude, fix.longitude, accuracy, timestamp, freshness)
    }
}