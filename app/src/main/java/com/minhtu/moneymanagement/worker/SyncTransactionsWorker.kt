package com.minhtu.moneymanagement.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.minhtu.moneymanagement.data.PendingTxDbHelper
import com.minhtu.moneymanagement.data.SyncLogDbHelper
import com.minhtu.moneymanagement.location.LocationAddressHelper
import com.minhtu.moneymanagement.security.SecurePrefs
import com.minhtu.moneymanagement.widget.BudgetWidgetWorker
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class SyncTransactionsWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val summary = syncPendingBlocking(applicationContext, resetRetries = false)
        return when {
            summary.notConfigured || summary.authError -> Result.failure()
            summary.hasTransientFailure -> Result.retry()
            else -> Result.success()
        }
    }

    data class SyncSummary(
        val syncedCount: Int = 0,
        val remainingCount: Int = 0,
        val hasTransientFailure: Boolean = false,
        val authError: Boolean = false,
        val notConfigured: Boolean = false,
        val lastErrorStatus: Int? = null
    )

    companion object {
        private const val UNIQUE_WORK_NAME = "sync_pending_transactions"
        private const val MAX_RETRIES = 10

        fun syncPendingBlocking(context: Context, resetRetries: Boolean = false): SyncSummary {
            val prefs = SecurePrefs(context)
            val deviceToken = prefs.deviceToken
            val serverBase = prefs.serverBaseUrl
            if (deviceToken.isBlank() || serverBase.isBlank()) {
                return SyncSummary(
                    remainingCount = PendingTxDbHelper.getInstance(context).countPending(),
                    notConfigured = true
                )
            }

            val db = PendingTxDbHelper.getInstance(context)
            if (resetRetries) {
                db.resetAllRetries()
            }
            val pending = db.listPending(limit = 50, maxRetries = MAX_RETRIES)
            if (pending.isEmpty()) {
                return SyncSummary(remainingCount = db.countPending())
            }

            var syncedCount = 0
            var hasTransientFailure = false
            var lastErrorStatus: Int? = null

            for (tx in pending) {
                val resolvedPlaceName = if (tx.latitude != null && tx.longitude != null) {
                    LocationAddressHelper.resolveAddress(context, tx.latitude, tx.longitude)
                } else {
                    null
                }

                val json = JSONObject().apply {
                    put("packageName", tx.packageName)
                    if (!tx.sourceCode.isNullOrBlank()) put("sourceCode", tx.sourceCode)
                    put("title", tx.title)
                    put("body", tx.body)
                    if (tx.latitude != null) put("latitude", tx.latitude)
                    if (tx.longitude != null) put("longitude", tx.longitude)
                    if (!resolvedPlaceName.isNullOrBlank()) put("placeName", resolvedPlaceName)
                    put("occurredAtMs", tx.occurredAtMs)
                }
                val rawBody = json.toString()

                val ingestResult = postIngest("$serverBase/api/ingest", deviceToken, rawBody)
                val statusCode = ingestResult.statusCode
                when {
                    statusCode in 200..299 -> {
                        // Delete immediately once accepted/deduplicated/ignored by server
                        db.deleteById(tx.id)
                        syncedCount++
                    }
                    statusCode == 400 -> {
                        // Malformed payload will never succeed on retry; log before dropping
                        SyncLogDbHelper.getInstance(context).appendError(
                            source = SyncLogDbHelper.SOURCE_NOTI_INGEST,
                            method = "POST",
                            endpoint = "/api/ingest",
                            httpStatus = statusCode,
                            errorMessage = ingestResult.errorMessage ?: "HTTP 400 Bad Request",
                            requestBody = rawBody,
                            responseBody = ingestResult.responseBody,
                            queueItemId = tx.id
                        )
                        db.deleteById(tx.id)
                        syncedCount++
                    }
                    statusCode == 401 || statusCode == 403 -> {
                        SyncLogDbHelper.getInstance(context).appendError(
                            source = SyncLogDbHelper.SOURCE_NOTI_INGEST,
                            method = "POST",
                            endpoint = "/api/ingest",
                            httpStatus = statusCode,
                            errorMessage = ingestResult.errorMessage ?: "HTTP $statusCode Unauthorized",
                            requestBody = rawBody,
                            responseBody = ingestResult.responseBody,
                            queueItemId = tx.id
                        )
                        // Revoked or invalid device token — stop retrying until user signs in again
                        return SyncSummary(
                            syncedCount = syncedCount,
                            remainingCount = db.countPending(),
                            authError = true,
                            lastErrorStatus = statusCode
                        )
                    }
                    else -> {
                        SyncLogDbHelper.getInstance(context).appendError(
                            source = SyncLogDbHelper.SOURCE_NOTI_INGEST,
                            method = "POST",
                            endpoint = "/api/ingest",
                            httpStatus = if (statusCode > 0) statusCode else null,
                            errorMessage = ingestResult.errorMessage ?: "Lỗi mạng hoặc server ($statusCode)",
                            requestBody = rawBody,
                            responseBody = ingestResult.responseBody,
                            queueItemId = tx.id
                        )
                        db.incrementRetry(tx.id)
                        hasTransientFailure = true
                        lastErrorStatus = statusCode
                    }
                }
            }

            if (syncedCount > 0) {
                BudgetWidgetWorker.enqueueImmediate(context)
            }

            return SyncSummary(
                syncedCount = syncedCount,
                remainingCount = db.countPending(),
                hasTransientFailure = hasTransientFailure,
                lastErrorStatus = lastErrorStatus
            )
        }

        private data class IngestOutcome(
            val statusCode: Int,
            val responseBody: String = "",
            val errorMessage: String? = null
        )

        private fun postIngest(
            endpoint: String,
            deviceToken: String,
            rawBody: String
        ): IngestOutcome {
            var conn: HttpURLConnection? = null
            return try {
                val url = URL(endpoint)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Authorization", "Bearer $deviceToken")
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(rawBody)
                    writer.flush()
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                IngestOutcome(
                    statusCode = code,
                    responseBody = text,
                    errorMessage = if (code in 200..299) null else "HTTP $code: ${text.take(300).ifBlank { conn.responseMessage.orEmpty() }}"
                )
            } catch (e: Exception) {
                IngestOutcome(
                    statusCode = -1,
                    errorMessage = e.message ?: e.javaClass.simpleName
                )
            } finally {
                conn?.disconnect()
            }
        }

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<SyncTransactionsWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
