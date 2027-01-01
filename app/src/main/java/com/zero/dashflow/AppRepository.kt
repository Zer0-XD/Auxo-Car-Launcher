package com.zero.dashflow

import android.content.ComponentName
import android.content.Context
import android.content.Intent

class AppRepository(private val context: Context) {

    /** All launchable apps except this one. Slow on head units: call off the main thread. */
    fun load(): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                AppEntry(
                    label = it.loadLabel(pm).toString(),
                    component = ComponentName(
                        it.activityInfo.packageName,
                        it.activityInfo.name,
                    ),
                    icon = it.loadIcon(pm),
                )
            }
            .sortedBy { it.label.lowercase() }
    }
}
