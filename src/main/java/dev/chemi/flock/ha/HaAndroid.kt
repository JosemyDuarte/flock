package dev.chemi.flock.ha

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/** The one HTTP client Flock talks to Home Assistant with. It has no logging: requests carry the token. */
val haHttp: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).build() }

/** Writes one client line to logcat under `flock.ha` (see [HaLog]). */
fun logHa(line: String) {
    Log.i("flock.ha", line)
}

/** Emits each time the default network becomes available, including once on collection if one is up. */
fun networkAvailable(context: Context): Flow<Unit> = callbackFlow {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            trySend(Unit)
        }
    }
    connectivity.registerDefaultNetworkCallback(callback)
    awaitClose { connectivity.unregisterNetworkCallback(callback) }
}

/**
 * The URL of the first Home Assistant advertising `_home-assistant._tcp` on the local network, by
 * [discoveredUrl], or null if none answers within [timeout]. Logs each step under `flock.mdns`.
 */
suspend fun discoverHomeAssistant(context: Context, timeout: Duration = 10.seconds): String? {
    val nsd = context.getSystemService(NsdManager::class.java)
    mdns("event=start type=$SERVICE_TYPE")
    return try {
        val found = withTimeoutOrNull(timeout) { services(nsd).first() }
            ?: return null.also { mdns("event=timeout stage=discover") }
        mdns("event=found name=${found.serviceName.replace(' ', '_')}")
        val resolved = withTimeoutOrNull(timeout) { resolve(nsd, found) }
            ?: return null.also { mdns("event=timeout stage=resolve") }
        val txt = resolved.attributes.mapValues { (_, value) -> value?.toString(Charsets.UTF_8) }

        @Suppress("DEPRECATION")
        val host = resolved.host?.hostAddress
        val url = discoveredUrl(txt, host, resolved.port)
        mdns(
            "event=resolved host=$host port=${resolved.port} internal_url=${txt["internal_url"]} " +
                "base_url=${txt["base_url"]} version=${txt["version"]} url=$url",
        )
        url
    } catch (e: IOException) {
        mdns("event=error cause=${e.message}")
        null
    }
}

private const val SERVICE_TYPE = "_home-assistant._tcp"

private fun mdns(line: String) {
    Log.i("flock.mdns", line)
}

private fun services(nsd: NsdManager): Flow<NsdServiceInfo> = callbackFlow {
    val listener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            trySend(serviceInfo)
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            close(IOException("discovery_failed_$errorCode"))
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

        override fun onDiscoveryStarted(serviceType: String) = Unit

        override fun onDiscoveryStopped(serviceType: String) = Unit

        override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
    }
    nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
}

// resolveService is deprecated from API 34 for registerServiceInfoCallback, which API 31–33 lack.
@Suppress("DEPRECATION")
private suspend fun resolve(nsd: NsdManager, service: NsdServiceInfo): NsdServiceInfo =
    suspendCancellableCoroutine { continuation ->
        nsd.resolveService(
            service,
            object : NsdManager.ResolveListener {
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    continuation.resume(serviceInfo)
                }

                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    continuation.resumeWithException(IOException("resolve_failed_$errorCode"))
                }
            },
        )
    }
