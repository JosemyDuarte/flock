package dev.chemi.flock.planes

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

fun hasLocationPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * A fresh coarse fix from the phone, or null when location is off or no provider answers. Needs the
 * coarse location permission; coarse (about 2 km) is plenty for a radar tens of km wide.
 */
@Suppress("MissingPermission")
suspend fun currentLocation(context: Context): LatLon? {
    if (!hasLocationPermission(context)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val provider =
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { manager.isProviderEnabled(it) } ?: return null
    val location = suspendCancellableCoroutine<Location?> { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        manager.getCurrentLocation(provider, signal, context.mainExecutor) { continuation.resume(it) }
    } ?: return null
    return LatLon(location.latitude, location.longitude)
}
