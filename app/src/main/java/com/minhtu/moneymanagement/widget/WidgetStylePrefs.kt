package com.minhtu.moneymanagement.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

data class WidgetStyle(
    val themeMode: String, // "SYSTEM" | "LIGHT" | "DARK"
    val opacityPct: Int    // 0..100
)

data class ResolvedWidgetColors(
    val isDark: Boolean,
    val bgColor: Int,
    val bgAlpha: Int,
    val primaryTextColor: Int,
    val secondaryTextColor: Int
)

object WidgetStylePrefs {
    private const val PREF_NAME = "mm_widget_style"
    private const val KEY_THEME_PREFIX = "theme_"
    private const val KEY_OPACITY_PREFIX = "opacity_"

    const val THEME_SYSTEM = "SYSTEM"
    const val THEME_LIGHT = "LIGHT"
    const val THEME_DARK = "DARK"

    fun save(context: Context, appWidgetId: Int, themeMode: String, opacityPct: Int) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$KEY_THEME_PREFIX$appWidgetId", themeMode)
            .putInt("$KEY_OPACITY_PREFIX$appWidgetId", opacityPct.coerceIn(0, 100))
            .apply()
    }

    fun load(context: Context, appWidgetId: Int): WidgetStyle {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val theme = prefs.getString("$KEY_THEME_PREFIX$appWidgetId", THEME_SYSTEM) ?: THEME_SYSTEM
        val opacity = prefs.getInt("$KEY_OPACITY_PREFIX$appWidgetId", 95).coerceIn(0, 100)
        return WidgetStyle(themeMode = theme, opacityPct = opacity)
    }

    fun delete(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_THEME_PREFIX$appWidgetId")
            .remove("$KEY_OPACITY_PREFIX$appWidgetId")
            .apply()
    }

    fun resolveColors(context: Context, style: WidgetStyle): ResolvedWidgetColors {
        val isSystemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val isDark = when (style.themeMode) {
            THEME_DARK -> true
            THEME_LIGHT -> false
            else -> isSystemDark
        }
        val bgColor = if (isDark) Color.parseColor("#0F172A") else Color.parseColor("#FFFFFF")
        val bgAlpha = Math.round(style.opacityPct * 2.55f).coerceIn(0, 255)
        val primaryTextColor = if (isDark) Color.parseColor("#F8FAFC") else Color.parseColor("#111827")
        val secondaryTextColor = if (isDark) Color.parseColor("#CBD5E1") else Color.parseColor("#6B7280")
        return ResolvedWidgetColors(
            isDark = isDark,
            bgColor = bgColor,
            bgAlpha = bgAlpha,
            primaryTextColor = primaryTextColor,
            secondaryTextColor = secondaryTextColor
        )
    }
}
