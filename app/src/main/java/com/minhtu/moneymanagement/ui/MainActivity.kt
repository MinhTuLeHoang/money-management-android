package com.minhtu.moneymanagement.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.security.SecurePrefs
import com.minhtu.moneymanagement.security.SupabaseAuthClient
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SecurePrefs
    private lateinit var webView: WebView
    private lateinit var tvLoading: TextView
    private lateinit var btnRetryAuth: Button
    private val executor = Executors.newSingleThreadExecutor()

    private var pendingTicket: String? = null
    private var ticketInjected = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Prevent screenshots & app-switcher previews of financial data
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        setContentView(R.layout.activity_main)

        prefs = SecurePrefs(this)
        webView = findViewById(R.id.webView)
        tvLoading = findViewById(R.id.tvLoading)
        btnRetryAuth = findViewById(R.id.btnRetryAuth)

        btnRetryAuth.setOnClickListener {
            btnRetryAuth.visibility = View.GONE
            promptBiometricGate()
        }

        findViewById<Button>(R.id.btnOpenSetup).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.visibility == View.VISIBLE && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (!prefs.isConfigured()) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }

        configureLockedWebView()
        promptBiometricGate()
    }

    private fun promptBiometricGate() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val biometricPrompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    loadDashboardWithOneTimeTicket()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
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

        biometricPrompt.authenticate(promptInfo)
    }

    private fun loadDashboardWithOneTimeTicket() {
        tvLoading.text = "Đang lấy vé phiên làm việc..."
        executor.execute {
            try {
                // Silent token refresh if near expiry (never asks Google Sign-In again)
                val now = System.currentTimeMillis()
                if (now >= prefs.accessTokenExpiresAtMs - 60_000L &&
                    prefs.supabaseUrl.isNotBlank() &&
                    prefs.supabaseAnonKey.isNotBlank()
                ) {
                    val refreshed = SupabaseAuthClient.refreshSession(
                        prefs.supabaseUrl,
                        prefs.supabaseAnonKey,
                        prefs.supabaseRefreshToken
                    )
                    prefs.supabaseAccessToken = refreshed.accessToken
                    prefs.supabaseRefreshToken = refreshed.refreshToken
                    prefs.accessTokenExpiresAtMs = now + refreshed.expiresInSeconds * 1000L
                }

                val ticket = SupabaseAuthClient.requestWebViewTicket(
                    prefs.apiBaseUrl,
                    prefs.supabaseAccessToken
                )
                pendingTicket = ticket
                ticketInjected = false

                runOnUiThread {
                    webView.loadUrl(prefs.webBaseUrl)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvLoading.text = "Lỗi kết nối phiên: ${e.message}"
                    btnRetryAuth.visibility = View.VISIBLE
                    Toast.makeText(this, "Vui lòng kiểm tra cấu hình hoặc đăng nhập lại", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureLockedWebView() {
        val allowedHost = Uri.parse(prefs.webBaseUrl).host.orEmpty()

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUri = request?.url ?: return true
                val targetHost = targetUri.host.orEmpty()
                // Allow same-host navigation; open external links (e.g. Google Maps) in external browser
                if (targetHost == allowedHost) {
                    return false
                }
                if (targetUri.scheme == "https" && targetHost.contains("google.com")) {
                    startActivity(Intent(Intent.ACTION_VIEW, targetUri))
                }
                return true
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
                tvLoading.visibility = View.GONE
                webView.visibility = View.VISIBLE
            }
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
