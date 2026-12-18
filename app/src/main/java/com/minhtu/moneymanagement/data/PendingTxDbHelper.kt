package com.minhtu.moneymanagement.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class PendingTx(
    val id: Long,
    val packageName: String,
    val sourceCode: String?,
    val title: String,
    val body: String,
    val latitude: Double?,
    val longitude: Double?,
    val occurredAtMs: Long,
    val retryCount: Int
)

class PendingTxDbHelper private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_NAME (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                package_name TEXT NOT NULL,
                source_code TEXT,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                latitude REAL,
                longitude REAL,
                occurred_at_ms INTEGER NOT NULL,
                retry_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            try {
                db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN source_code TEXT")
                return
            } catch (_: Exception) {
                // Fall back to recreate if schema is incompatible
            }
        }
        db.execSQL("DROP TABLE IF EXISTS $TABLE_NAME")
        onCreate(db)
    }

    fun enqueue(
        packageName: String,
        sourceCode: String?,
        title: String,
        body: String,
        latitude: Double?,
        longitude: Double?,
        occurredAtMs: Long
    ): Long {
        val values = ContentValues().apply {
            put("package_name", packageName)
            if (sourceCode.isNullOrBlank()) putNull("source_code") else put("source_code", sourceCode)
            put("title", title)
            put("body", body)
            if (latitude != null) put("latitude", latitude) else putNull("latitude")
            if (longitude != null) put("longitude", longitude) else putNull("longitude")
            put("occurred_at_ms", occurredAtMs)
            put("retry_count", 0)
        }
        return writableDatabase.insert(TABLE_NAME, null, values)
    }

    fun listPending(limit: Int = 50, maxRetries: Int = 10): List<PendingTx> {
        val items = mutableListOf<PendingTx>()
        val cursor = readableDatabase.query(
            TABLE_NAME,
            null,
            "retry_count < ?",
            arrayOf(maxRetries.toString()),
            null,
            null,
            "occurred_at_ms ASC",
            limit.toString()
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                val latitudeIdx = c.getColumnIndexOrThrow("latitude")
                val longitudeIdx = c.getColumnIndexOrThrow("longitude")
                val sourceCodeIdx = c.getColumnIndex("source_code")
                items.add(
                    PendingTx(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        packageName = c.getString(c.getColumnIndexOrThrow("package_name")),
                        sourceCode = if (sourceCodeIdx < 0 || c.isNull(sourceCodeIdx)) null else c.getString(sourceCodeIdx),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        body = c.getString(c.getColumnIndexOrThrow("body")),
                        latitude = if (c.isNull(latitudeIdx)) null else c.getDouble(latitudeIdx),
                        longitude = if (c.isNull(longitudeIdx)) null else c.getDouble(longitudeIdx),
                        occurredAtMs = c.getLong(c.getColumnIndexOrThrow("occurred_at_ms")),
                        retryCount = c.getInt(c.getColumnIndexOrThrow("retry_count"))
                    )
                )
            }
        }
        return items
    }

    fun deleteById(id: Long) {
        writableDatabase.delete(TABLE_NAME, "id = ?", arrayOf(id.toString()))
    }

    fun incrementRetry(id: Long) {
        writableDatabase.execSQL(
            "UPDATE $TABLE_NAME SET retry_count = retry_count + 1 WHERE id = ?",
            arrayOf(id)
        )
    }

    fun resetAllRetries() {
        writableDatabase.execSQL("UPDATE $TABLE_NAME SET retry_count = 0")
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_NAME, null, null)
    }

    fun countPending(): Int {
        val cursor = readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null)
        cursor.use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    companion object {
        private const val DB_NAME = "pending_transactions.db"
        private const val DB_VERSION = 3
        private const val TABLE_NAME = "pending_tx"

        @Volatile
        private var instance: PendingTxDbHelper? = null

        fun getInstance(context: Context): PendingTxDbHelper {
            return instance ?: synchronized(this) {
                instance ?: PendingTxDbHelper(context.applicationContext).also { instance = it }
            }
        }
    }
}
