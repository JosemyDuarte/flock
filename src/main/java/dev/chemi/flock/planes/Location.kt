package dev.chemi.flock.planes

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

fun hasLocationPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * Where the phone is, or null when location is off or nothing is known. Needs the coarse location
 * permission; coarse (about 2 km) is plenty for a radar tens of km wide.
 *
 * The newest last-known fix wins while it is under [MAX_FIX_AGE_MS] old. Only without one does
 * this ask for a fresh fix, because some phones (Samsung's location service) hold one-shot
 * requests from coarse-only apps for minutes, past their 30 s timeout, so they return nothing.
 */
@Suppress("MissingPermission")
suspend fun currentLocation(context: Context): LatLon? {
    if (!hasLocationPermission(context)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = PROVIDERS.filter { manager.isProviderEnabled(it) }
    val last = providers.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.elapsedRealtimeNanos }
    val fresh = last?.takeIf { SystemClock.elapsedRealtime() - it.elapsedRealtimeNanos / 1_000_000 < MAX_FIX_AGE_MS }
        ?: providers.firstOrNull()?.let { manager.requestFix(it, context) }
    return (fresh ?: last)?.let { LatLon(it.latitude, it.longitude) }
}

@Suppress("MissingPermission")
private suspend fun LocationManager.requestFix(provider: String, context: Context): Location? =
    suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        getCurrentLocation(provider, signal, context.mainExecutor) { continuation.resume(it) }
    }

private val PROVIDERS =
    listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
private const val MAX_FIX_AGE_MS = 30 * 60_000L
