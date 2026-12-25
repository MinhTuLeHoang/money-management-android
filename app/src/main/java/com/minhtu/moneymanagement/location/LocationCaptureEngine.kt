package com.minhtu.moneymanagement.location

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

enum class LocationSource {
    CACHE_FAST,
    CELL,
    GPS,
    CACHE,
    IP,
    CACHE_STALE
}

data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
    val timestampMs: Long,
    val accuracyMeters: Float? = null
) {
    fun isValid(): Boolean {
        return latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0 &&
            !(latitude == 0.0 && longitude == 0.0)
    }
}

data class LocationCaptureConfig(
    val fastCacheMaxAgeMs: Long = 5 * 60_000L,
    val freshCacheMaxAgeMs: Long = 15 * 60_000L,
    val staleCacheMaxAgeMs: Long = 60 * 60_000L,
    val cellTimeoutMs: Long = 3_000L,
    val gpsTimeoutMs: Long = 3_000L,
    val ipTimeoutMs: Long = 2_000L
)

data class LocationResult(
    val location: GeoPoint?,
    val source: LocationSource?,
    val approximate: Boolean = false,
    val fallbackCache: GeoPoint? = null,
    val fallbackCacheTimestampMs: Long? = null,
    val settingsHint: Boolean = false
) {
    val hasLocation: Boolean
        get() = location != null
}

/**
 * Thread-safe handle allowing the losing branch in the parallel race to be cancelled.
 */
class LocationCancelHandle {
    private val cancelled = AtomicBoolean(false)
    private val onCancelActions = mutableListOf<() -> Unit>()

    fun isCancelled(): Boolean = cancelled.get()

    @Synchronized
    fun onCancel(action: () -> Unit) {
        if (cancelled.get()) {
            runCatching(action)
        } else {
            onCancelActions.add(action)
        }
    }

    fun cancel() {
        val actions: List<() -> Unit>
        synchronized(this) {
            if (!cancelled.compareAndSet(false, true)) return
            actions = onCancelActions.toList()
            onCancelActions.clear()
        }
        for (action in actions) {
            runCatching(action)
        }
    }
}

interface LocationProviderAdapter {
    fun readCache(): GeoPoint?
    fun saveCache(point: GeoPoint)
    fun hasLocationPermission(): Boolean
    fun hasFineLocationPermission(): Boolean
    fun isLocationEnabled(): Boolean
    fun fetchCellNetwork(timeoutMs: Long, cancelHandle: LocationCancelHandle): GeoPoint?
    fun fetchGps(timeoutMs: Long, cancelHandle: LocationCancelHandle): GeoPoint?
    fun fetchIpLocation(timeoutMs: Long): GeoPoint?
}

/**
 * Pure-Kotlin implementation of the two-chart location capture flow:
 * - Chart 1: fast-path cache (< 5m) -> permission & OS toggle gates -> parallel Cell vs GPS race
 * - Chart 2: shared fallback (cache < 15m -> IP geolocation + lastCache metadata -> stale cache < 60m -> null)
 */
class LocationCaptureEngine(
    private val adapter: LocationProviderAdapter,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    fun captureLocation(config: LocationCaptureConfig = LocationCaptureConfig()): LocationResult {
        val now = nowMs()
        val cached = adapter.readCache()?.takeIf { it.isValid() }

        // Chart 1 — Fast-path: cache age < 5m -> return immediately without race or network
        if (cached != null) {
            val ageMs = (now - cached.timestampMs).coerceAtLeast(0L)
            if (ageMs < config.fastCacheMaxAgeMs) {
                return LocationResult(
                    location = cached,
                    source = LocationSource.CACHE_FAST,
                    approximate = false
                )
            }
        }

        // Gate 1: runtime permission (FINE / COARSE)
        if (!adapter.hasLocationPermission()) {
            return resolveFallbackLocation(
                config = config,
                notifySettingsHint = false,
                cachedOverride = cached
            )
        }

        // Gate 2: OS Location master toggle
        if (!adapter.isLocationEnabled()) {
            return resolveFallbackLocation(
                config = config,
                notifySettingsHint = true,
                cachedOverride = cached
            )
        }

        // Race Cell/Network vs GPS on background threads; first valid fix wins & cancels loser
        val raceWinner = raceCellAndGps(config)
        if (raceWinner != null) {
            return raceWinner
        }

        // Both failed or timed out -> shared fallback with settings hint
        return resolveFallbackLocation(
            config = config,
            notifySettingsHint = true,
            cachedOverride = cached
        )
    }

    fun resolveFallbackLocation(
        config: LocationCaptureConfig = LocationCaptureConfig(),
        notifySettingsHint: Boolean = false,
        cachedOverride: GeoPoint? = adapter.readCache()?.takeIf { it.isValid() }
    ): LocationResult {
        val now = nowMs()
        val cached = cachedOverride?.takeIf { it.isValid() }
        val cachedAgeMs = cached?.let { (now - it.timestampMs).coerceAtLeast(0L) }

        // Chart 2 — C1: Fresh cache (< 15m)
        if (cached != null && cachedAgeMs != null && cachedAgeMs < config.freshCacheMaxAgeMs) {
            return LocationResult(
                location = cached,
                source = LocationSource.CACHE,
                approximate = false
            )
        }

        // Chart 2 — IP Geolocation with timeout
        val ipLoc = runCatching { adapter.fetchIpLocation(config.ipTimeoutMs) }
            .getOrNull()
            ?.takeIf { it.isValid() }

        if (ipLoc != null) {
            // Do NOT overwrite real GPS/Cell cache with IP geolocation.
            // Attach last known cache & timestamp alongside the approximate IP location.
            return LocationResult(
                location = ipLoc,
                source = LocationSource.IP,
                approximate = true,
                fallbackCache = cached,
                fallbackCacheTimestampMs = cached?.timestampMs,
                settingsHint = notifySettingsHint
            )
        }

        // Chart 2 — C2: Stale cache (15m <= age < 60m)
        if (cached != null && cachedAgeMs != null && cachedAgeMs < config.staleCacheMaxAgeMs) {
            return LocationResult(
                location = cached,
                source = LocationSource.CACHE_STALE,
                approximate = true,
                fallbackCacheTimestampMs = cached.timestampMs,
                settingsHint = notifySettingsHint
            )
        }

        // Chart 2 — R4: No usable location; attach optional cachedAt metadata
        return LocationResult(
            location = null,
            source = null,
            approximate = false,
            fallbackCacheTimestampMs = cached?.timestampMs,
            settingsHint = notifySettingsHint
        )
    }

    private fun raceCellAndGps(config: LocationCaptureConfig): LocationResult? {
        val canUseGps = adapter.hasFineLocationPermission()
        val workerCount = if (canUseGps) 2 else 1
        val cellCancel = LocationCancelHandle()
        val gpsCancel = LocationCancelHandle()
        val winner = AtomicReference<LocationResult?>(null)
        val remaining = AtomicInteger(workerCount)
        val done = CountDownLatch(1)

        fun finishBranch(result: LocationResult?, loserCancel: LocationCancelHandle) {
            if (result != null && result.location?.isValid() == true) {
                if (winner.compareAndSet(null, result)) {
                    result.location.let { adapter.saveCache(it) }
                    loserCancel.cancel()
                    done.countDown()
                    return
                }
            }
            if (remaining.decrementAndGet() == 0) {
                done.countDown()
            }
        }

        raceExecutor.execute {
            val point = if (!cellCancel.isCancelled()) {
                runCatching { adapter.fetchCellNetwork(config.cellTimeoutMs, cellCancel) }
                    .getOrNull()
                    ?.takeIf { it.isValid() }
            } else {
                null
            }
            val result = point?.let {
                LocationResult(location = it, source = LocationSource.CELL, approximate = false)
            }
            finishBranch(result, gpsCancel)
        }

        if (canUseGps) {
            raceExecutor.execute {
                val point = if (!gpsCancel.isCancelled()) {
                    runCatching { adapter.fetchGps(config.gpsTimeoutMs, gpsCancel) }
                        .getOrNull()
                        ?.takeIf { it.isValid() }
                } else {
                    null
                }
                val result = point?.let {
                    LocationResult(location = it, source = LocationSource.GPS, approximate = false)
                }
                finishBranch(result, cellCancel)
            }
        }

        val maxWaitMs = if (canUseGps) {
            maxOf(config.cellTimeoutMs, config.gpsTimeoutMs) + RACE_GRACE_MS
        } else {
            config.cellTimeoutMs + RACE_GRACE_MS
        }

        try {
            done.await(maxWaitMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            cellCancel.cancel()
            gpsCancel.cancel()
        }

        return winner.get()
    }

    companion object {
        private const val RACE_GRACE_MS = 350L

        private val raceExecutor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "mm-loc-race").apply { isDaemon = true }
        }
    }
}
