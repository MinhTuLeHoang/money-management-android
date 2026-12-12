package com.minhtu.moneymanagement.security

import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

data class PkcePair(
    val codeVerifier: String,
    val codeChallenge: String
)

data class MobileAuthResult(
    val deviceId: String,
    val deviceToken: String,
    val email: String,
    val deviceName: String
)

class UnauthorizedDeviceException(message: String) : IllegalStateException(message)

object BackendClient {

    fun generatePkcePair(): PkcePair {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val verifier = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8))
        val challenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return PkcePair(codeVerifier = verifier, codeChallenge = challenge)
    }

    fun buildMobileAuthUrl(serverBaseUrl: String, codeChallenge: String, deviceName: String): Uri {
        return Uri.parse("${serverBaseUrl.trimEnd('/')}/auth/mobile")
            .buildUpon()
            .appendQueryParameter("challenge", codeChallenge)
            .appendQueryParameter("device", deviceName)
            .build()
    }

    fun exchangeMobileAuthCode(
        serverBaseUrl: String,
        code: String,
        codeVerifier: String
    ): MobileAuthResult {
        val body = JSONObject().apply {
            put("code", code)
            put("codeVerifier", codeVerifier)
        }.toString()

        val response = postJson(
            urlStr = "${serverBaseUrl.trimEnd('/')}/api/auth/mobile/exchange",
            headers = emptyMap(),
            body = body
        )
        val json = JSONObject(response)
        return MobileAuthResult(
            deviceId = json.getString("deviceId"),
            deviceToken = json.getString("deviceToken"),
            email = json.optString("email", ""),
            deviceName = json.optString("deviceName", "Android Device")
        )
    }

    fun requestWebViewTicket(serverBaseUrl: String, deviceToken: String): String {
        val response = postJson(
            urlStr = "${serverBaseUrl.trimEnd('/')}/api/auth/webview-ticket",
            headers = mapOf("Authorization" to "Bearer $deviceToken"),
            body = "{}"
        )
        return JSONObject(response).getString("ticket")
    }

    fun revokeDevice(serverBaseUrl: String, deviceToken: String) {
        if (deviceToken.isBlank()) return
        try {
            postJson(
                urlStr = "${serverBaseUrl.trimEnd('/')}/api/auth/mobile/revoke",
                headers = mapOf("Authorization" to "Bearer $deviceToken"),
                body = "{}"
            )
        } catch (_: Exception) {
            // Best-effort server revoke; local token will still be cleared
        }
    }

    private fun postJson(
        urlStr: String,
        headers: Map<String, String>,
        body: String
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
            }.orEmpty()

            if (code == 401 || code == 403) {
                throw UnauthorizedDeviceException("HTTP $code: $text")
            }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: $text")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
