package com.minhtu.moneymanagement.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.minhtu.moneymanagement.location.LocationAddressHelper
import com.minhtu.moneymanagement.location.LocationCaptureHelper
import com.minhtu.moneymanagement.security.SecurePrefs
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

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

        val locResult = LocationCaptureHelper.captureLocation(applicationContext)
        val location = locResult.location ?: return Result.success()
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
            val code = conn.responseCode
            if (code in 200..299) {
                Result.success()
            } else {
                val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                com.minhtu.moneymanagement.data.SyncLogDbHelper.getInstance(applicationContext).appendError(
                    source = com.minhtu.moneymanagement.data.SyncLogDbHelper.SOURCE_GPS_LOG,
                    method = "POST",
                    endpoint = "/api/gps-logs",
                    httpStatus = code,
                    errorMessage = "HTTP $code: ${errBody.take(300).ifBlank { conn.responseMessage.orEmpty() }}",
                    requestBody = json.toString(),
                    responseBody = errBody
                )
                when (code) {
                    400, 401, 403 -> Result.success()
                    else -> Result.retry()
                }
            }
        } catch (e: Exception) {
            com.minhtu.moneymanagement.data.SyncLogDbHelper.getInstance(applicationContext).appendError(
                source = com.minhtu.moneymanagement.data.SyncLogDbHelper.SOURCE_GPS_LOG,
                method = "POST",
                endpoint = "/api/gps-logs",
                httpStatus = null,
                errorMessage = e.message ?: e.javaClass.simpleName,
                requestBody = json.toString()
            )
            Result.retry()
        } finally {
            conn?.disconnect()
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
