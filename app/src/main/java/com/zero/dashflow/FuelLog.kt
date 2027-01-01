package com.zero.dashflow

import android.content.Context
import java.text.DateFormat
import java.util.Date
import java.util.Locale

data class FillUp(val time: Long, val litres: Double, val cost: Double, val odometer: Double)

class FuelLog(context: Context) {
    private val prefs = context.getSharedPreferences("fuel", Context.MODE_PRIVATE)

    fun entries(): List<FillUp> = prefs.getString(KEY, "").orEmpty().lines().mapNotNull { line ->
        val parts = line.split(',')
        if (parts.size != 4) return@mapNotNull null
        FillUp(
            parts[0].toLongOrNull() ?: return@mapNotNull null,
            parts[1].toDoubleOrNull() ?: return@mapNotNull null,
            parts[2].toDoubleOrNull() ?: return@mapNotNull null,
            parts[3].toDoubleOrNull() ?: return@mapNotNull null,
        )
    }

    fun add(entry: FillUp) = save(entries() + entry)

    fun removeLast() = save(entries().dropLast(1))

    /** Newest first. Economy needs two odometer readings, assuming full tanks. */
    fun summary(): String {
        val all = entries()
        if (all.isEmpty()) return "No fill-ups recorded yet."
        val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
        return all.indices.reversed().joinToString("\n") { i ->
            val e = all[i]
            val distance = if (i > 0) e.odometer - all[i - 1].odometer else 0.0
            val economy =
                if (distance > 0) String.format(Locale.getDefault(), ", %.1f km/L", distance / e.litres)
                else ""
            "${dates.format(Date(e.time))}: ${e.litres} L, cost ${e.cost}$economy"
        }
    }

    private fun save(all: List<FillUp>) = prefs.edit()
        .putString(KEY, all.joinToString("\n") { "${it.time},${it.litres},${it.cost},${it.odometer}" })
        .apply()

    private companion object {
        const val KEY = "entries"
    }
}
