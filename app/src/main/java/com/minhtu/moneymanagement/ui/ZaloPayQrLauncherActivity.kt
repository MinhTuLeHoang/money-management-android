package com.minhtu.moneymanagement.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.minhtu.moneymanagement.worker.GpsLogWorker

/**
 * Translucent trampoline Activity launched from the 1x1 Camera widget.
 * Captures raw GPS (+ street address) in background and opens ZaloPay QR scanner.
 */
class ZaloPayQrLauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        GpsLogWorker.enqueue(applicationContext, source = "ZALOPAY_WIDGET")
        openZaloPayQr()
        finish()
    }

    private fun openZaloPayQr() {
        val deeplinks = listOf(
            "zalopay://launch/f/qrcode",
            "zalopay://qr",
            "zalopay://scan",
            "zalopay://launch?page=qr"
        )
        for (link in deeplinks) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (intent.resolveActivity(packageManager) != null) {
                    startActivity(intent)
                    return
                }
            } catch (_: Exception) {
                // Try next candidate
            }
        }

        val packages = listOf("vn.com.vng.zalopay", "com.vng.zalopay")
        for (pkg in packages) {
            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
                return
            }
        }

        Toast.makeText(this, "Không tìm thấy ứng dụng ZaloPay", Toast.LENGTH_SHORT).show()
    }
}
