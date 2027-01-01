package com.zero.dashflow

import android.content.Context
import android.location.Location
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Decides between the day and night look from the real position of the sun. */
object DayNight {
    const val AUTO = 0
    const val DAY = 1
    const val NIGHT = 2

    fun isNight(context: Context): Boolean = when (Settings(context).appearance) {
        AUTO -> isDark(context)
        DAY -> false
        else -> true
    }

    /** Keeps a rough position so the right look is used before the first GPS fix. */
    fun remember(context: Context, location: Location) {
        val prefs = place(context)
        val moved = !prefs.contains("lat") ||
            abs(prefs.getFloat("lat", 0f) - location.latitude) > 0.5 ||
            abs(prefs.getFloat("lon", 0f) - location.longitude) > 0.5
        if (moved) {
            prefs.edit()
                .putFloat("lat", location.latitude.toFloat())
                .putFloat("lon", location.longitude.toFloat())
                .apply()
        }
    }

    /** Latitude and longitude of the remembered position, if any. */
    fun lastPlace(context: Context): Pair<Double, Double>? {
        val prefs = place(context)
        if (!prefs.contains("lat")) return null
        return prefs.getFloat("lat", 0f).toDouble() to prefs.getFloat("lon", 0f).toDouble()
    }

    private fun isDark(context: Context): Boolean {
        val prefs = place(context)
        if (!prefs.contains("lat")) {
            return Calendar.getInstance().get(Calendar.HOUR_OF_DAY) !in 6..17
        }
        val altitude = sunAltitude(
            System.currentTimeMillis(),
            prefs.getFloat("lat", 0f).toDouble(),
            prefs.getFloat("lon", 0f).toDouble(),
        )
        return altitude < SUNSET
    }

    private fun place(context: Context) =
        context.getSharedPreferences("place", Context.MODE_PRIVATE)

    /** Degrees above the horizon; accurate to well under a degree. */
    fun sunAltitude(millis: Long, latitude: Double, longitude: Double): Double {
        val days = millis / 86_400_000.0 - 10_957.5 // Since noon on 1 January 2000.
        val anomaly = rad(357.529 + 0.98560028 * days)
        val ecliptic =
            rad(280.459 + 0.98564736 * days + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val tilt = rad(23.439)
        val ascension = atan2(cos(tilt) * sin(ecliptic), cos(ecliptic))
        val declination = asin(sin(tilt) * sin(ecliptic))
        val sidereal = rad((18.697374558 + 24.06570982441908 * days) * 15 + longitude)
        val lat = rad(latitude)
        val altitude = asin(
            sin(lat) * sin(declination) +
                cos(lat) * cos(declination) * cos(sidereal - ascension),
        )
        return Math.toDegrees(altitude)
    }

    private fun rad(degrees: Double) = Math.toRadians(degrees)

    private const val SUNSET = -0.833
}
