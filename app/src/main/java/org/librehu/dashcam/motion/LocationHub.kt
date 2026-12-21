package org.librehu.dashcam.motion

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.Executors

/**
 * One GPS listener for the whole app (recording, overlay, racing screen), once a second. The address (Android
 * Geocoder, needs internet and a geocoding service) is looked up at most every 30 s and 150 m, only when asked for.
 */
object LocationHub {
    private val _fix = MutableStateFlow<Location?>(null)
    val fix: StateFlow<Location?> = _fix.asStateFlow()

    private val _address = MutableStateFlow<String?>(null)
    val address: StateFlow<String?> = _address.asStateFlow()

    private var users = 0

    /** Updates asked for: false while users wait for the location permission (given later on the Live screen). */
    private var listening = false
    private var wantAddress = false
    private var lastLookup: Location? = null
    private var lastLookupAt = 0L
    private val geo = Executors.newSingleThreadExecutor()
    private var appContext: Context? = null

    private val listener =
        object : LocationListener {
            override fun onLocationChanged(l: Location) {
                _fix.value = l
                lookup(l)
            }

            @Deprecated("Deprecated in API 29")
            override fun onStatusChanged(
                provider: String?,
                status: Int,
                extras: Bundle?,
            ) = Unit

            override fun onProviderEnabled(provider: String) = Unit

            override fun onProviderDisabled(provider: String) = Unit
        }

    fun allowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(context: Context) {
        appContext = context.applicationContext
        users++
        listen(context)
    }

    /**
     * Starts the updates that waited for the permission. Before 21/12/2026 a recording started before the user allowed
     * the location had no position nor GPS speed until it was stopped and started again.
     */
    @Synchronized
    fun retry(context: Context) {
        if (users > 0) listen(context)
    }

    @SuppressLint("MissingPermission")
    private fun listen(context: Context) {
        if (listening || !allowed(context)) return
        listening =
            runCatching {
                context.getSystemService(LocationManager::class.java)
                    .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            }.isSuccess
    }

    @Synchronized
    fun stop(context: Context) {
        if (users == 0 || --users > 0) return
        if (listening) runCatching { context.getSystemService(LocationManager::class.java).removeUpdates(listener) }
        listening = false
    }

    /** Asks for the address of the position (overlay setting « address »). */
    fun wantAddress(want: Boolean) {
        wantAddress = want
        if (!want) _address.value = null
    }

    private fun lookup(l: Location) {
        val c = appContext ?: return
        if (!wantAddress || !Geocoder.isPresent()) return
        val now = System.currentTimeMillis()
        val last = lastLookup
        if (last != null && (now - lastLookupAt < 30_000 || last.distanceTo(l) < 150f)) return
        lastLookup = l
        lastLookupAt = now
        geo.execute {
            @Suppress("DEPRECATION")
            val a = runCatching { Geocoder(c, Locale.getDefault()).getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull() }.getOrNull()
            if (a != null) {
                val street = listOfNotNull(a.subThoroughfare, a.thoroughfare).joinToString(" ")
                _address.value = listOf(street, a.locality ?: a.subAdminArea).filter { !it.isNullOrBlank() }.joinToString(", ").ifEmpty { null }
            }
        }
    }

    /** « 45.12345° N, 5.67890° E ». */
    fun coordinates(l: Location): String {
        val lat = String.format(Locale.ROOT, "%.5f° %s", kotlin.math.abs(l.latitude), if (l.latitude >= 0) "N" else "S")
        val lon = String.format(Locale.ROOT, "%.5f° %s", kotlin.math.abs(l.longitude), if (l.longitude >= 0) "E" else "W")
        return "$lat, $lon"
    }
}
