package com.zero.dashflow

import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ExecutorService
import kotlin.math.roundToInt

/** Outside temperature from Open-Meteo. Coordinates are rounded to about 11 km. */
class Weather(private val executor: ExecutorService, private val onText: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var nextFetch = 0L

    fun update(location: Location, fahrenheit: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (now < nextFetch) return
        nextFetch = now + INTERVAL_MS
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f&current=temperature_2m%s",
            location.latitude,
            location.longitude,
            if (fahrenheit) "&temperature_unit=fahrenheit" else "",
        )
        executor.execute {
            val degrees = runCatching {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                try {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    JSONObject(body).getJSONObject("current").getDouble("temperature_2m")
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
            main.post {
                if (degrees == null) nextFetch = now + RETRY_MS
                else onText("${degrees.roundToInt()}°")
            }
        }
    }

    private companion object {
        const val INTERVAL_MS = 15 * 60_000L
        const val RETRY_MS = 60_000L
    }
}
