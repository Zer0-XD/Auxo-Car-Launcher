package com.zero.dashflow

import android.content.Context
import android.location.Location

/** Trip totals. They start again with each drive, or carry on, depending on the settings. */
object TripMeter {
    var metres = 0.0
        private set
    var movingMillis = 0L
        private set
    var topMetresPerSecond = 0f
        private set

    private var previous: Location? = null

    val averageMetresPerSecond: Double
        get() = if (movingMillis > 0) metres / (movingMillis / 1000.0) else 0.0

    fun add(location: Location) {
        val last = previous
        previous = location
        if (last == null || !location.hasSpeed() || location.speed < MOVING) return
        val millis = (location.elapsedRealtimeNanos - last.elapsedRealtimeNanos) / 1_000_000
        // A long gap means the signal was lost, so the speed in between is unknown.
        if (millis !in 1..MAX_GAP_MS) return
        // Reported speed is steadier than the gap between two fixes, and ignores GPS jumps.
        metres += (last.speed + location.speed) / 2.0 * millis / 1000
        movingMillis += millis
        topMetresPerSecond = maxOf(topMetresPerSecond, location.speed)
    }

    fun save(context: Context) {
        context.getSharedPreferences("trip", Context.MODE_PRIVATE).edit()
            .putFloat("metres", metres.toFloat())
            .putLong("moving", movingMillis)
            .putFloat("top", topMetresPerSecond)
            .apply()
    }

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences("trip", Context.MODE_PRIVATE)
        metres = prefs.getFloat("metres", 0f).toDouble()
        movingMillis = prefs.getLong("moving", 0)
        topMetresPerSecond = prefs.getFloat("top", 0f)
    }

    fun reset() {
        metres = 0.0
        movingMillis = 0
        topMetresPerSecond = 0f
        previous = null
    }

    private const val MOVING = 0.8f
    private const val MAX_GAP_MS = 10_000L
}
