package com.minhtu.moneymanagement.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Resolves (latitude, longitude) into a structured Vietnamese street address
 * (house number, street, ward, district, city) using Android's built-in Geocoder.
 */
object LocationAddressHelper {

    private const val MAX_PLACE_NAME_LEN = 180

    fun resolveAddress(context: Context, latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale("vi", "VN"))
        val address = fetchFirstAddress(geocoder, latitude, longitude) ?: return null
        return formatAddress(address)
    }

    private fun fetchFirstAddress(geocoder: Geocoder, latitude: Double, longitude: Double): Address? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                var result: Address? = null
                val latch = CountDownLatch(1)
                geocoder.getFromLocation(latitude, longitude, 1) { addresses ->
                    result = addresses.firstOrNull()
                    latch.countDown()
                }
                latch.await(3000, TimeUnit.MILLISECONDS)
                result
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun formatAddress(address: Address): String? {
        val street = listOfNotNull(
            address.subThoroughfare?.trim()?.takeIf { it.isNotEmpty() },
            address.thoroughfare?.trim()?.takeIf { it.isNotEmpty() }
        ).joinToString(" ").trim()

        val rawParts = listOfNotNull(
            street.takeIf { it.isNotEmpty() },
            address.subLocality?.trim()?.takeIf { it.isNotEmpty() },
            address.subAdminArea?.trim()?.takeIf { it.isNotEmpty() },
            address.adminArea?.trim()?.takeIf { it.isNotEmpty() }
        )

        val uniqueParts = mutableListOf<String>()
        for (part in rawParts) {
            if (uniqueParts.none { it.equals(part, ignoreCase = true) }) {
                uniqueParts.add(part)
            }
        }

        val joined = if (uniqueParts.isNotEmpty()) {
            uniqueParts.joinToString(", ")
        } else {
            address.getAddressLine(0)?.trim().orEmpty()
        }

        if (joined.isBlank()) return null
        return if (joined.length > MAX_PLACE_NAME_LEN) {
            joined.take(MAX_PLACE_NAME_LEN).trimEnd(',', ' ')
        } else {
            joined
        }
    }
}
