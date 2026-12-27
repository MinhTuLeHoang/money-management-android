package com.minhtu.moneymanagement.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.minhtu.moneymanagement.BuildConfig
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.data.OfflineMutation
import com.minhtu.moneymanagement.data.OfflineMutationDbHelper
import com.minhtu.moneymanagement.security.BackendClient
import com.minhtu.moneymanagement.security.SecurePrefs
import com.minhtu.moneymanagement.security.UnauthorizedDeviceException
import com.minhtu.moneymanagement.worker.OfflineMutationSender
import com.minhtu.moneymanagement.worker.SyncTransactionsWorker
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SecurePrefs
    private lateinit var authContainer: FrameLayout
    private lateinit var loadingContainer: FrameLayout
    private lateinit var landingContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var tvLoading: TextView
    private lateinit var progressLoading: ProgressBar
    private lateinit var ivHeroBg: ImageView
    private lateinit var ivHeroFg: ImageView
    private lateinit var btnRetryAuth: Button
    private lateinit var btnLandingLogin: Button
    private lateinit var tvLandingStatus: TextView
    private lateinit var tvAppVersion: TextView
    private val executor = Executors.newSingleThreadExecutor()

    private var pendingTicket: String? = null
    private var ticketInjected = false
    private var webViewConfigured = false
    private var biometricStarted = false
    private var biometricPassed = false
    private var pageLoadFailed = false
    private var lastRenderRecoveryMs = 0L
    private var syncConfirmDialogShowing = false
    private var defaultStatusBarColor = 0
    private var defaultNavigationBarColor = 0
    private var defaultLightStatusBars = true
    private var defaultLightNavigationBars = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        defaultStatusBarColor = window.statusBarColor
        defaultNavigationBarColor = window.navigationBarColor
        defaultLightStatusBars = insetsController.isAppearanceLightStatusBars
        defaultLightNavigationBars = insetsController.isAppearanceLightNavigationBars

        prefs = SecurePrefs(this)
        authContainer = findViewById(R.id.authContainer)
        loadingContainer = findViewById(R.id.loadingContainer)
        landingContainer = findViewById(R.id.landingContainer)
        webView = findViewById(R.id.webView)
        tvLoading = findViewById(R.id.tvLoading)
        progressLoading = findViewById(R.id.progressLoading)
        ivHeroBg = findViewById(R.id.ivHeroBg)
        ivHeroFg = findViewById(R.id.ivHeroFg)
        btnRetryAuth = findViewById(R.id.btnRetryAuth)
        applyHeroThemeIcon()
        btnLandingLogin = findViewById(R.id.btnLandingLogin)
        tvLandingStatus = findViewById(R.id.tvLandingStatus)
        tvAppVersion = findViewById(R.id.tvAppVersion)

        tvAppVersion.text = "v${BuildConfig.VERSION_NAME}"

        btnRetryAuth.setOnClickListener {
            btnRetryAuth.visibility = View.GONE
            loadingContainer.visibility = View.VISIBLE
            progressLoading.visibility = View.VISIBLE
            tvLoading.visibility = View.VISIBLE
            tvLoading.text = "Đang chờ xác thực sinh trắc học..."
            promptBiometricGate()
        }

        btnLandingLogin.setOnClickListener {
            startBrowserLogin()
        }

        findViewById<ImageButton>(R.id.btnOpenSetup).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnOpenSetupLoading).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.visibility == View.VISIBLE) {
                    webView.evaluateJavascript(
                        "(function(){ return window.__handleAndroidBack ? window.__handleAndroidBack() : false; })()"
                    ) { result ->
                        if (result != "true") {
                            if (webView.canGoBack()) {
                                webView.goBack()
                            } else {
                                finish()
                            }
                        }
                    }
                } else {
                    finish()
                }
            }
        })

        if (!handleOAuthCallbackIntent(intent)) {
            syncUiState()
        }
    }

    override fun onResume() {
        super.onResume()
        // If user logged out from SetupActivity or just returned, keep UI state in sync
        if (!prefs.isConfigured() && authContainer.visibility == View.VISIBLE) {
            biometricStarted = false
            biometricPassed = false
            syncUiState()
        } else {
            applySafeAreaColorForCurrentScreen()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthCallbackIntent(intent)
    }

    private fun syncUiState() {
        if (!prefs.isConfigured()) {
            landingContainer.visibility = View.VISIBLE
            authContainer.visibility = View.GONE
            applySafeAreaColorForCurrentScreen()
            return
        }

        landingContainer.visibility = View.GONE
        authContainer.visibility = View.VISIBLE
        if (!webViewConfigured) {
            configureLockedWebView()
            webViewConfigured = true
        }
        applySafeAreaColorForCurrentScreen()
        if (!biometricStarted) {
            biometricStarted = true
            promptBiometricGate()
        }
    }

    private fun startBrowserLogin() {
        val pkce = BackendClient.generatePkcePair()
        prefs.pendingPkceVerifier = pkce.codeVerifier
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Device" }
        val url = BackendClient.buildMobileAuthUrl(prefs.serverBaseUrl, pkce.codeChallenge, deviceName)
        startActivity(Intent(Intent.ACTION_VIEW, url))
    }

    private fun handleOAuthCallbackIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "moneymanager" || data.host != "auth") return false

        val code = data.getQueryParameter("code")?.trim().orEmpty()
        val verifier = prefs.pendingPkceVerifier
        if (code.isBlank() || verifier.isBlank()) {
            Toast.makeText(this, "Phiên đăng nhập không hợp lệ, vui lòng thử lại.", Toast.LENGTH_LONG).show()
            return false
        }

        landingContainer.visibility = View.VISIBLE
        authContainer.visibility = View.GONE
        btnLandingLogin.isEnabled = false
        tvLandingStatus.visibility = View.VISIBLE
        tvLandingStatus.text = "Đang hoàn tất đăng nhập..."

        executor.execute {
            try {
                val result = BackendClient.exchangeMobileAuthCode(prefs.serverBaseUrl, code, verifier)
                prefs.deviceId = result.deviceId
                prefs.deviceToken = result.deviceToken
                prefs.ownerEmail = result.email
                prefs.pendingPkceVerifier = ""
                SyncTransactionsWorker.enqueue(this)

                runOnUiThread {
                    btnLandingLogin.isEnabled = true
                    tvLandingStatus.visibility = View.GONE
                    syncUiState()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    btnLandingLogin.isEnabled = true
                    tvLandingStatus.text = "Đăng nhập thất bại: ${e.message}"
                }
            }
        }
        return true
    }

    private fun promptBiometricGate() {
        if (isFinishing || isDestroyed) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val biometricPrompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricPassed = true
                    loadDashboardWithOneTimeTicket()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    progressLoading.visibility = View.GONE
                    tvLoading.text = "Xác thực sinh trắc học thất bại: $errString"
                    btnRetryAuth.visibility = View.VISIBLE
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Mở khóa Money Manager")
            .setSubtitle("Xác thực vân tay hoặc khuôn mặt để xem tài chính")
            .setAllowedAuthenticators(authenticators)
            .build()

        try {
            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            progressLoading.visibility = View.GONE
            tvLoading.text = "Không thể mở xác thực sinh trắc học: ${e.message ?: "Lỗi hệ thống"}"
            btnRetryAuth.visibility = View.VISIBLE
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun updateWebViewCacheMode() {
        if (!webViewConfigured) return
        webView.settings.cacheMode = if (isNetworkAvailable()) {
            WebSettings.LOAD_DEFAULT
        } else {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        }
    }

    private fun loadDashboardWithOneTimeTicket() {
        pageLoadFailed = false
        updateWebViewCacheMode()
        val online = isNetworkAvailable()
        val existingCookies = CookieManager.getInstance().getCookie(prefs.serverBaseUrl).orEmpty()
        if (!online || existingCookies.contains("mm_session=")) {
            loadingContainer.visibility = View.VISIBLE
            progressLoading.visibility = View.VISIBLE
            tvLoading.visibility = View.VISIBLE
            tvLoading.text = if (online) {
                "Đang mở bảng điều khiển..."
            } else {
                "Đang ngoại tuyến — mở từ bộ nhớ đệm..."
            }
            applySafeAreaColorForCurrentScreen()
            webView.loadUrl(prefs.serverBaseUrl)
            return
        }

        loadingContainer.visibility = View.VISIBLE
        progressLoading.visibility = View.VISIBLE
        tvLoading.visibility = View.VISIBLE
        tvLoading.text = "Đang kết nối phiên làm việc..."
        applySafeAreaColorForCurrentScreen()
        executor.execute {
            try {
                val ticket = BackendClient.requestWebViewTicket(
                    prefs.serverBaseUrl,
                    prefs.deviceToken
                )
                pendingTicket = ticket
                ticketInjected = false

                runOnUiThread {
                    webView.loadUrl(prefs.serverBaseUrl)
                }
            } catch (_: UnauthorizedDeviceException) {
                prefs.clearAuthTokens()
                runOnUiThread {
                    biometricStarted = false
                    biometricPassed = false
                    Toast.makeText(this, "Phiên thiết bị đã hết hạn hoặc bị thu hồi.", Toast.LENGTH_LONG).show()
                    syncUiState()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressLoading.visibility = View.GONE
                    tvLoading.text = "Lỗi kết nối: ${e.message}"
                    btnRetryAuth.visibility = View.VISIBLE
                }
            }
        }
    }

    private inner class AndroidBridge {
        @JavascriptInterface
        fun openSettings() {
            runOnUiThread {
                startActivity(Intent(this@MainActivity, SetupActivity::class.java))
            }
        }

        @JavascriptInterface
        fun setTheme(theme: String?) {
            runOnUiThread {
                AppIconManager.applyThemeIcon(this@MainActivity, theme)
            }
        }

        @JavascriptInterface
        fun setThemeWithColor(theme: String?, safeAreaColor: String?) {
            runOnUiThread {
                AppIconManager.applyThemeIcon(this@MainActivity, theme)
                AppIconManager.saveSafeAreaColor(this@MainActivity, safeAreaColor)
                applySafeAreaColorForCurrentScreen()
            }
        }

        @JavascriptInterface
        fun refreshWebSession() {
            executor.execute {
                try {
                    val ticket = BackendClient.requestWebViewTicket(
                        prefs.serverBaseUrl,
                        prefs.deviceToken
                    )
                    val quotedTicket = JSONObject.quote(ticket)
                    runOnUiThread {
                        webView.evaluateJavascript(
                            "window.__exchangeWebViewTicket && window.__exchangeWebViewTicket($quotedTicket);",
                            null
                        )
                    }
                } catch (_: UnauthorizedDeviceException) {
                    prefs.clearAuthTokens()
                    runOnUiThread {
                        biometricStarted = false
                        biometricPassed = false
                        Toast.makeText(
                            this@MainActivity,
                            "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại.",
                            Toast.LENGTH_LONG
                        ).show()
                        syncUiState()
                    }
                } catch (_: Exception) {
                    // Network failure; keep current state
                }
            }
        }

        @JavascriptInterface
        fun enqueueOfflineRequest(payloadJson: String?): String {
            if (payloadJson.isNullOrBlank()) return ""
            return try {
                val obj = JSONObject(payloadJson)
                val key = obj.optString("idempotencyKey").trim()
                val method = obj.optString("method").trim().uppercase(Locale.US)
                val path = obj.optString("path").trim()
                val label = obj.optString("label").trim()
                val createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                val bodyJson = if (obj.isNull("body")) null else obj.opt("body")?.toString()

                // Strict allowlist guard so untrusted payloads cannot target arbitrary paths or auth routes
                if (key.isBlank() ||
                    method !in setOf("POST", "PATCH", "PUT", "DELETE") ||
                    !path.startsWith("/") ||
                    path.startsWith("/auth/") ||
                    path.contains("..")
                ) {
                    return ""
                }

                OfflineMutationDbHelper.getInstance(this@MainActivity).enqueue(
                    idempotencyKey = key,
                    method = method,
                    path = path,
                    bodyJson = bodyJson,
                    label = label,
                    createdAtMs = createdAtMs
                )
                notifyWebOfflineQueueCount()
                key
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun getPendingOfflineMutationCount(): Int {
            return OfflineMutationDbHelper.getInstance(this@MainActivity).countPending()
        }

        @JavascriptInterface
        fun onSessionVerified() {
            runOnUiThread {
                updateWebViewCacheMode()
                maybeShowOfflineApprovalDialog()
            }
        }

        @JavascriptInterface
        fun openSyncLogs() {
            runOnUiThread {
                startActivity(Intent(this@MainActivity, SyncLogsActivity::class.java))
            }
        }

        @JavascriptInterface
        fun requestCurrentLocation() {
            runOnUiThread {
                val hasFine = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

                if (!hasFine && !hasCoarse) {
                    dispatchLocationToWeb(null, null, "Chưa cấp quyền vị trí cho ứng dụng.")
                    return@runOnUiThread
                }

                val client = LocationServices.getFusedLocationProviderClient(this@MainActivity)
                val priority = if (hasFine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
                client.getCurrentLocation(priority, null)
                    .addOnSuccessListener { loc ->
                        if (loc != null) {
                            dispatchLocationToWeb(loc.latitude, loc.longitude, null)
                        } else {
                            client.lastLocation
                                .addOnSuccessListener { last ->
                                    if (last != null) {
                                        dispatchLocationToWeb(last.latitude, last.longitude, null)
                                    } else {
                                        dispatchLocationToWeb(null, null, "Không lấy được tín hiệu GPS từ thiết bị.")
                                    }
                                }
                                .addOnFailureListener { e ->
                                    dispatchLocationToWeb(null, null, e.message ?: "Lỗi GPS")
                                }
                        }
                    }
                    .addOnFailureListener { e ->
                        dispatchLocationToWeb(null, null, e.message ?: "Lỗi GPS")
                    }
            }
        }
    }

    private fun dispatchLocationToWeb(latitude: Double?, longitude: Double?, error: String?) {
        val latJs = latitude?.toString() ?: "null"
        val lngJs = longitude?.toString() ?: "null"
        val errJs = if (error != null) JSONObject.quote(error) else "null"
        webView.evaluateJavascript(
            "window.__onAndroidLocation && window.__onAndroidLocation($latJs, $lngJs, $errJs);",
            null
        )
    }

    private fun notifyWebOfflineQueueCount() {
        val count = OfflineMutationDbHelper.getInstance(this).countPending()
        runOnUiThread {
            if (webViewConfigured) {
                webView.evaluateJavascript(
                    "window.__onOfflineQueueUpdated && window.__onOfflineQueueUpdated($count);",
                    null
                )
            }
        }
    }

    private fun maybeShowOfflineApprovalDialog() {
        if (isFinishing || isDestroyed || syncConfirmDialogShowing) return
        if (!isNetworkAvailable()) return

        val cookies = CookieManager.getInstance().getCookie(prefs.serverBaseUrl).orEmpty()
        if (!cookies.contains("mm_session=")) return

        val pending = OfflineMutationDbHelper.getInstance(this).listPendingApproval(limit = 100)
        if (pending.isEmpty()) return

        syncConfirmDialogShowing = true
        val selected = BooleanArray(pending.size) { true }
        val timeFmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        val hint = TextView(this).apply {
            text = "Phát hiện ${pending.size} yêu cầu đã lưu lúc mất mạng. Vui lòng kiểm tra kỹ trước khi gửi lên server (bỏ tick mục đáng ngờ):"
            setTextColor(0xFF475569.toInt())
            textSize = 13f
            setPadding(0, 0, 0, (12 * resources.displayMetrics.density).toInt())
        }
        container.addView(hint)

        pending.forEachIndexed { idx, item ->
            val cb = CheckBox(this).apply {
                isChecked = true
                text = "${item.label}\n${item.method} ${item.path} · ${timeFmt.format(Date(item.createdAtMs))}"
                textSize = 12f
                setOnCheckedChangeListener { _, isChecked -> selected[idx] = isChecked }
            }
            container.addView(cb)

            if (!item.bodyJson.isNullOrBlank()) {
                val preview = TextView(this).apply {
                    text = item.bodyJson.take(240)
                    setTextColor(0xFF64748B.toInt())
                    textSize = 10f
                    setBackgroundColor(0xFFF1F5F9.toInt())
                    val p = (6 * resources.displayMetrics.density).toInt()
                    setPadding(p, p, p, p)
                }
                container.addView(preview)
            }
        }

        val scroll = ScrollView(this).apply {
            addView(container)
        }

        AlertDialog.Builder(this)
            .setTitle("Duyệt đồng bộ offline")
            .setView(scroll)
            .setCancelable(false)
            .setPositiveButton("Duyệt & Gửi") { _, _ ->
                val approved = pending.filterIndexed { i, _ -> selected[i] }
                sendApprovedOfflineMutations(approved)
            }
            .setNeutralButton("Để sau", null)
            .setNegativeButton("Huỷ bỏ hết") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Xoá toàn bộ yêu cầu chờ?")
                    .setMessage("Thao tác này sẽ xoá hết ${pending.size} yêu cầu offline chưa gửi.")
                    .setPositiveButton("Xoá hết") { _, _ ->
                        OfflineMutationDbHelper.getInstance(this).clearAll()
                        notifyWebOfflineQueueCount()
                        Toast.makeText(this, "Đã xoá hàng đợi yêu cầu offline", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Quay lại", null)
                    .show()
            }
            .setOnDismissListener {
                syncConfirmDialogShowing = false
            }
            .show()
    }

    private fun sendApprovedOfflineMutations(approved: List<OfflineMutation>) {
        if (approved.isEmpty()) {
            Toast.makeText(this, "Không có mục nào được chọn để gửi.", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Đang gửi ${approved.size} yêu cầu đã duyệt...", Toast.LENGTH_SHORT).show()
        executor.execute {
            val result = OfflineMutationSender.sendApprovedBlocking(this, approved)
            runOnUiThread {
                notifyWebOfflineQueueCount()
                if (result.succeededCount > 0 && webViewConfigured) {
                    webView.reload()
                }
                val msg = when {
                    result.authError ->
                        "Cookie hết hạn khi gửi (${result.failedCount} lỗi). Đã ghi log."
                    result.failedCount > 0 ->
                        "Đã gửi ${result.succeededCount}, lỗi ${result.failedCount}. Mở Log để xem & retry."
                    else ->
                        "Đã đồng bộ thành công ${result.succeededCount} yêu cầu!"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureLockedWebView() {
        val allowedHost = Uri.parse(prefs.serverBaseUrl).host.orEmpty()

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.addJavascriptInterface(AndroidBridge(), "MoneyManagerAndroid")

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = if (isNetworkAvailable()) {
                WebSettings.LOAD_DEFAULT
            } else {
                WebSettings.LOAD_CACHE_ELSE_NETWORK
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                val originHost = origin?.let { Uri.parse(it).host }.orEmpty()
                val hasLocPerm = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                callback?.invoke(origin, originHost == allowedHost && hasLocPerm, false)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUri = request?.url ?: return true
                val targetHost = targetUri.host.orEmpty()
                if (targetHost == allowedHost) {
                    return false
                }
                if (targetUri.scheme == "https" && targetHost.contains("google.com")) {
                    startActivity(Intent(Intent.ACTION_VIEW, targetUri))
                }
                return true
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    pageLoadFailed = true
                    loadingContainer.visibility = View.VISIBLE
                    progressLoading.visibility = View.GONE
                    tvLoading.visibility = View.VISIBLE
                    tvLoading.text = "Không tải được trang: ${error?.description ?: "Lỗi mạng"}"
                    btnRetryAuth.visibility = View.VISIBLE
                    applySafeAreaColorForCurrentScreen()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val ticket = pendingTicket
                if (ticket != null && !ticketInjected) {
                    ticketInjected = true
                    pendingTicket = null
                    val quotedTicket = JSONObject.quote(ticket)
                    val js = """
                        (function() {
                            window.__WEBVIEW_TICKET__ = $quotedTicket;
                            if (typeof window.__exchangeWebViewTicket === 'function') {
                                window.__exchangeWebViewTicket($quotedTicket);
                            }
                        })();
                    """.trimIndent()
                    webView.evaluateJavascript(js, null)
                }
                val themeSyncJs = """
                    (function() {
                        try {
                            var toHex = function(raw) {
                                if (!raw) return null;
                                var v = raw.trim();
                                if (/^#[0-9a-fA-F]{6}$/.test(v)) return v.toUpperCase();
                                var m = v.match(/\d+/g);
                                if (!m || m.length < 3) return null;
                                var h = function(n) {
                                    var x = Math.max(0, Math.min(255, Number(n)));
                                    return x.toString(16).padStart(2, '0').toUpperCase();
                                };
                                return '#' + h(m[0]) + h(m[1]) + h(m[2]);
                            };
                            var notify = function() {
                                var t = document.documentElement.getAttribute('data-theme') || localStorage.getItem('mm:theme');
                                var surface = getComputedStyle(document.documentElement).getPropertyValue('--color-surface');
                                var hex = toHex(surface);
                                var bridge = window.MoneyManagerAndroid;
                                if (!bridge) return;
                                if (typeof bridge.setThemeWithColor === 'function') {
                                    bridge.setThemeWithColor(t || '', hex || '');
                                } else if (t && typeof bridge.setTheme === 'function') {
                                    bridge.setTheme(t);
                                }
                            };
                            notify();
                            if (!window.__mmThemeObserverInstalled && typeof MutationObserver !== 'undefined') {
                                window.__mmThemeObserverInstalled = true;
                                new MutationObserver(notify).observe(document.documentElement, {
                                    attributes: true,
                                    attributeFilter: ['data-theme']
                                });
                            }
                        } catch (e) {}
                    })();
                """.trimIndent()
                webView.evaluateJavascript(themeSyncJs, null)

                if (!pageLoadFailed) {
                    loadingContainer.visibility = View.GONE
                    webView.visibility = View.VISIBLE
                }
                applySafeAreaColorForCurrentScreen()
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                // Prevent Android from killing the entire app when the OS reclaims
                // the WebView renderer process after sitting in the background.
                if (view != null) {
                    recoverFromDeadWebView(view)
                }
                return true
            }
        }
    }

    private fun recoverFromDeadWebView(deadView: WebView) {
        if (isFinishing || isDestroyed) return

        val parent = deadView.parent as? ViewGroup
        val insertIndex = parent?.indexOfChild(deadView) ?: 0
        val layoutParams = deadView.layoutParams ?: FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        parent?.removeView(deadView)
        runCatching {
            deadView.stopLoading()
            deadView.destroy()
        }

        val freshWebView = WebView(this).apply {
            id = R.id.webView
            visibility = View.GONE
            this.layoutParams = layoutParams
        }
        (parent ?: authContainer).addView(freshWebView, insertIndex.coerceAtLeast(0))
        webView = freshWebView
        webViewConfigured = false
        configureLockedWebView()
        webViewConfigured = true

        loadingContainer.visibility = View.VISIBLE
        progressLoading.visibility = View.VISIBLE
        tvLoading.visibility = View.VISIBLE
        btnRetryAuth.visibility = View.GONE
        applySafeAreaColorForCurrentScreen()

        val now = System.currentTimeMillis()
        if (now - lastRenderRecoveryMs < RENDER_RECOVERY_COOLDOWN_MS) {
            progressLoading.visibility = View.GONE
            tvLoading.text = "Trình hiển thị gặp sự cố. Vui lòng thử lại."
            btnRetryAuth.visibility = View.VISIBLE
            return
        }
        lastRenderRecoveryMs = now

        authContainer.post {
            if (isFinishing || isDestroyed) return@post
            if (biometricPassed) {
                tvLoading.text = "Đang khôi phục phiên làm việc..."
                loadDashboardWithOneTimeTicket()
            } else {
                tvLoading.text = "Đang chờ xác thực sinh trắc học..."
                promptBiometricGate()
            }
        }
    }

    private fun applySafeAreaColorForCurrentScreen() {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        val isShowingWebView = authContainer.visibility == View.VISIBLE && webView.visibility == View.VISIBLE
        if (!isShowingWebView) {
            window.statusBarColor = defaultStatusBarColor
            window.navigationBarColor = defaultNavigationBarColor
            insetsController.isAppearanceLightStatusBars = defaultLightStatusBars
            insetsController.isAppearanceLightNavigationBars = defaultLightNavigationBars
            return
        }

        val cachedHex = AppIconManager.getSafeAreaColor(this)
        val color = if (cachedHex != null) {
            runCatching { Color.parseColor(cachedHex) }.getOrDefault(defaultStatusBarColor)
        } else {
            defaultStatusBarColor
        }
        val isLight = ColorUtils.calculateLuminance(color) > 0.5
        window.statusBarColor = color
        window.navigationBarColor = color
        insetsController.isAppearanceLightStatusBars = isLight
        insetsController.isAppearanceLightNavigationBars = isLight
    }

    private fun applyHeroThemeIcon() {
        val (bgRes, fgRes) = when (AppIconManager.getActiveTheme(this)) {
            "blush-petal" -> R.drawable.ic_launcher_blush_petal_background to R.drawable.ic_launcher_blush_petal_foreground
            "warm-mocha" -> R.drawable.ic_launcher_warm_mocha_background to R.drawable.ic_launcher_warm_mocha_foreground
            "editorial-slate" -> R.drawable.ic_launcher_editorial_slate_background to R.drawable.ic_launcher_editorial_slate_foreground
            else -> R.drawable.ic_launcher_lavender_mist_background to R.drawable.ic_launcher_lavender_mist_foreground
        }
        ivHeroBg.setImageResource(bgRes)
        ivHeroFg.setImageResource(fgRes)
    }

    override fun onDestroy() {
        executor.shutdown()
        if (::webView.isInitialized) {
            runCatching {
                webView.stopLoading()
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.destroy()
            }
        }
        super.onDestroy()
    }

    companion object {
        private const val RENDER_RECOVERY_COOLDOWN_MS = 10_000L
    }
}
