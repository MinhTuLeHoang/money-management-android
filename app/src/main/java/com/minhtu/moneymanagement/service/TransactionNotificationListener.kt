package com.minhtu.moneymanagement.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.minhtu.moneymanagement.data.PendingTxDbHelper
import com.minhtu.moneymanagement.location.LocationCaptureHelper
import com.minhtu.moneymanagement.security.SecurePrefs
import com.minhtu.moneymanagement.worker.SyncTransactionsWorker
import java.util.concurrent.Executors

class TransactionNotificationListener : NotificationListenerService() {

    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        val packageName = item.packageName ?: return
        if (packageName == applicationContext.packageName) return

        val extras = item.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val body = if (bigText.length >= text.length) bigText else text

        if (body.isBlank()) return

        val prefs = SecurePrefs(applicationContext)
        prefs.recordRecentNotificationPackage(packageName)

        val watchedMap = prefs.getWatchedPackageMap()
        val mappedSource = resolveSourceCode(packageName, title, body, watchedMap) ?: return

        val occurredAtMs = if (item.postTime > 0) item.postTime else System.currentTimeMillis()

        ioExecutor.execute {
            val locResult = LocationCaptureHelper.captureLocation(applicationContext)
            val loc = locResult.location
            val db = PendingTxDbHelper.getInstance(applicationContext)
            db.enqueue(
                packageName = packageName,
                sourceCode = mappedSource,
                title = title,
                body = body,
                latitude = loc?.latitude,
                longitude = loc?.longitude,
                occurredAtMs = occurredAtMs
            )
            SyncTransactionsWorker.enqueue(applicationContext)
        }
    }

    private fun resolveSourceCode(
        packageName: String,
        title: String,
        body: String,
        watchedMap: Map<String, String>
    ): String? {
        val pkgLower = packageName.lowercase()
        val directMatch = watchedMap[pkgLower]
        if (!directMatch.isNullOrBlank()) return directMatch

        // Only apply keyword fallback for SMS apps so chat apps (Zalo, Messenger) never trigger false positives
        if (pkgLower in SMS_PACKAGES) {
            val combined = "$title $body".lowercase()
            return when {
                combined.contains("msb") || combined.contains("maritime bank") -> "MSB"
                combined.contains("zalopay") -> "ZALOPAY"
                combined.contains("momo") -> "MOMO"
                else -> null
            }
        }

        return null
    }

    override fun onDestroy() {
        ioExecutor.shutdown()
        super.onDestroy()
    }

    companion object {
        private val SMS_PACKAGES = setOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms"
        )
    }
}
