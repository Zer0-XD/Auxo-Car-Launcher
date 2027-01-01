package com.zero.dashflow

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/** GPS fixes straight from the platform; head units often lack Google Play services. */
class LocationFeed(
    context: Context,
    private val onLocation: (Location) -> Unit,
    private val onStatus: (Int) -> Unit,
) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val handler = Handler(Looper.getMainLooper())

    /** Stops a stale speed staying on screen when the signal is lost. */
    private val signalLost = Runnable { onStatus(R.string.gps_waiting) }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handler.removeCallbacks(signalLost)
            handler.postDelayed(signalLost, TIMEOUT_MS)
            onLocation(location)
        }

        override fun onProviderEnabled(provider: String) = onStatus(R.string.gps_waiting)

        override fun onProviderDisabled(provider: String) = onStatus(R.string.gps_off)

        // Abstract before Android 11, so it must be overridden.
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    /** The caller must hold the fine location permission. */
    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        if (LocationManager.GPS_PROVIDER !in manager.allProviders) {
            onStatus(R.string.gps_off)
            return
        }
        onStatus(
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) R.string.gps_waiting
            else R.string.gps_off,
        )
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL_MS, 0f, listener)
    }

    fun stop() {
        handler.removeCallbacks(signalLost)
        manager.removeUpdates(listener)
    }

    private companion object {
        const val INTERVAL_MS = 1000L
        const val TIMEOUT_MS = 5000L
    }
}
