package com.zero.dashflow

import android.annotation.SuppressLint
import android.location.Location
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlin.math.abs

/** OpenStreetMap view that follows the car until the user pans away. */
class MapPane(
    val view: MapView,
    private val recenter: View,
    savedState: Bundle?,
    private val settings: Settings,
    night: Boolean,
) {
    private val mapStyle = MapStyle.entries.getOrElse(settings.mapStyle) { MapStyle.VICE }
    private var map: MapLibreMap? = null
    private var wantsLocation = false
    private var lastLocation: Location? = null
    private var zoom = baseZoom()
    private var zoomedAt = 0L

    init {
        view.onCreate(savedState)
        view.getMapAsync { ready ->
            map = ready
            // OpenStreetMap credit stays reachable through the "i" button.
            ready.uiSettings.isLogoEnabled = false
            ready.uiSettings.isCompassEnabled = false
            ready.uiSettings.attributionGravity = Gravity.TOP or Gravity.END
            // Start near the last drive instead of in the middle of the ocean.
            DayNight.lastPlace(view.context)?.let { (latitude, longitude) ->
                ready.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(latitude, longitude))
                    .zoom(START_ZOOM)
                    .build()
            }
            view.setMaximumFps(MAX_FPS) // Saves CPU and GPU on weak head units.
            ready.setStyle(STYLE_URL) {
                mapStyle.palette(night).apply(
                    it,
                    buildings3d = settings.map3d && settings.buildings3d,
                    detailed = settings.mapDetail,
                )
                if (wantsLocation) activate(ready, it)
            }
        }
        recenter.setOnClickListener { follow() }
    }

    /** Call only once the location permission is granted. */
    fun enableLocation() {
        wantsLocation = true
        val ready = map ?: return
        ready.style?.let { activate(ready, it) }
    }

    fun update(location: Location) {
        lastLocation = location
        val component = map?.locationComponent ?: return
        if (!component.isLocationComponentActivated) return
        component.forceLocationUpdate(location)
        if (settings.autoZoom) adjustZoom(location)
    }

    /** Looks further ahead at speed: one and a half levels out at 120 km/h. */
    private fun adjustZoom(location: Location) {
        val component = map?.locationComponent ?: return
        val now = SystemClock.elapsedRealtime()
        if (component.cameraMode == CameraMode.NONE || now - zoomedAt < ZOOM_EVERY_MS) return
        val kmh = if (location.hasSpeed()) location.speed * 3.6 else 0.0
        val wanted = baseZoom() - (kmh / 80).coerceAtMost(1.5)
        if (abs(wanted - zoom) < 0.25) return
        zoom = wanted
        zoomedAt = now
        component.zoomWhileTracking(wanted, 1800)
    }

    private fun baseZoom() = when (settings.mapZoom) {
        0 -> 17.0
        1 -> 16.0
        else -> 15.0
    }

    @SuppressLint("MissingPermission")
    private fun activate(map: MapLibreMap, style: Style) {
        val component = map.locationComponent
        if (component.isLocationComponentActivated) return
        val look = LocationComponentOptions.builder(view.context)
            .gpsDrawable(mapStyle.puck)
            .backgroundDrawable(R.drawable.puck_base)
            .backgroundDrawableStale(R.drawable.puck_base)
            .foregroundDrawable(mapStyle.puck)
            .foregroundDrawableStale(mapStyle.puck)
            .accuracyAlpha(0f)
            .minZoomIconScale(1.2f)
            .maxZoomIconScale(1.5f)
            .elevation(0f)
            .enableStaleState(false)
            .build()
        component.activateLocationComponent(
            LocationComponentActivationOptions.builder(view.context, style)
                .locationComponentOptions(look)
                .useDefaultLocationEngine(false)
                .build(),
        )
        component.isLocationComponentEnabled = true
        component.renderMode = RenderMode.GPS
        component.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
            override fun onCameraTrackingDismissed() {
                recenter.alpha = 0f
                recenter.visibility = View.VISIBLE
                recenter.animate().alpha(1f).setDuration(200).start()
            }

            override fun onCameraTrackingChanged(currentMode: Int) = Unit
        })
        lastLocation?.let {
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(it.latitude, it.longitude))
                .zoom(zoom)
                .build()
            component.forceLocationUpdate(it)
        }
        follow()
    }

    private fun follow() {
        recenter.visibility = View.GONE
        val component = map?.locationComponent ?: return
        if (!component.isLocationComponentActivated) return
        component.cameraMode =
            if (settings.northUp) CameraMode.TRACKING_GPS_NORTH else CameraMode.TRACKING_GPS
        component.zoomWhileTracking(zoom)
        component.tiltWhileTracking(if (settings.map3d) TILT else 0.0)
        // Keep the car in the lower half, so more of the road ahead is visible.
        val lead = if (settings.northUp) 0.0 else view.height * 0.25
        component.paddingWhileTracking(doubleArrayOf(0.0, lead, 0.0, 0.0))
    }

    private companion object {
        // Free vector tiles of OpenStreetMap data, no API key.
        const val STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
        const val START_ZOOM = 9.0
        const val TILT = 55.0
        const val MAX_FPS = 30
        const val ZOOM_EVERY_MS = 4000L
    }
}
