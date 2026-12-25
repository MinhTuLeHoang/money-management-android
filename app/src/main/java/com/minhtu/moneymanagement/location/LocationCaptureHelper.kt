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
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Android facade over [LocationCaptureEngine].
 * Call from a background thread (WorkManager / Executor); UI callers receive instant CACHE_FAST
 * hits and run Cell/Network vs GPS in parallel with IP geolocation & stale-cache fallback.
 */
object LocationCaptureHelper {

    private const val PREF_NAME = "mm_location_cache"
    private const val KEY_LAT = "lat"
    private const val KEY_LNG = "lng"
    private const val KEY_ACCURACY = "accuracy"
    private const val KEY_TIMESTAMP_MS = "timestamp_ms"
    private const val IP_GEO_ENDPOINT = "https://ipwho.is/"

    @Volatile
    private var memoryCache: GeoPoint? = null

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

    fun captureLocation(
        context: Context,
        config: LocationCaptureConfig = LocationCaptureConfig()
    ): LocationResult {
        val adapter = AndroidLocationAdapter(context.applicationContext)
        return LocationCaptureEngine(adapter).captureLocation(config)
    }

    fun fetchBestEffortLocation(
        context: Context,
        config: LocationCaptureConfig = LocationCaptureConfig()
    ): Location? {
        return captureLocation(context, config).location?.toAndroidLocation()
    }

    fun GeoPoint.toAndroidLocation(): Location {
        return Location("mm_capture").apply {
            latitude = this@toAndroidLocation.latitude
            longitude = this@toAndroidLocation.longitude
            time = this@toAndroidLocation.timestampMs
            this@toAndroidLocation.accuracyMeters?.let { accuracy = it }
        }
    }

    private fun readPersistentCache(context: Context): GeoPoint? {
        memoryCache?.let { if (it.isValid()) return it }

        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_LAT) || !prefs.contains(KEY_LNG) || !prefs.contains(KEY_TIMESTAMP_MS)) {
            return null
        }
        val lat = Double.fromBits(prefs.getLong(KEY_LAT, 0L))
        val lng = Double.fromBits(prefs.getLong(KEY_LNG, 0L))
        val timestampMs = prefs.getLong(KEY_TIMESTAMP_MS, 0L)
        val accuracy = if (prefs.contains(KEY_ACCURACY)) prefs.getFloat(KEY_ACCURACY, 0f) else null
        val point = GeoPoint(
            latitude = lat,
            longitude = lng,
            timestampMs = timestampMs,
            accuracyMeters = accuracy
        )
        if (!point.isValid() || timestampMs <= 0L) return null
        memoryCache = point
        return point
    }

    private fun savePersistentCache(context: Context, point: GeoPoint) {
        if (!point.isValid()) return
        memoryCache = point
        val editor = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAT, point.latitude.toRawBits())
            .putLong(KEY_LNG, point.longitude.toRawBits())
            .putLong(KEY_TIMESTAMP_MS, point.timestampMs)
        if (point.accuracyMeters != null) {
            editor.putFloat(KEY_ACCURACY, point.accuracyMeters)
        } else {
            editor.remove(KEY_ACCURACY)
        }
        editor.apply()
    }

    private class AndroidLocationAdapter(
        private val appContext: Context
    ) : LocationProviderAdapter {

        override fun readCache(): GeoPoint? {
            readPersistentCache(appContext)?.let { return it }
            return readOsLastKnownLocation()
        }

        override fun saveCache(point: GeoPoint) {
            savePersistentCache(appContext, point)
        }

        override fun hasLocationPermission(): Boolean = LocationCaptureHelper.hasLocationPermission(appContext)

        override fun hasFineLocationPermission(): Boolean =
            LocationCaptureHelper.hasFineLocationPermission(appContext)

        override fun isLocationEnabled(): Boolean = LocationCaptureHelper.isSystemLocationEnabled(appContext)

        @SuppressLint("MissingPermission")
        override fun fetchCellNetwork(timeoutMs: Long, cancelHandle: LocationCancelHandle): GeoPoint? {
            if (cancelHandle.isCancelled()) return null
            val priority = if (hasFineLocationPermission()) {
                Priority.PRIORITY_BALANCED_POWER_ACCURACY
            } else {
                Priority.PRIORITY_LOW_POWER
            }

            // Try Fused Wi-Fi/Cell first (shares remaining budget with native NETWORK_PROVIDER)
            val startMs = System.currentTimeMillis()
            val fusedBudgetMs = (timeoutMs * 65L / 100L).coerceAtLeast(800L)
            fetchFusedLocation(priority, fusedBudgetMs, cancelHandle)?.let { return it }

            if (cancelHandle.isCancelled()) return null
            val remainingMs = (timeoutMs - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && remainingMs >= 400L) {
                return fetchNativeCurrentLocation(
                    LocationManager.NETWORK_PROVIDER,
                    remainingMs,
                    cancelHandle
                )
            }
            return null
        }

        @SuppressLint("MissingPermission")
        override fun fetchGps(timeoutMs: Long, cancelHandle: LocationCancelHandle): GeoPoint? {
            if (cancelHandle.isCancelled() || !hasFineLocationPermission()) return null

            val startMs = System.currentTimeMillis()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val nativeGps = fetchNativeCurrentLocation(
                    LocationManager.GPS_PROVIDER,
                    (timeoutMs * 70L / 100L).coerceAtLeast(800L),
                    cancelHandle
                )
                if (nativeGps != null) return nativeGps
            }

            if (cancelHandle.isCancelled()) return null
            val remainingMs = (timeoutMs - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
            if (remainingMs >= 400L) {
                return fetchFusedLocation(Priority.PRIORITY_HIGH_ACCURACY, remainingMs, cancelHandle)
            }
            return null
        }

        override fun fetchIpLocation(timeoutMs: Long): GeoPoint? {
            var conn: HttpURLConnection? = null
            return try {
                val timeoutInt = timeoutMs.coerceIn(500L, 10_000L).toInt()
                conn = (URL(IP_GEO_ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = timeoutInt
                    readTimeout = timeoutInt
                    setRequestProperty("Accept", "application/json")
                }
                if (conn.responseCode !in 200..299) return null
                val raw = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                    it.readText()
                }
                val json = JSONObject(raw)
                if (json.has("success") && !json.optBoolean("success", true)) return null
                val lat = json.optDouble("latitude", Double.NaN)
                val lng = json.optDouble("longitude", Double.NaN)
                GeoPoint(
                    latitude = lat,
                    longitude = lng,
                    timestampMs = System.currentTimeMillis(),
                    accuracyMeters = null
                ).takeIf { it.isValid() }
            } catch (_: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }

        @SuppressLint("MissingPermission")
        private fun fetchFusedLocation(
            priority: Int,
            timeoutMs: Long,
            cancelHandle: LocationCancelHandle
        ): GeoPoint? {
            if (cancelHandle.isCancelled()) return null
            val client = LocationServices.getFusedLocationProviderClient(appContext)
            val cts = CancellationTokenSource()
            cancelHandle.onCancel { cts.cancel() }
            return try {
                val task = client.getCurrentLocation(priority, cts.token)
                Tasks.await(task, timeoutMs, TimeUnit.MILLISECONDS)?.toGeoPoint()
            } catch (_: Exception) {
                null
            } finally {
                cts.cancel()
            }
        }

        @SuppressLint("MissingPermission")
        private fun fetchNativeCurrentLocation(
            provider: String,
            timeoutMs: Long,
            cancelHandle: LocationCancelHandle
        ): GeoPoint? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || cancelHandle.isCancelled()) return null
            val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val enabled = runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
            if (!enabled) return null

            var result: GeoPoint? = null
            val latch = CountDownLatch(1)
            val signal = CancellationSignal()
            cancelHandle.onCancel {
                signal.cancel()
                latch.countDown()
            }
            return try {
                lm.getCurrentLocation(
                    provider,
                    signal,
                    Runnable::run
                ) { loc ->
                    result = loc?.toGeoPoint()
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

        @SuppressLint("MissingPermission")
        private fun readOsLastKnownLocation(): GeoPoint? {
            if (!hasLocationPermission()) return null
            return try {
                val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
                val providers = if (hasFineLocationPermission()) {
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
                    ?.toGeoPoint()
                    ?.takeIf { it.isValid() }
            } catch (_: Exception) {
                null
            }
        }

        private fun Location.toGeoPoint(): GeoPoint {
            return GeoPoint(
                latitude = latitude,
                longitude = longitude,
                timestampMs = if (time > 0L) time else System.currentTimeMillis(),
                accuracyMeters = if (hasAccuracy()) accuracy else null
            )
        }
    }
}
