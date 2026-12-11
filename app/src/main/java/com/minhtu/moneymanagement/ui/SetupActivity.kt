package com.minhtu.moneymanagement.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
            val perms = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            locationPermissionLauncher.launch(perms.toTypedArray())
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

        val hasLoc = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        tvLocationStatus.text = if (hasLoc) "ĐÃ CẤP" else "CHƯA CẤP"

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(packageName)
        tvBatteryStatus.text = if (ignoringBattery) "TỐI ƯU" else "CẦN TẮT"

        tvAuthStatus.text = if (prefs.ownerEmail.isNotBlank()) {
            "Đã đăng nhập: ${prefs.ownerEmail}"
        } else {
            "Chưa đăng nhập Google"
        }

        val pending = PendingTxDbHelper(this).countPending()
        tvPendingCount.text = "Hàng đợi offline SQLite: $pending giao dịch"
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
