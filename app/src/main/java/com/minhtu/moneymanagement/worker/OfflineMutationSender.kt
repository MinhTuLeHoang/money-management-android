package com.minhtu.moneymanagement.worker

import android.content.Context
import android.webkit.CookieManager
import com.minhtu.moneymanagement.data.OfflineMutation
import com.minhtu.moneymanagement.data.OfflineMutationDbHelper
import com.minhtu.moneymanagement.data.SyncLogDbHelper
import com.minhtu.moneymanagement.security.SecurePrefs
import com.minhtu.moneymanagement.widget.BudgetWidgetWorker
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object OfflineMutationSender {

    data class SendBatchResult(
        val succeededCount: Int = 0,
        val failedCount: Int = 0,
        val authError: Boolean = false
    )

    private data class HttpOutcome(
        val statusCode: Int?,
        val responseBody: String,
        val errorMessage: String?
    )

    fun sendApprovedBlocking(context: Context, items: List<OfflineMutation>): SendBatchResult {
        if (items.isEmpty()) return SendBatchResult()

        val prefs = SecurePrefs(context)
        val serverBase = prefs.serverBaseUrl.trimEnd('/')
        val cookieHeader = CookieManager.getInstance().getCookie(serverBase).orEmpty()
        val mutationDb = OfflineMutationDbHelper.getInstance(context)
        val logDb = SyncLogDbHelper.getInstance(context)

        if (!cookieHeader.contains("mm_session=")) {
            val err = "Thiếu cookie mm_session đã xác thực. Vui lòng mở lại Dashboard và xác nhận phiên."
            for (item in items) {
                mutationDb.markFailed(item.id, 401, err)
                logDb.appendError(
                    source = SyncLogDbHelper.SOURCE_WEB_MUTATION,
                    method = item.method,
                    endpoint = "/api${item.path}",
                    httpStatus = 401,
                    errorMessage = err,
                    requestBody = item.bodyJson,
                    queueItemId = item.id
                )
            }
            return SendBatchResult(failedCount = items.size, authError = true)
        }

        var succeeded = 0
        var failed = 0
        var authError = false

        for (item in items) {
            val normalizedPath = if (item.path.startsWith("/")) item.path else "/${item.path}"
            val fullUrl = "$serverBase/api$normalizedPath"
            val outcome = executeWithCookie(
                urlStr = fullUrl,
                method = item.method,
                bodyJson = item.bodyJson,
                cookieHeader = cookieHeader,
                idempotencyKey = item.idempotencyKey
            )

            val code = outcome.statusCode
            if (code != null && code in 200..299) {
                mutationDb.deleteById(item.id)
                succeeded++
            } else {
                val msg = outcome.errorMessage ?: "HTTP ${code ?: "ERR"}"
                mutationDb.markFailed(item.id, code, msg)
                logDb.appendError(
                    source = SyncLogDbHelper.SOURCE_WEB_MUTATION,
                    method = item.method,
                    endpoint = "/api$normalizedPath",
                    httpStatus = code,
                    errorMessage = msg,
                    requestBody = item.bodyJson,
                    responseBody = outcome.responseBody,
                    queueItemId = item.id
                )
                failed++
                if (code == 401 || code == 403) {
                    authError = true
                    break
                }
            }
        }

        if (succeeded > 0) {
            BudgetWidgetWorker.enqueueImmediate(context)
        }

        return SendBatchResult(
            succeededCount = succeeded,
            failedCount = failed,
            authError = authError
        )
    }

    private fun executeWithCookie(
        urlStr: String,
        method: String,
        bodyJson: String?,
        cookieHeader: String,
        idempotencyKey: String
    ): HttpOutcome {
        var conn: HttpURLConnection? = null
        return try {
            val upper = method.uppercase()
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = upper
                connectTimeout = 10_000
                readTimeout = 20_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Cookie", cookieHeader)
                setRequestProperty("X-Idempotency-Key", idempotencyKey)
                if (!bodyJson.isNullOrBlank() && upper != "GET" && upper != "DELETE") {
                    doOutput = true
                } else if (!bodyJson.isNullOrBlank() && upper == "DELETE") {
                    doOutput = true
                }
            }

            if (conn.doOutput && !bodyJson.isNullOrBlank()) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(bodyJson)
                    writer.flush()
                }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
            }.orEmpty()
            HttpOutcome(
                statusCode = code,
                responseBody = text,
                errorMessage = if (code in 200..299) null else "HTTP $code: ${text.take(300).ifBlank { conn.responseMessage.orEmpty() }}"
            )
        } catch (e: Exception) {
            HttpOutcome(
                statusCode = null,
                responseBody = "",
                errorMessage = e.message ?: e.javaClass.simpleName
            )
        } finally {
            conn?.disconnect()
        }
    }
}
