package com.minhtu.moneymanagement.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class OfflineMutation(
    val id: Long,
    val idempotencyKey: String,
    val method: String,
    val path: String,
    val bodyJson: String?,
    val label: String,
    val createdAtMs: Long,
    val status: String,
    val retryCount: Int,
    val lastError: String?,
    val lastStatusCode: Int?
)

class OfflineMutationDbHelper private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_NAME (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                idempotency_key TEXT NOT NULL UNIQUE,
                method TEXT NOT NULL,
                path TEXT NOT NULL,
                body_json TEXT,
                label TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL,
                status TEXT NOT NULL DEFAULT 'PENDING',
                retry_count INTEGER NOT NULL DEFAULT 0,
                last_error TEXT,
                last_status_code INTEGER
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_NAME")
        onCreate(db)
    }

    fun enqueue(
        idempotencyKey: String,
        method: String,
        path: String,
        bodyJson: String?,
        label: String,
        createdAtMs: Long
    ): Long {
        val values = ContentValues().apply {
            put("idempotency_key", idempotencyKey)
            put("method", method.uppercase())
            put("path", path)
            if (bodyJson.isNullOrBlank()) putNull("body_json") else put("body_json", bodyJson)
            put("label", label.ifBlank { "${method.uppercase()} $path" })
            put("created_at_ms", createdAtMs)
            put("status", STATUS_PENDING)
            put("retry_count", 0)
            putNull("last_error")
            putNull("last_status_code")
        }
        return writableDatabase.insertWithOnConflict(
            TABLE_NAME,
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    fun listPendingApproval(limit: Int = 100): List<OfflineMutation> {
        return queryBySelection(
            selection = "status = ?",
            selectionArgs = arrayOf(STATUS_PENDING),
            limit = limit
        )
    }

    fun listAll(limit: Int = 200): List<OfflineMutation> {
        return queryBySelection(selection = null, selectionArgs = null, limit = limit)
    }

    fun getById(id: Long): OfflineMutation? {
        return queryBySelection(
            selection = "id = ?",
            selectionArgs = arrayOf(id.toString()),
            limit = 1
        ).firstOrNull()
    }

    fun countPending(): Int {
        val cursor = readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_NAME WHERE status = ?",
            arrayOf(STATUS_PENDING)
        )
        cursor.use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun countAll(): Int {
        val cursor = readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null)
        cursor.use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun markFailed(id: Long, statusCode: Int?, errorMessage: String) {
        val values = ContentValues().apply {
            put("status", STATUS_FAILED)
            put("last_error", errorMessage.take(2000))
            if (statusCode != null) put("last_status_code", statusCode) else putNull("last_status_code")
        }
        writableDatabase.update(TABLE_NAME, values, "id = ?", arrayOf(id.toString()))
        writableDatabase.execSQL(
            "UPDATE $TABLE_NAME SET retry_count = retry_count + 1 WHERE id = ?",
            arrayOf(id)
        )
    }

    fun resetToPending(id: Long) {
        val values = ContentValues().apply {
            put("status", STATUS_PENDING)
            putNull("last_error")
            putNull("last_status_code")
        }
        writableDatabase.update(TABLE_NAME, values, "id = ?", arrayOf(id.toString()))
    }

    fun resetAllFailedToPending() {
        val values = ContentValues().apply {
            put("status", STATUS_PENDING)
        }
        writableDatabase.update(TABLE_NAME, values, "status = ?", arrayOf(STATUS_FAILED))
    }

    fun deleteById(id: Long) {
        writableDatabase.delete(TABLE_NAME, "id = ?", arrayOf(id.toString()))
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_NAME, null, null)
    }

    private fun queryBySelection(
        selection: String?,
        selectionArgs: Array<String>?,
        limit: Int
    ): List<OfflineMutation> {
        val items = mutableListOf<OfflineMutation>()
        val cursor = readableDatabase.query(
            TABLE_NAME,
            null,
            selection,
            selectionArgs,
            null,
            null,
            "created_at_ms ASC",
            limit.toString()
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                val bodyIdx = c.getColumnIndexOrThrow("body_json")
                val errIdx = c.getColumnIndexOrThrow("last_error")
                val codeIdx = c.getColumnIndexOrThrow("last_status_code")
                items.add(
                    OfflineMutation(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        idempotencyKey = c.getString(c.getColumnIndexOrThrow("idempotency_key")),
                        method = c.getString(c.getColumnIndexOrThrow("method")),
                        path = c.getString(c.getColumnIndexOrThrow("path")),
                        bodyJson = if (c.isNull(bodyIdx)) null else c.getString(bodyIdx),
                        label = c.getString(c.getColumnIndexOrThrow("label")),
                        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                        status = c.getString(c.getColumnIndexOrThrow("status")),
                        retryCount = c.getInt(c.getColumnIndexOrThrow("retry_count")),
                        lastError = if (c.isNull(errIdx)) null else c.getString(errIdx),
                        lastStatusCode = if (c.isNull(codeIdx)) null else c.getInt(codeIdx)
                    )
                )
            }
        }
        return items
    }

    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_FAILED = "FAILED"

        private const val DB_NAME = "offline_mutations.db"
        private const val DB_VERSION = 1
        private const val TABLE_NAME = "offline_mutations"

        @Volatile
        private var instance: OfflineMutationDbHelper? = null

        fun getInstance(context: Context): OfflineMutationDbHelper {
            return instance ?: synchronized(this) {
                instance ?: OfflineMutationDbHelper(context.applicationContext).also { instance = it }
            }
        }
    }
}
