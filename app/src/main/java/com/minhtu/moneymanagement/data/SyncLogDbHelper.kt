package com.minhtu.moneymanagement.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SyncLogEntry(
    val id: Long,
    val createdAtMs: Long,
    val source: String,
    val method: String,
    val endpoint: String,
    val httpStatus: Int?,
    val errorMessage: String,
    val requestBody: String?,
    val responseBody: String?,
    val queueItemId: Long?
) {
    fun toFormattedText(): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val time = df.format(Date(createdAtMs))
        val statusText = httpStatus?.toString() ?: "NETWORK_ERROR"
        return buildString {
            appendLine("[$time] [$source] $method $endpoint (HTTP $statusText)")
            appendLine("Error: $errorMessage")
            if (!requestBody.isNullOrBlank()) {
                appendLine("Request: $requestBody")
            }
            if (!responseBody.isNullOrBlank()) {
                appendLine("Response: $responseBody")
            }
        }.trim()
    }
}

class SyncLogDbHelper private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_NAME (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                created_at_ms INTEGER NOT NULL,
                source TEXT NOT NULL,
                method TEXT NOT NULL,
                endpoint TEXT NOT NULL,
                http_status INTEGER,
                error_message TEXT NOT NULL,
                request_body TEXT,
                response_body TEXT,
                queue_item_id INTEGER
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_NAME")
        onCreate(db)
    }

    fun appendError(
        source: String,
        method: String,
        endpoint: String,
        httpStatus: Int?,
        errorMessage: String,
        requestBody: String? = null,
        responseBody: String? = null,
        queueItemId: Long? = null
    ): Long {
        val values = ContentValues().apply {
            put("created_at_ms", System.currentTimeMillis())
            put("source", source)
            put("method", method.uppercase())
            put("endpoint", endpoint)
            if (httpStatus != null) put("http_status", httpStatus) else putNull("http_status")
            put("error_message", errorMessage.ifBlank { "Unknown error" }.take(2000))
            if (requestBody.isNullOrBlank()) putNull("request_body") else put("request_body", requestBody.take(4000))
            if (responseBody.isNullOrBlank()) putNull("response_body") else put("response_body", responseBody.take(4000))
            if (queueItemId != null) put("queue_item_id", queueItemId) else putNull("queue_item_id")
        }
        val rowId = writableDatabase.insert(TABLE_NAME, null, values)
        trimOldLogs()
        return rowId
    }

    fun listLogs(limit: Int = 200): List<SyncLogEntry> {
        val items = mutableListOf<SyncLogEntry>()
        val cursor = readableDatabase.query(
            TABLE_NAME,
            null,
            null,
            null,
            null,
            null,
            "created_at_ms DESC, id DESC",
            limit.toString()
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                val statusIdx = c.getColumnIndexOrThrow("http_status")
                val reqIdx = c.getColumnIndexOrThrow("request_body")
                val resIdx = c.getColumnIndexOrThrow("response_body")
                val queueIdx = c.getColumnIndexOrThrow("queue_item_id")
                items.add(
                    SyncLogEntry(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                        source = c.getString(c.getColumnIndexOrThrow("source")),
                        method = c.getString(c.getColumnIndexOrThrow("method")),
                        endpoint = c.getString(c.getColumnIndexOrThrow("endpoint")),
                        httpStatus = if (c.isNull(statusIdx)) null else c.getInt(statusIdx),
                        errorMessage = c.getString(c.getColumnIndexOrThrow("error_message")),
                        requestBody = if (c.isNull(reqIdx)) null else c.getString(reqIdx),
                        responseBody = if (c.isNull(resIdx)) null else c.getString(resIdx),
                        queueItemId = if (c.isNull(queueIdx)) null else c.getLong(queueIdx)
                    )
                )
            }
        }
        return items
    }

    fun countLogs(): Int {
        val cursor = readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null)
        cursor.use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_NAME, null, null)
    }

    private fun trimOldLogs() {
        writableDatabase.execSQL(
            """
            DELETE FROM $TABLE_NAME
            WHERE id NOT IN (
                SELECT id FROM $TABLE_NAME ORDER BY created_at_ms DESC, id DESC LIMIT $MAX_LOGS
            )
            """.trimIndent()
        )
    }

    companion object {
        const val SOURCE_WEB_MUTATION = "WEB_MUTATION"
        const val SOURCE_NOTI_INGEST = "NOTI_INGEST"
        const val SOURCE_GPS_LOG = "GPS_LOG"

        private const val DB_NAME = "sync_logs.db"
        private const val DB_VERSION = 1
        private const val TABLE_NAME = "sync_logs"
        private const val MAX_LOGS = 500

        @Volatile
        private var instance: SyncLogDbHelper? = null

        fun getInstance(context: Context): SyncLogDbHelper {
            return instance ?: synchronized(this) {
                instance ?: SyncLogDbHelper(context.applicationContext).also { instance = it }
            }
        }
    }
}
