package com.minhtu.moneymanagement.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import com.minhtu.moneymanagement.location.LocationAddressHelper
import com.minhtu.moneymanagement.security.SecurePrefs
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class GpsLogWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = SecurePrefs(applicationContext)
        val deviceToken = prefs.deviceToken
        val serverBase = prefs.serverBaseUrl
        if (deviceToken.isBlank() || serverBase.isBlank()) {
            return Result.success()
        }

        val location = fetchBestEffortLocation(applicationContext) ?: return Result.success()
        val placeName = LocationAddressHelper.resolveAddress(
            applicationContext,
            location.latitude,
            location.longitude
        )
        val source = inputData.getString(KEY_SOURCE) ?: "ZALOPAY_WIDGET"
        val capturedAtMs = inputData.getLong(KEY_CAPTURED_AT_MS, System.currentTimeMillis())

        val json = JSONObject().apply {
            put("latitude", location.latitude)
            put("longitude", location.longitude)
            if (!placeName.isNullOrBlank()) put("placeName", placeName)
            put("source", source)
            put("capturedAtMs", capturedAtMs)
        }

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$serverBase/api/gps-logs").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $deviceToken")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(json.toString())
                writer.flush()
            }
            when (conn.responseCode) {
                in 200..299, 400, 401, 403 -> Result.success()
                else -> Result.retry()
            }
        } catch (_: Exception) {
            Result.retry()
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchBestEffortLocation(context: Context): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return null

        try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val cts = CancellationTokenSource()
            val currentTask = client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
            val current = Tasks.await(currentTask, 4, TimeUnit.SECONDS)
            if (current != null) return current

            val last = Tasks.await(client.lastLocation, 2, TimeUnit.SECONDS)
            if (last != null) return last
        } catch (_: Exception) {
            // Fall through to LocationManager
        }

        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val gps = if (hasFine) lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) else null
            val net = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            when {
                gps != null && net != null -> if (gps.time >= net.time) gps else net
                else -> gps ?: net
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val KEY_SOURCE = "source"
        private const val KEY_CAPTURED_AT_MS = "captured_at_ms"

        fun enqueue(context: Context, source: String = "ZALOPAY_WIDGET") {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<GpsLogWorker>()
                .setConstraints(constraints)
                .setInputData(
                    workDataOf(
                        KEY_SOURCE to source,
                        KEY_CAPTURED_AT_MS to System.currentTimeMillis()
                    )
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("gps_log_$source", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
