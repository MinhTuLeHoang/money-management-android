package com.minhtu.moneymanagement.widget

import android.content.Context
import org.json.JSONObject

data class BudgetWidgetItem(
    val id: String,
    val label: String,
    val isGlobal: Boolean,
    val spentPct: Int,
    val status: String // "OK" | "PACE_WARN" | "OVER"
)

data class BudgetWidgetData(
    val monthLabel: String,
    val expectedPct: Int,
    val items: List<BudgetWidgetItem>,
    val updatedAtMs: Long
)

object BudgetWidgetPrefs {
    private const val PREF_NAME = "mm_budget_widget"
    private const val KEY_JSON = "cached_widget_json"
    private const val KEY_UPDATED_AT = "cached_updated_at"

    fun saveRawJson(context: Context, rawJson: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, rawJson)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    fun load(context: Context): BudgetWidgetData? {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_JSON, null) ?: return null
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        return try {
            val obj = JSONObject(raw)
            val monthLabel = obj.optString("monthLabel", "Tháng hiện tại")
            val expectedPct = obj.optInt("expectedPct", 0).coerceIn(0, 100)
            val arr = obj.optJSONArray("items")
            val items = mutableListOf<BudgetWidgetItem>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    items.add(
                        BudgetWidgetItem(
                            id = item.optString("id"),
                            label = item.optString("label", "Danh mục"),
                            isGlobal = item.optBoolean("isGlobal", false),
                            spentPct = item.optInt("spentPct", 0).coerceAtLeast(0),
                            status = item.optString("status", "OK")
                        )
                    )
                }
            }
            BudgetWidgetData(
                monthLabel = monthLabel,
                expectedPct = expectedPct,
                items = items,
                updatedAtMs = updatedAt
            )
        } catch (_: Exception) {
            null
        }
    }
}
