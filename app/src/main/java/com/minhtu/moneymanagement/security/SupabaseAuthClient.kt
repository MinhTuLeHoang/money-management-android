package com.minhtu.moneymanagement.security

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class SupabaseSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
    val email: String
)

object SupabaseAuthClient {

    fun signInWithGoogleIdToken(
        supabaseUrl: String,
        anonKey: String,
        idToken: String
    ): SupabaseSession {
        val body = JSONObject().apply {
            put("provider", "google")
            put("id_token", idToken)
        }.toString()

        val response = postJson(
            urlStr = "${supabaseUrl.trimEnd('/')}/auth/v1/token?grant_type=id_token",
            headers = mapOf("apikey" to anonKey),
            body = body
        )
        return parseSession(response)
    }

    fun refreshSession(
        supabaseUrl: String,
        anonKey: String,
        refreshToken: String
    ): SupabaseSession {
        val body = JSONObject().apply {
            put("refresh_token", refreshToken)
        }.toString()

        val response = postJson(
            urlStr = "${supabaseUrl.trimEnd('/')}/auth/v1/token?grant_type=refresh_token",
            headers = mapOf("apikey" to anonKey),
            body = body
        )
        return parseSession(response)
    }

    fun requestWebViewTicket(apiBaseUrl: String, accessToken: String): String {
        val response = postJson(
            urlStr = "${apiBaseUrl.trimEnd('/')}/api/auth/webview-ticket",
            headers = mapOf("Authorization" to "Bearer $accessToken"),
            body = "{}"
        )
        val json = JSONObject(response)
        return json.getString("ticket")
    }

    private fun parseSession(raw: String): SupabaseSession {
        val json = JSONObject(raw)
        val accessToken = json.getString("access_token")
        val refreshToken = json.getString("refresh_token")
        val expiresIn = json.optLong("expires_in", 3600L)
        val userObj = json.optJSONObject("user")
        val email = userObj?.optString("email", "") ?: ""
        return SupabaseSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresInSeconds = expiresIn,
            email = email
        )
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

            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: $text")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
