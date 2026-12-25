package com.minhtu.moneymanagement.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val versionName: String,
    val downloadUrl: String,
    val assetName: String,
    val sizeBytes: Long,
    val releaseNotes: String,
    val htmlUrl: String
)

/**
 * Kiểm tra, tải và cài đặt bản cập nhật APK trực tiếp từ GitHub Releases (0 KB dependency).
 * Tự động dọn file APK trong `cacheDir/updates` sau khi cài đặt ở lần mở app kế tiếp.
 */
object AppUpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/MinhTuLeHoang/money-management-android/releases/latest"
    private const val LATEST_RELEASE_WEB_URL =
        "https://github.com/MinhTuLeHoang/money-management-android/releases/latest"
    private const val RELEASE_DOWNLOAD_BASE =
        "https://github.com/MinhTuLeHoang/money-management-android/releases/download"
    const val RELEASES_PAGE_URL =
        "https://github.com/MinhTuLeHoang/money-management-android/releases"

    fun checkLatestRelease(currentVersionName: String): Result<AppReleaseInfo?> = runCatching {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "money-management-android")
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_FORBIDDEN || code == 429) {
                // Unauthenticated api.github.com is rate-limited to 60 req/hr per shared IP.
                // Fall back to the web /releases/latest redirect, which has no API rate limit.
                return@runCatching checkViaLatestRedirect(currentVersionName)
            }
            if (code !in 200..299) {
                throw IllegalStateException("GitHub API trả về HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "").trim().removePrefix("v")
            if (tag.isBlank() || !isNewerVersion(tag, currentVersionName)) {
                return@runCatching null
            }

            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var apkName = "money-management-v$tag.apk"
            var apkSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkName = name
                        apkUrl = asset.optString("browser_download_url", "")
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            if (apkUrl.isBlank()) {
                throw IllegalStateException("Bản phát hành v$tag chưa có file APK đính kèm")
            }

            AppReleaseInfo(
                versionName = tag,
                downloadUrl = apkUrl,
                assetName = apkName,
                sizeBytes = apkSize,
                releaseNotes = json.optString("body", "").trim(),
                htmlUrl = json.optString("html_url", RELEASES_PAGE_URL)
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun checkViaLatestRedirect(currentVersionName: String): AppReleaseInfo? {
        val conn = (URL(LATEST_RELEASE_WEB_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "money-management-android")
        }
        try {
            val code = conn.responseCode
            val location = conn.getHeaderField("Location").orEmpty()
            if (code !in 300..399 || location.isBlank()) {
                throw IllegalStateException("GitHub API bị giới hạn (HTTP 403) và fallback trả về HTTP $code")
            }
            val rawTag = location.substringAfter("/releases/tag/", "").substringBefore('?').substringBefore('#').trim()
            val tag = rawTag.removePrefix("v")
            if (tag.isBlank() || !isNewerVersion(tag, currentVersionName)) {
                return null
            }
            val apkName = "money-management-v$tag.apk"
            val apkUrl = "$RELEASE_DOWNLOAD_BASE/$rawTag/$apkName"
            return AppReleaseInfo(
                versionName = tag,
                downloadUrl = apkUrl,
                assetName = apkName,
                sizeBytes = 0L,
                releaseNotes = "Bản cập nhật mới v$tag (lấy qua GitHub Releases).",
                htmlUrl = location
            )
        } finally {
            conn.disconnect()
        }
    }

    fun downloadApk(
        context: Context,
        downloadUrl: String,
        fileName: String,
        onProgress: (Int) -> Unit
    ): Result<File> = runCatching {
        cleanupOldApksSync(context)
        val updatesDir = File(context.cacheDir, "updates").apply { if (!exists()) mkdirs() }
        val outFile = File(updatesDir, fileName)

        val conn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("User-Agent", "money-management-android")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Tải APK thất bại (HTTP $code)")
            }
            val totalBytes = conn.contentLengthLong
            var downloaded = 0L
            var lastPct = -1

            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var n: Int
                    while (input.read(buf).also { n = it } > 0) {
                        output.write(buf, 0, n)
                        downloaded += n
                        if (totalBytes > 0) {
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            onProgress(100)
            outFile
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Mở trình cài đặt APK hệ thống. Trả về `true` nếu đã mở trình cài đặt,
     * hoặc `false` nếu vừa điều hướng sang Cài đặt để bật quyền cài đặt từ nguồn này.
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    fun cleanupOldApksSync(context: Context) {
        val updatesDir = File(context.cacheDir, "updates")
        if (!updatesDir.exists()) return
        updatesDir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = remote.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val cParts = current.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }
}
