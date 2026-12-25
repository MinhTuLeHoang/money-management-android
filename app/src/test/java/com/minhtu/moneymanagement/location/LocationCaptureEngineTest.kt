package com.minhtu.moneymanagement.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LocationCaptureEngineTest {

    private class FakeAdapter(
        var cache: GeoPoint? = null,
        var hasPerm: Boolean = true,
        var hasFine: Boolean = true,
        var locEnabled: Boolean = true,
        var cellHandler: (Long, LocationCancelHandle) -> GeoPoint? = { _, _ -> null },
        var gpsHandler: (Long, LocationCancelHandle) -> GeoPoint? = { _, _ -> null },
        var ipHandler: (Long) -> GeoPoint? = { null }
    ) : LocationProviderAdapter {
        val cellCalls = AtomicInteger(0)
        val gpsCalls = AtomicInteger(0)
        val ipCalls = AtomicInteger(0)
        val savedPoints = mutableListOf<GeoPoint>()

        override fun readCache(): GeoPoint? = cache
        override fun saveCache(point: GeoPoint) {
            savedPoints.add(point)
            cache = point
        }
        override fun hasLocationPermission(): Boolean = hasPerm
        override fun hasFineLocationPermission(): Boolean = hasFine
        override fun isLocationEnabled(): Boolean = locEnabled
        override fun fetchCellNetwork(timeoutMs: Long, cancelHandle: LocationCancelHandle): GeoPoint? {
            cellCalls.incrementAndGet()
            return cellHandler(timeoutMs, cancelHandle)
        }
        override fun fetchGps(timeoutMs: Long, cancelHandle: LocationCancelHandle): GeoPoint? {
            gpsCalls.incrementAndGet()
            return gpsHandler(timeoutMs, cancelHandle)
        }
        override fun fetchIpLocation(timeoutMs: Long): GeoPoint? {
            ipCalls.incrementAndGet()
            return ipHandler(timeoutMs)
        }
    }

    private val baseNow = 1_700_000_000_000L
    private val config = LocationCaptureConfig(
        fastCacheMaxAgeMs = 5 * 60_000L,
        freshCacheMaxAgeMs = 15 * 60_000L,
        staleCacheMaxAgeMs = 60 * 60_000L,
        cellTimeoutMs = 500L,
        gpsTimeoutMs = 500L,
        ipTimeoutMs = 500L
    )

    @Test
    fun `fast path returns CACHE_FAST immediately when cache age under 5m`() {
        val recentPoint = GeoPoint(10.79, 106.70, timestampMs = baseNow - 2 * 60_000L)
        val adapter = FakeAdapter(cache = recentPoint, hasPerm = false, locEnabled = false)
        val engine = LocationCaptureEngine(adapter, nowMs = { baseNow })

        val result = engine.captureLocation(config)

        assertEquals(LocationSource.CACHE_FAST, result.source)
        assertEquals(recentPoint, result.location)
        assertFalse(result.approximate)
        assertEquals(0, adapter.cellCalls.get())
        assertEquals(0, adapter.gpsCalls.get())
        assertEquals(0, adapter.ipCalls.get())
    }

    @Test
    fun `parallel race returns CELL when cell wins and cancels GPS loser`() {
        val gpsCancelled = AtomicBoolean(false)
        val cellPoint = GeoPoint(10.791, 106.701, timestampMs = baseNow)
        val adapter = FakeAdapter(
            cache = null,
            cellHandler = { _, _ ->
                Thread.sleep(30)
                cellPoint
            },
            gpsHandler = { _, cancel ->
                cancel.onCancel { gpsCancelled.set(true) }
                Thread.sleep(400)
                GeoPoint(10.792, 106.702, timestampMs = baseNow)
            }
        )
        val engine = LocationCaptureEngine(adapter, nowMs = { baseNow })

        val result = engine.captureLocation(config)

        assertEquals(LocationSource.CELL, result.source)
        assertEquals(cellPoint, result.location)
        assertFalse(result.approximate)
        assertTrue("GPS loser should be cancelled when CELL wins", gpsCancelled.get())
        assertEquals(1, adapter.savedPoints.size)
        assertEquals(0, adapter.ipCalls.get())
    }

    @Test
    fun `permission denied routes to fallback with settingsHint false`() {
        val ipPoint = GeoPoint(10.80, 106.66, timestampMs = baseNow)
        val oldCache = GeoPoint(10.79, 106.70, timestampMs = baseNow - 25 * 60_000L)
        val adapter = FakeAdapter(
            cache = oldCache,
            hasPerm = false,
            locEnabled = true,
            ipHandler = { ipPoint }
        )
        val engine = LocationCaptureEngine(adapter, nowMs = { baseNow })

        val result = engine.captureLocation(config)

        assertEquals(LocationSource.IP, result.source)
        assertEquals(ipPoint, result.location)
        assertTrue(result.approximate)
        assertEquals(oldCache, result.fallbackCache)
        assertEquals(oldCache.timestampMs, result.fallbackCacheTimestampMs)
        assertFalse(result.settingsHint)
    }

    @Test
    fun `location toggle off returns IP with attached fallbackCache and settingsHint true`() {
        val ipPoint = GeoPoint(10.80, 106.66, timestampMs = baseNow)
        val oldCache = GeoPoint(10.79, 106.70, timestampMs = baseNow - 30 * 60_000L)
        val adapter = FakeAdapter(
            cache = oldCache,
            hasPerm = true,
            locEnabled = false,
            ipHandler = { ipPoint }
        )
        val engine = LocationCaptureEngine(adapter, nowMs = { baseNow })

        val result = engine.captureLocation(config)

        assertEquals(LocationSource.IP, result.source)
        assertEquals(ipPoint, result.location)
        assertTrue(result.approximate)
        assertEquals(oldCache, result.fallbackCache)
        assertEquals(oldCache.timestampMs, result.fallbackCacheTimestampMs)
        assertTrue(result.settingsHint)
        // IP result must NOT overwrite the real GPS/Cell cache
        assertEquals(0, adapter.savedPoints.size)
        assertEquals(oldCache, adapter.cache)
    }

    @Test
    fun `fallback returns CACHE when age between 5m and 15m without calling IP`() {
        val freshCache = GeoPoint(10.79, 106.70, timestampMs = baseNow - 10 * 60_000L)
        val adapter = FakeAdapter(
            cache = freshCache,
            hasPerm = true,
            locEnabled = false,
            ipHandler = { GeoPoint(10.80, 106.66, timestampMs = baseNow) }
        )
        val engine = LocationCaptureEngine(adapter, nowMs = { baseNow })

        val result = engine.captureLocation(config)

        assertEquals(LocationSource.CACHE, result.source)
        assertEquals(freshCache, result.location)
        assertFalse(result.approximate)
        assertEquals(0, adapter.ipCalls.get())
    }

    @Test
    fun `fallback returns CACHE_STALE when IP fails and cache age between 15m and 60m`() {
        val staleCache = GeoPoint(10.79, 106.70, timestampMs = baseNow - 40 * 60_000L)
        val adapter = FakeAdapter(
            cache = staleCache,
            hasPerm = true,
            locEnabled = false,
            ipHandler = { null }
        )
        val engine = LocationCaptureEngine(adapter, nowMs = { baseNow })

        val result = engine.captureLocation(config)

        assertEquals(LocationSource.CACHE_STALE, result.source)
        assertEquals(staleCache, result.location)
        assertTrue(result.approximate)
        assertEquals(staleCache.timestampMs, result.fallbackCacheTimestampMs)
    }

    @Test
    fun `fallback returns null with cachedAt metadata when IP fails and cache older than 60m`() {
        val expiredCache = GeoPoint(10.79, 106.70, timestampMs = baseNow - 90 * 60_000L)
        val adapter = FakeAdapter(
            cache = expiredCache,
            hasPerm = true,
            locEnabled = false,
            ipHandler = { null }
        )
        val engine = LocationCaptureEngine(adapter, nowMs = { baseNow })

        val result = engine.captureLocation(config)

        assertNull(result.location)
        assertNull(result.source)
        assertFalse(result.hasLocation)
        assertNotNull(result.fallbackCacheTimestampMs)
        assertEquals(expiredCache.timestampMs, result.fallbackCacheTimestampMs)
        assertTrue(result.settingsHint)
    }
}
