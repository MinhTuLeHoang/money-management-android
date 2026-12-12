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

    var serverBaseUrl: String
        get() = (prefs.getString(KEY_SERVER_BASE_URL, BuildConfig.DEFAULT_SERVER_URL)
            ?.ifBlank { BuildConfig.DEFAULT_SERVER_URL }
            ?: BuildConfig.DEFAULT_SERVER_URL).trimEnd('/')
        set(value) {
            val cleaned = value.trim().trimEnd('/').ifBlank { BuildConfig.DEFAULT_SERVER_URL }
            prefs.edit().putString(KEY_SERVER_BASE_URL, cleaned).apply()
        }

    var deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DEVICE_ID, value.trim()).apply()

    var deviceToken: String
        get() = prefs.getString(KEY_DEVICE_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DEVICE_TOKEN, value.trim()).apply()

    var ownerEmail: String
        get() = prefs.getString(KEY_OWNER_EMAIL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_OWNER_EMAIL, value.trim()).apply()

    var pendingPkceVerifier: String
        get() = prefs.getString(KEY_PENDING_PKCE_VERIFIER, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PENDING_PKCE_VERIFIER, value).apply()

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

    fun isConfigured(): Boolean = deviceToken.isNotBlank()

    fun clearAuthTokens() {
        prefs.edit()
            .remove(KEY_DEVICE_ID)
            .remove(KEY_DEVICE_TOKEN)
            .remove(KEY_OWNER_EMAIL)
            .remove(KEY_PENDING_PKCE_VERIFIER)
            .apply()
    }

    companion object {
        private const val KEY_SERVER_BASE_URL = "server_base_url"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_TOKEN = "device_token"
        private const val KEY_OWNER_EMAIL = "owner_email"
        private const val KEY_PENDING_PKCE_VERIFIER = "pending_pkce_verifier"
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
