package com.minhtu.moneymanagement.service

import android.Manifest
import android.app.Notification
import android.content.pm.PackageManager
import android.location.Location
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import com.minhtu.moneymanagement.data.PendingTxDbHelper
import com.minhtu.moneymanagement.worker.SyncTransactionsWorker
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TransactionNotificationListener : NotificationListenerService() {

    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        val packageName = item.packageName ?: return
        val extras = item.notification?.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val body = if (bigText.length >= text.length) bigText else text

        if (body.isBlank()) return
        if (!isRelevantSource(packageName, title, body)) return

        val occurredAtMs = if (item.postTime > 0) item.postTime else System.currentTimeMillis()

        ioExecutor.execute {
            val location = fetchBestEffortLocation()
            val db = PendingTxDbHelper(applicationContext)
            db.enqueue(
                packageName = packageName,
                title = title,
                body = body,
                latitude = location?.latitude,
                longitude = location?.longitude,
                occurredAtMs = occurredAtMs
            )
            SyncTransactionsWorker.enqueue(applicationContext)
        }
    }

    private fun isRelevantSource(packageName: String, title: String, body: String): Boolean {
        val pkgLower = packageName.lowercase()
        if (pkgLower in TARGET_PACKAGES) return true

        val combined = "$title $body".lowercase()
        return combined.contains("msb") ||
            combined.contains("maritime bank") ||
            combined.contains("zalopay") ||
            combined.contains("momo")
    }

    private fun fetchBestEffortLocation(): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return null

        return try {
            val client = LocationServices.getFusedLocationProviderClient(this)
            val currentTask = client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
            val current = Tasks.await(currentTask, 2500, TimeUnit.MILLISECONDS)
            current ?: Tasks.await(client.lastLocation, 1000, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        ioExecutor.shutdown()
        super.onDestroy()
    }

    companion object {
        private val TARGET_PACKAGES = setOf(
            "vn.com.msb.smartbanking",
            "vn.com.msb.mbank",
            "vn.com.vng.zalopay",
            "com.vng.zalopay",
            "com.mservice.momotransfer"
        )
    }
}
