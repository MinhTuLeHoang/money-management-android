package com.minhtu.moneymanagement.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.minhtu.moneymanagement.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

class SecurePrefs(context: Context) {
    private val prefs: SharedPreferences

    init {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        prefs = EncryptedSharedPreferences.create(
            context.applicationContext,
            "mm_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    var apiBaseUrl: String
        get() = (prefs.getString(KEY_API_BASE_URL, BuildConfig.DEFAULT_API_BASE_URL)
            ?: BuildConfig.DEFAULT_API_BASE_URL).trimEnd('/')
        set(value) = prefs.edit().putString(KEY_API_BASE_URL, value.trim().trimEnd('/')).apply()

    var webBaseUrl: String
        get() = (prefs.getString(KEY_WEB_BASE_URL, BuildConfig.DEFAULT_WEB_BASE_URL)
            ?: BuildConfig.DEFAULT_WEB_BASE_URL).trimEnd('/')
        set(value) = prefs.edit().putString(KEY_WEB_BASE_URL, value.trim().trimEnd('/')).apply()

    var ingestSecret: String
        get() = prefs.getString(KEY_INGEST_SECRET, "") ?: ""
        set(value) = prefs.edit().putString(KEY_INGEST_SECRET, value.trim()).apply()

    var supabaseUrl: String
        get() = (prefs.getString(KEY_SUPABASE_URL, "") ?: "").trimEnd('/')
        set(value) = prefs.edit().putString(KEY_SUPABASE_URL, value.trim().trimEnd('/')).apply()

    var supabaseAnonKey: String
        get() = prefs.getString(KEY_SUPABASE_ANON_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_ANON_KEY, value.trim()).apply()

    var googleWebClientId: String
        get() = prefs.getString(KEY_GOOGLE_CLIENT_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GOOGLE_CLIENT_ID, value.trim()).apply()

    var supabaseAccessToken: String
        get() = prefs.getString(KEY_ACCESS_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ACCESS_TOKEN, value).apply()

    var supabaseRefreshToken: String
        get() = prefs.getString(KEY_REFRESH_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_REFRESH_TOKEN, value).apply()

    var accessTokenExpiresAtMs: Long
        get() = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_EXPIRES_AT_MS, value).apply()

    var ownerEmail: String
        get() = prefs.getString(KEY_OWNER_EMAIL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_OWNER_EMAIL, value).apply()

    fun getWatchedPackageMap(): Map<String, String> {
        val raw = prefs.getString(KEY_WATCHED_PACKAGES, null)
        if (raw.isNullOrBlank()) {
            return DEFAULT_WATCHED_PACKAGES
        }
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val src = obj.optString(pkg, "").trim().uppercase()
                if (pkg.isNotBlank() && src.isNotBlank()) {
                    map[pkg.lowercase()] = src
                }
            }
            map
        } catch (_: Exception) {
            DEFAULT_WATCHED_PACKAGES
        }
    }

    fun setWatchedPackageMap(map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (pkg, src) ->
            val p = pkg.trim().lowercase()
            val s = src.trim().uppercase()
            if (p.isNotBlank() && s.isNotBlank()) {
                obj.put(p, s)
            }
        }
        prefs.edit().putString(KEY_WATCHED_PACKAGES, obj.toString()).apply()
    }

    fun recordRecentNotificationPackage(packageName: String) {
        val pkg = packageName.trim().lowercase()
        if (pkg.isBlank()) return
        val current = getRecentNotificationPackages().toMutableList()
        current.remove(pkg)
        current.add(0, pkg)
        val trimmed = current.take(15)
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        prefs.edit().putString(KEY_RECENT_NOTI_PACKAGES, arr.toString()).apply()
    }

    fun getRecentNotificationPackages(): List<String> {
        val raw = prefs.getString(KEY_RECENT_NOTI_PACKAGES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "")
                    if (v.isNotBlank()) add(v)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isConfigured(): Boolean {
        return ingestSecret.isNotBlank() &&
            supabaseAccessToken.isNotBlank() &&
            supabaseRefreshToken.isNotBlank()
    }

    fun clearAuthTokens() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT_MS)
            .remove(KEY_OWNER_EMAIL)
            .apply()
    }

    companion object {
        private const val KEY_API_BASE_URL = "api_base_url"
        private const val KEY_WEB_BASE_URL = "web_base_url"
        private const val KEY_INGEST_SECRET = "ingest_secret"
        private const val KEY_SUPABASE_URL = "supabase_url"
        private const val KEY_SUPABASE_ANON_KEY = "supabase_anon_key"
        private const val KEY_GOOGLE_CLIENT_ID = "google_web_client_id"
        private const val KEY_ACCESS_TOKEN = "supabase_access_token"
        private const val KEY_REFRESH_TOKEN = "supabase_refresh_token"
        private const val KEY_EXPIRES_AT_MS = "access_token_expires_at_ms"
        private const val KEY_OWNER_EMAIL = "owner_email"
        private const val KEY_WATCHED_PACKAGES = "watched_packages_map"
        private const val KEY_RECENT_NOTI_PACKAGES = "recent_noti_packages"

        val DEFAULT_WATCHED_PACKAGES = mapOf(
            "vn.com.msb.smartbanking" to "MSB",
            "vn.com.msb.mbank" to "MSB",
            "vn.com.vng.zalopay" to "ZALOPAY",
            "com.vng.zalopay" to "ZALOPAY",
            "com.mservice.momotransfer" to "MOMO"
        )
    }
}
