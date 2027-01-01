package com.zero.dashflow

import android.content.ComponentName
import android.content.Context

/** Persists the ordered list of apps pinned to the side rail. */
class DockStore(context: Context) {
    private val prefs = context.getSharedPreferences("dock", Context.MODE_PRIVATE)

    fun pinned(): List<ComponentName> =
        prefs.getString(KEY, "").orEmpty()
            .split('\n')
            .mapNotNull(ComponentName::unflattenFromString)

    /** Pins or unpins [app]. */
    fun toggle(app: ComponentName): Result {
        val current = pinned().toMutableList()
        val result = when {
            current.remove(app) -> Result.UNPINNED
            current.size >= MAX -> return Result.FULL
            else -> {
                current.add(app)
                Result.PINNED
            }
        }
        prefs.edit().putString(KEY, current.joinToString("\n") { it.flattenToString() }).apply()
        return result
    }

    enum class Result { PINNED, UNPINNED, FULL }

    private companion object {
        const val KEY = "pinned"
        const val MAX = 7
    }
}
