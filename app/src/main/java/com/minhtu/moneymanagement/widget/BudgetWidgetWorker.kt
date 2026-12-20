package com.minhtu.moneymanagement.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.minhtu.moneymanagement.security.SecurePrefs
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class BudgetWidgetWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = SecurePrefs(applicationContext)
        val deviceToken = prefs.deviceToken
        val serverBase = prefs.serverBaseUrl
        if (deviceToken.isBlank() || serverBase.isBlank()) {
            BudgetWidgetProvider.updateAllWidgets(applicationContext)
            return Result.success()
        }

        val tzOffsetMinutes = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
        val endpoint = "$serverBase/api/budgets/widget?tzOffset=$tzOffsetMinutes"

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer $deviceToken")
            }

            if (conn.responseCode in 200..299) {
                val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                    it.readText()
                }
                BudgetWidgetPrefs.saveRawJson(applicationContext, body)
                BudgetWidgetProvider.updateAllWidgets(applicationContext, isRefreshing = false)
                Result.success()
            } else if (conn.responseCode == 401 || conn.responseCode == 403) {
                BudgetWidgetProvider.updateAllWidgets(applicationContext, isRefreshing = false)
                Result.failure()
            } else {
                BudgetWidgetProvider.updateAllWidgets(applicationContext, isRefreshing = false)
                Result.retry()
            }
        } catch (_: Exception) {
            BudgetWidgetProvider.updateAllWidgets(applicationContext, isRefreshing = false)
            Result.retry()
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val UNIQUE_IMMEDIATE = "budget_widget_immediate"
        private const val UNIQUE_PERIODIC = "budget_widget_periodic"

        fun enqueueImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<BudgetWidgetWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_IMMEDIATE, ExistingWorkPolicy.REPLACE, request)
        }

        fun enqueuePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<BudgetWidgetWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(
                    UNIQUE_PERIODIC,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
        }
    }
}
