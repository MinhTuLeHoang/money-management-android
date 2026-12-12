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
import com.minhtu.moneymanagement.security.HmacSigner
import com.minhtu.moneymanagement.security.SecurePrefs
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
        val prefs = SecurePrefs(applicationContext)
        val secret = prefs.ingestSecret
        val apiBase = prefs.apiBaseUrl
        if (secret.isBlank() || apiBase.isBlank()) {
            return Result.retry()
        }

        val db = PendingTxDbHelper.getInstance(applicationContext)
        val pending = db.listPending(limit = 50, maxRetries = MAX_RETRIES)
        if (pending.isEmpty()) {
            return Result.success()
        }

        var hasTransientFailure = false

        for (tx in pending) {
            val json = JSONObject().apply {
                put("packageName", tx.packageName)
                if (!tx.sourceCode.isNullOrBlank()) put("sourceCode", tx.sourceCode)
                put("title", tx.title)
                put("body", tx.body)
                if (tx.latitude != null) put("latitude", tx.latitude)
                if (tx.longitude != null) put("longitude", tx.longitude)
                put("occurredAtMs", tx.occurredAtMs)
            }
            val rawBody = json.toString()
            val ts = System.currentTimeMillis()
            val sig = HmacSigner.signIngest(secret, ts, rawBody)

            val statusCode = postIngest("$apiBase/api/ingest", ts, sig, rawBody)
            when {
                statusCode in 200..299 -> {
                    // Delete immediately once accepted/deduplicated/ignored by server
                    db.deleteById(tx.id)
                }
                statusCode == 400 -> {
                    // Malformed payload will never succeed on retry
                    db.deleteById(tx.id)
                }
                else -> {
                    db.incrementRetry(tx.id)
                    hasTransientFailure = true
                }
            }
        }

        return if (hasTransientFailure) Result.retry() else Result.success()
    }

    private fun postIngest(
        endpoint: String,
        timestampMs: Long,
        signature: String,
        rawBody: String
    ): Int {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(endpoint)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-Timestamp", timestampMs.toString())
                setRequestProperty("X-Signature", signature)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(rawBody)
                writer.flush()
            }
            conn.responseCode
        } catch (_: Exception) {
            -1
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "sync_pending_transactions"
        private const val MAX_RETRIES = 10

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
