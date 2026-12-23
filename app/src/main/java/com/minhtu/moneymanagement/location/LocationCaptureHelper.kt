package com.minhtu.moneymanagement.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Shared best-effort location fetcher with multi-tier fallback:
 * 1. FusedLocationProviderClient (Wi-Fi/cell/sensors, works indoors)
 * 2. FusedLocationProviderClient.lastLocation
 * 3. Native LocationManager.getCurrentLocation(NETWORK_PROVIDER) on API 30+
 * 4. Native LocationManager.getCurrentLocation(GPS_PROVIDER) on API 30+ (when fine perm & enabled)
 * 5. LocationManager.getLastKnownLocation across available providers
 *
 * NOTE: On Android 9+, the system Location toggle must be ON for any of these
 * (including cell/Wi-Fi network location) to return coordinates.
 */
object LocationCaptureHelper {

    fun hasLocationPermission(context: Context): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
    }

    fun hasFineLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isSystemLocationEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchBestEffortLocation(
        context: Context,
        fusedTimeoutMs: Long = 3_000L,
        providerTimeoutMs: Long = 2_500L
    ): Location? {
        val appContext = context.applicationContext
        val hasFine = hasFineLocationPermission(appContext)
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return null

        val client = LocationServices.getFusedLocationProviderClient(appContext)
        val fusedPriority = if (hasFine) {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        } else {
            Priority.PRIORITY_LOW_POWER
        }

        // 1. Fresh Fused location (Wi-Fi / cell / sensors — fast indoors)
        val fusedCurrent = try {
            val cts = CancellationTokenSource()
            val task = client.getCurrentLocation(fusedPriority, cts.token)
            try {
                Tasks.await(task, fusedTimeoutMs, TimeUnit.MILLISECONDS)
            } finally {
                cts.cancel()
            }
        } catch (_: Exception) {
            null
        }
        if (fusedCurrent != null) return fusedCurrent

        // 2. Cached Fused location
        val fusedLast = try {
            Tasks.await(client.lastLocation, 1_500L, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            null
        }
        if (fusedLast != null) return fusedLast

        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null

        // 3 & 4. Direct native LocationManager fresh fix (API 30+) — helps when Play Services
        // returns null in background or on Samsung One UI
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val networkCurrent = fetchNativeCurrentLocation(lm, LocationManager.NETWORK_PROVIDER, providerTimeoutMs)
            if (networkCurrent != null) return networkCurrent

            if (hasFine) {
                val gpsCurrent = fetchNativeCurrentLocation(lm, LocationManager.GPS_PROVIDER, providerTimeoutMs)
                if (gpsCurrent != null) return gpsCurrent
            }
        }

        // 5. Fallback to newest cached LocationManager fix
        return try {
            val providers = if (hasFine) {
                listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER
                )
            } else {
                listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            }
            providers
                .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
                .maxByOrNull { it.time }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchNativeCurrentLocation(
        lm: LocationManager,
        provider: String,
        timeoutMs: Long
    ): Location? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val enabled = runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
        if (!enabled) return null

        var result: Location? = null
        val latch = CountDownLatch(1)
        val signal = CancellationSignal()
        return try {
            lm.getCurrentLocation(
                provider,
                signal,
                Runnable::run
            ) { loc ->
                result = loc
                latch.countDown()
            }
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            result
        } catch (_: Exception) {
            null
        } finally {
            signal.cancel()
        }
    }
}
