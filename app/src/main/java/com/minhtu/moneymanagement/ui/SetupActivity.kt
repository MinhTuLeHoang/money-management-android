package com.minhtu.moneymanagement.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.data.PendingTxDbHelper
import com.minhtu.moneymanagement.security.SecurePrefs
import com.minhtu.moneymanagement.security.SupabaseAuthClient
import com.minhtu.moneymanagement.worker.SyncTransactionsWorker
import java.util.concurrent.Executors

class SetupActivity : AppCompatActivity() {

    private lateinit var prefs: SecurePrefs
    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var tvNotiStatus: TextView
    private lateinit var tvLocationStatus: TextView
    private lateinit var tvBatteryStatus: TextView
    private lateinit var tvAuthStatus: TextView
    private lateinit var tvPendingCount: TextView
    private lateinit var tvWatchedAppsSummary: TextView

    private lateinit var etApiUrl: EditText
    private lateinit var etWebUrl: EditText
    private lateinit var etIngestSecret: EditText
    private lateinit var etSupabaseUrl: EditText
    private lateinit var etSupabaseAnonKey: EditText
    private lateinit var etGoogleClientId: EditText

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshStatusBadges()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)

        prefs = SecurePrefs(this)

        tvNotiStatus = findViewById(R.id.tvNotiStatus)
        tvLocationStatus = findViewById(R.id.tvLocationStatus)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        tvAuthStatus = findViewById(R.id.tvAuthStatus)
        tvPendingCount = findViewById(R.id.tvPendingCount)
        tvWatchedAppsSummary = findViewById(R.id.tvWatchedAppsSummary)

        etApiUrl = findViewById(R.id.etApiUrl)
        etWebUrl = findViewById(R.id.etWebUrl)
        etIngestSecret = findViewById(R.id.etIngestSecret)
        etSupabaseUrl = findViewById(R.id.etSupabaseUrl)
        etSupabaseAnonKey = findViewById(R.id.etSupabaseAnonKey)
        etGoogleClientId = findViewById(R.id.etGoogleClientId)

        etApiUrl.setText(prefs.apiBaseUrl)
        etWebUrl.setText(prefs.webBaseUrl)
        etIngestSecret.setText(prefs.ingestSecret)
        etSupabaseUrl.setText(prefs.supabaseUrl)
        etSupabaseAnonKey.setText(prefs.supabaseAnonKey)
        etGoogleClientId.setText(prefs.googleWebClientId)

        findViewById<Button>(R.id.btnNotiAccess).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnLocationPerm).setOnClickListener {
            val hasFine = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

            if (!hasFine) {
                val perms = mutableListOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                locationPermissionLauncher.launch(perms.toTypedArray())
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_BACKGROUND_LOCATION
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                AlertDialog.Builder(this)
                    .setTitle("Cho phép vị trí chạy nền")
                    .setMessage("Để gắn địa điểm GPS khi nhận thông báo lúc tắt màn hình, vui lòng chọn \"Cho phép mọi lúc\" (Allow all the time).")
                    .setPositiveButton("Mở Cài Đặt") { _, _ ->
                        locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    }
                    .setNegativeButton("Để sau", null)
                    .show()
            } else {
                Toast.makeText(this, "Quyền vị trí đã đầy đủ!", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnWatchedApps).setOnClickListener {
            showWatchedAppsPickerDialog()
        }

        findViewById<Button>(R.id.btnBatteryOpt).setOnClickListener {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }

        findViewById<Button>(R.id.btnSaveConfig).setOnClickListener {
            saveConfigInputs()
            Toast.makeText(this, "Đã lưu cấu hình vào Android Keystore", Toast.LENGTH_SHORT).show()
            SyncTransactionsWorker.enqueue(this)
        }

        findViewById<Button>(R.id.btnGoogleSignIn).setOnClickListener {
            saveConfigInputs()
            startGoogleSignIn()
        }

        findViewById<Button>(R.id.btnOpenDashboard).setOnClickListener {
            saveConfigInputs()
            if (!prefs.isConfigured()) {
                Toast.makeText(
                    this,
                    "Vui lòng nhập Ingest Secret và đăng nhập Google trước.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatusBadges()
    }

    private fun saveConfigInputs() {
        prefs.apiBaseUrl = etApiUrl.text.toString()
        prefs.webBaseUrl = etWebUrl.text.toString()
        prefs.ingestSecret = etIngestSecret.text.toString()
        prefs.supabaseUrl = etSupabaseUrl.text.toString()
        prefs.supabaseAnonKey = etSupabaseAnonKey.text.toString()
        prefs.googleWebClientId = etGoogleClientId.text.toString()
    }

    private fun refreshStatusBadges() {
        val notiEnabled = NotificationManagerCompat.getEnabledListenerPackages(this)
            .contains(packageName)
        tvNotiStatus.text = if (notiEnabled) "ĐÃ BẬT" else "CHƯA BẬT"

        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasBg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        tvLocationStatus.text = when {
            hasFine && hasBg -> "ĐÃ CẤP (NỀN)"
            hasFine -> "CHỈ KHI MỞ APP"
            else -> "CHƯA CẤP"
        }

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(packageName)
        tvBatteryStatus.text = if (ignoringBattery) "TỐI ƯU" else "CẦN TẮT"

        tvAuthStatus.text = if (prefs.ownerEmail.isNotBlank()) {
            "Đã đăng nhập: ${prefs.ownerEmail}"
        } else {
            "Chưa đăng nhập Google"
        }

        val pending = PendingTxDbHelper.getInstance(this).countPending()
        tvPendingCount.text = "Hàng đợi offline SQLite: $pending giao dịch"

        val watched = prefs.getWatchedPackageMap()
        val summaryText = watched.entries
            .groupBy({ it.value }, { it.key })
            .entries
            .joinToString(", ") { (src, pkgs) -> "$src (${pkgs.size})" }
        tvWatchedAppsSummary.text = if (watched.isEmpty()) {
            "Chưa chọn app nào"
        } else {
            "Đang theo dõi ${watched.size} app: $summaryText"
        }
    }

    private data class InstalledAppItem(
        val packageName: String,
        val label: String,
        val icon: Drawable?,
        val isRecent: Boolean,
        val mappedSource: String?
    )

    private fun showWatchedAppsPickerDialog() {
        val pm = packageManager
        val watchedMap = prefs.getWatchedPackageMap().toMutableMap()
        val recentSet = prefs.getRecentNotificationPackages().toSet()

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolvedApps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val seenPkgs = HashSet<String>()
        val allItems = mutableListOf<InstalledAppItem>()
        for (ri in resolvedApps) {
            val pkg = ri.activityInfo?.packageName?.lowercase() ?: continue
            if (pkg == packageName.lowercase() || !seenPkgs.add(pkg)) continue
            val label = ri.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
            val icon = try { ri.loadIcon(pm) } catch (_: Exception) { null }
            allItems.add(
                InstalledAppItem(
                    packageName = pkg,
                    label = label,
                    icon = icon,
                    isRecent = pkg in recentSet,
                    mappedSource = watchedMap[pkg]
                )
            )
        }

        allItems.sortWith(
            compareByDescending<InstalledAppItem> { it.mappedSource != null }
                .thenByDescending { it.isRecent }
                .thenBy { it.label.lowercase() }
        )

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 16)
        }
        val searchInput = EditText(this).apply {
            hint = "Tìm tên app (VD: MSB, Techcombank, MoMo...)"
        }
        val listView = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.5).toInt()
            )
        }
        container.addView(searchInput)
        container.addView(listView)

        val filtered = allItems.toMutableList()
        val adapter = object : ArrayAdapter<InstalledAppItem>(this, 0, filtered) {
            override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View {
                val row = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(12, 16, 12, 16)
                    addView(ImageView(context).apply {
                        id = android.R.id.icon
                        layoutParams = LinearLayout.LayoutParams(96, 96).apply { marginEnd = 24 }
                    })
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(context).apply {
                            id = android.R.id.text1
                            textSize = 15f
                        })
                        addView(TextView(context).apply {
                            id = android.R.id.text2
                            textSize = 12f
                            setTextColor(0xFF64748B.toInt())
                        })
                    })
                }
                val item = getItem(position)!!
                row.findViewById<ImageView>(android.R.id.icon).setImageDrawable(item.icon)
                val badge = when {
                    item.mappedSource != null -> " [${item.mappedSource}]"
                    item.isRecent -> " (Vừa gửi noti)"
                    else -> ""
                }
                row.findViewById<TextView>(android.R.id.text1).text = "${item.label}$badge"
                row.findViewById<TextView>(android.R.id.text2).text = item.packageName
                return row
            }
        }
        listView.adapter = adapter

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase().orEmpty()
                filtered.clear()
                filtered.addAll(
                    if (q.isEmpty()) allItems
                    else allItems.filter {
                        it.label.lowercase().contains(q) ||
                            it.packageName.contains(q) ||
                            (it.mappedSource?.lowercase()?.contains(q) == true)
                    }
                )
                adapter.notifyDataSetChanged()
            }
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("Chọn app ngân hàng / ví")
            .setView(container)
            .setNegativeButton("Đóng") { _, _ -> refreshStatusBadges() }
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val selected = filtered[position]
            val codeInput = EditText(this).apply {
                hint = "Mã nguồn tiền (VD: MSB, ZALOPAY, MOMO, TCB)"
                setText(watchedMap[selected.packageName] ?: "")
            }
            AlertDialog.Builder(this)
                .setTitle(selected.label)
                .setMessage("Nhập mã nguồn tiền (code trên Web) để gắn cho app này:")
                .setView(codeInput)
                .setPositiveButton("Lưu") { _, _ ->
                    val code = codeInput.text.toString().trim().uppercase()
                    if (code.isNotBlank()) {
                        watchedMap[selected.packageName] = code
                    } else {
                        watchedMap.remove(selected.packageName)
                    }
                    prefs.setWatchedPackageMap(watchedMap)
                    val idx = allItems.indexOfFirst { it.packageName == selected.packageName }
                    if (idx >= 0) {
                        allItems[idx] = selected.copy(mappedSource = code.ifBlank { null })
                    }
                    filtered[position] = selected.copy(mappedSource = code.ifBlank { null })
                    adapter.notifyDataSetChanged()
                    refreshStatusBadges()
                }
                .setNeutralButton("Bỏ theo dõi") { _, _ ->
                    watchedMap.remove(selected.packageName)
                    prefs.setWatchedPackageMap(watchedMap)
                    val idx = allItems.indexOfFirst { it.packageName == selected.packageName }
                    if (idx >= 0) {
                        allItems[idx] = selected.copy(mappedSource = null)
                    }
                    filtered[position] = selected.copy(mappedSource = null)
                    adapter.notifyDataSetChanged()
                    refreshStatusBadges()
                }
                .setNegativeButton("Huỷ", null)
                .show()
        }

        dialog.show()
    }

    private fun startGoogleSignIn() {
        val clientId = prefs.googleWebClientId
        val supabaseUrl = prefs.supabaseUrl
        val anonKey = prefs.supabaseAnonKey
        if (clientId.isBlank() || supabaseUrl.isBlank() || anonKey.isBlank()) {
            Toast.makeText(
                this,
                "Thiếu Supabase URL, Anon Key hoặc Google Web Client ID.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(clientId)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        val credentialManager = CredentialManager.create(this)
        credentialManager.getCredentialAsync(
            this,
            request,
            null,
            ContextCompat.getMainExecutor(this),
            object : androidx.credentials.CredentialManagerCallback<androidx.credentials.GetCredentialResponse, androidx.credentials.exceptions.GetCredentialException> {
                override fun onResult(result: androidx.credentials.GetCredentialResponse) {
                    val credential = result.credential
                    if (credential is androidx.credentials.CustomCredential &&
                        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                    ) {
                        val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
                        exchangeGoogleToken(supabaseUrl, anonKey, googleCred.idToken)
                    } else {
                        Toast.makeText(this@SetupActivity, "Credential không hợp lệ", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onError(e: androidx.credentials.exceptions.GetCredentialException) {
                    Toast.makeText(
                        this@SetupActivity,
                        "Đăng nhập Google thất bại: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    private fun exchangeGoogleToken(supabaseUrl: String, anonKey: String, idToken: String) {
        executor.execute {
            try {
                val session = SupabaseAuthClient.signInWithGoogleIdToken(supabaseUrl, anonKey, idToken)
                prefs.supabaseAccessToken = session.accessToken
                prefs.supabaseRefreshToken = session.refreshToken
                prefs.accessTokenExpiresAtMs = System.currentTimeMillis() + session.expiresInSeconds * 1000L
                prefs.ownerEmail = session.email

                runOnUiThread {
                    refreshStatusBadges()
                    Toast.makeText(this, "Đăng nhập thành công!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Lỗi Supabase Auth: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
