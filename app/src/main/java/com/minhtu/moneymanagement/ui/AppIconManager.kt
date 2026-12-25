package com.minhtu.moneymanagement.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Switches the launcher app icon via <activity-alias> to match the active web theme.
 */
object AppIconManager {

    private const val PREF_NAME = "app_icon_prefs"
    private const val KEY_ACTIVE_THEME = "active_theme"
    private const val KEY_SAFE_AREA_COLOR = "safe_area_color"
    private const val DEFAULT_THEME = "lavender-mist"
    private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

    private val THEME_ALIAS_MAP = mapOf(
        "lavender-mist" to "com.minhtu.moneymanagement.ui.MainActivityLavenderMist",
        "blush-petal" to "com.minhtu.moneymanagement.ui.MainActivityBlushPetal",
        "warm-mocha" to "com.minhtu.moneymanagement.ui.MainActivityWarmMocha",
        "editorial-slate" to "com.minhtu.moneymanagement.ui.MainActivityEditorialSlate"
    )

    fun getActiveTheme(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ACTIVE_THEME, DEFAULT_THEME) ?: DEFAULT_THEME
    }

    fun getSafeAreaColor(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SAFE_AREA_COLOR, null)?.trim()
        return raw?.takeIf { HEX_COLOR_REGEX.matches(it) }
    }

    fun saveSafeAreaColor(context: Context, rawHex: String?) {
        val normalized = rawHex?.trim()?.uppercase()?.takeIf { HEX_COLOR_REGEX.matches(it) } ?: return
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_SAFE_AREA_COLOR, null) == normalized) return
        prefs.edit().putString(KEY_SAFE_AREA_COLOR, normalized).apply()
    }

    fun applyThemeIcon(context: Context, rawTheme: String?) {
        val theme = rawTheme?.trim()?.lowercase().takeIf { it in THEME_ALIAS_MAP } ?: return
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val current = prefs.getString(KEY_ACTIVE_THEME, DEFAULT_THEME)
        if (current == theme) return

        val pm = appContext.packageManager
        val targetAlias = THEME_ALIAS_MAP[theme] ?: return

        // Enable target alias first so there is never a moment with zero launcher icons
        pm.setComponentEnabledSetting(
            ComponentName(appContext, targetAlias),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )

        for ((otherTheme, aliasClass) in THEME_ALIAS_MAP) {
            if (otherTheme != theme) {
                pm.setComponentEnabledSetting(
                    ComponentName(appContext, aliasClass),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }

        prefs.edit().putString(KEY_ACTIVE_THEME, theme).apply()
    }
}
