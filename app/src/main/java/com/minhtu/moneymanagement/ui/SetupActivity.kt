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
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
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
import com.minhtu.moneymanagement.BuildConfig
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.data.PendingTxDbHelper
import com.minhtu.moneymanagement.security.BackendClient
import com.minhtu.moneymanagement.security.SecurePrefs
import com.minhtu.moneymanagement.update.AppReleaseInfo
import com.minhtu.moneymanagement.update.AppUpdateChecker
import com.minhtu.moneymanagement.worker.SyncTransactionsWorker
import java.io.File
import java.util.concurrent.Executors

class SetupActivity : AppCompatActivity() {

    private lateinit var prefs: SecurePrefs
    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var tvNotiStatus: TextView
    private lateinit var tvLocationStatus: TextView
    private lateinit var tvLocationWarning: TextView
    private lateinit var tvBatteryStatus: TextView
    private lateinit var tvAuthStatus: TextView
    private lateinit var tvPendingCount: TextView
    private lateinit var tvWatchedAppsSummary: TextView
    private lateinit var btnNotiAccess: Button
    private lateinit var btnLocationPerm: Button
    private lateinit var btnBatteryOpt: Button
    private lateinit var btnOpenDashboard: Button
    private lateinit var btnAuthAction: Button
    private lateinit var btnCheckUpdate: Button
    private lateinit var btnSyncNow: Button
    private lateinit var btnClearQueue: Button
    private lateinit var offlineActionsRow: LinearLayout
    private var pendingApkInstall: File? = null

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
        tvLocationWarning = findViewById(R.id.tvLocationWarning)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        tvAuthStatus = findViewById(R.id.tvAuthStatus)
        tvPendingCount = findViewById(R.id.tvPendingCount)
        tvWatchedAppsSummary = findViewById(R.id.tvWatchedAppsSummary)
        btnNotiAccess = findViewById(R.id.btnNotiAccess)
        btnLocationPerm = findViewById(R.id.btnLocationPerm)
        btnBatteryOpt = findViewById(R.id.btnBatteryOpt)
        btnOpenDashboard = findViewById(R.id.btnOpenDashboard)
        btnAuthAction = findViewById(R.id.btnAuthAction)
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate)
        btnSyncNow = findViewById(R.id.btnSyncNow)
        btnClearQueue = findViewById(R.id.btnClearQueue)
        offlineActionsRow = findViewById(R.id.offlineActionsRow)
        findViewById<Button>(R.id.btnViewSyncLogs).setOnClickListener {
            startActivity(Intent(this, SyncLogsActivity::class.java))
        }

        executor.execute { AppUpdateChecker.cleanupOldApksSync(this) }

        findViewById<TextView>(R.id.tvSetupVersion).text = "v${BuildConfig.VERSION_NAME}"
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        btnNotiAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnLocationPerm.setOnClickListener {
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
                    .setMessage("Để gắn địa điểm GPS khi nhận thông báo lúc tắt màn hình, hãy vào Quyền → Vị trí → chọn \"Cho phép mọi lúc\" (Allow all the time).")
                    .setPositiveButton("Mở Cài Đặt") { _, _ ->
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", packageName, null)
                        }
                        startActivity(intent)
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

        btnBatteryOpt.setOnClickListener {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }

        btnSyncNow.setOnClickListener {
            triggerManualSync()
        }

        btnClearQueue.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Xoá hàng đợi offline?")
                .setMessage("Thao tác này sẽ xoá toàn bộ giao dịch đang chờ đồng bộ trong SQLite trên máy.")
                .setPositiveButton("Xoá hết") { _, _ ->
                    PendingTxDbHelper.getInstance(this).clearAll()
                    refreshStatusBadges()
                    Toast.makeText(this, "Đã xoá hàng đợi offline", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Huỷ", null)
                .show()
        }

        btnOpenDashboard.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }

        btnAuthAction.setOnClickListener {
            if (prefs.isConfigured()) {
                performLogout()
            } else {
                startActivity(Intent(this, MainActivity::class.java))
                finish()
            }
        }

        btnCheckUpdate.setOnClickListener {
            checkForUpdates()
        }

        findViewById<Button>(R.id.btnAdvancedServer).setOnClickListener {
            showAdvancedServerDialog()
        }

        applyActiveTheme()
    }

    override fun onResume() {
        super.onResume()
        applyActiveTheme()
        refreshStatusBadges()
        val apkToInstall = pendingApkInstall
        if (apkToInstall != null && apkToInstall.exists() && packageManager.canRequestPackageInstalls()) {
            pendingApkInstall = null
            AppUpdateChecker.installApk(this, apkToInstall)
        }
    }

    private fun applyActiveTheme() {
        val palette = NativeThemePalette.current(this)
        palette.applySystemBars(this, palette.canvas)

        val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as? ViewGroup ?: return
        root.setBackgroundColor(palette.canvas)
        val mainColumn = root.getChildAt(0) as? ViewGroup ?: return

        val backBtn = findViewById<ImageButton>(R.id.btnBack)
        backBtn.setColorFilter(palette.inkPrimary)

        val skipBadgeIds = setOf(
            R.id.tvNotiStatus,
            R.id.tvLocationStatus,
            R.id.tvBatteryStatus,
            R.id.tvLocationWarning
        )
        val primaryBtnIds = setOf(R.id.btnOpenDashboard)
        val tonalBtnIds = setOf(R.id.btnNotiAccess, R.id.btnLocationPerm, R.id.btnBatteryOpt, R.id.btnCheckUpdate, R.id.btnSyncNow)
        val outlinedBtnIds = setOf(R.id.btnWatchedApps, R.id.btnAuthAction, R.id.btnViewSyncLogs)
        val destructiveBtnIds = setOf(R.id.btnClearQueue)
        val textBtnIds = setOf(R.id.btnAdvancedServer)

        fun styleRecursive(view: View) {
            when (view) {
                is Button -> {
                    when (view.id) {
                        in primaryBtnIds -> palette.stylePrimaryButton(view)
                        in tonalBtnIds -> palette.styleTonalButton(view)
                        in outlinedBtnIds -> palette.styleOutlinedButton(view, destructive = false)
                        in destructiveBtnIds -> palette.styleOutlinedButton(view, destructive = true)
                        in textBtnIds -> palette.styleTextButton(view)
                    }
                }
                is TextView -> {
                    if (view.id in skipBadgeIds) return
                    when (view.id) {
                        R.id.tvSetupVersion -> view.setTextColor(palette.inkMuted)
                        else -> {
                            val sp = view.textSize / resources.displayMetrics.scaledDensity
                            if (sp >= 14f && view.typeface?.isBold == true) {
                                view.setTextColor(palette.inkPrimary)
                            } else {
                                view.setTextColor(palette.inkSecondary)
                            }
                        }
                    }
                }
                is ViewGroup -> {
                    for (i in 0 until view.childCount) {
                        styleRecursive(view.getChildAt(i))
                    }
                }
                else -> {
                    val h = view.layoutParams?.height ?: 0
                    if (h in 1..4) {
                        view.setBackgroundColor(palette.lineSubtle)
                    }
                }
            }
        }

        // First child is top bar; subsequent LinearLayouts are cards
        for (i in 0 until mainColumn.childCount) {
            val child = mainColumn.getChildAt(i)
            if (i > 0 && child is android.widget.LinearLayout) {
                child.background = palette.cardDrawable(this, 16f)
            }
            styleRecursive(child)
        }
    }

    private fun triggerManualSync() {
        btnSyncNow.isEnabled = false
        btnSyncNow.text = "Đang đồng bộ..."
        executor.execute {
            val summary = SyncTransactionsWorker.syncPendingBlocking(this, resetRetries = true)
            runOnUiThread {
                btnSyncNow.isEnabled = true
                btnSyncNow.text = "Đồng bộ ngay"
                refreshStatusBadges()

                val msg = when {
                    summary.notConfigured ->
                        "Chưa đăng nhập hoặc thiếu Server URL"
                    summary.authError ->
                        "Phiên đăng nhập hết hạn (${summary.lastErrorStatus}), vui lòng đăng nhập lại"
                    summary.hasTransientFailure ->
                        "Đã đồng bộ ${summary.syncedCount} giao dịch, còn ${summary.remainingCount} giao dịch lỗi mạng/server (${summary.lastErrorStatus})"
                    summary.syncedCount > 0 ->
                        "Đã đồng bộ ${summary.syncedCount} giao dịch lên server"
                    else ->
                        "Không có giao dịch nào cần đồng bộ"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun performLogout() {
        val token = prefs.deviceToken
        val serverUrl = prefs.serverBaseUrl
        prefs.clearAuthTokens()
        executor.execute {
            BackendClient.revokeDevice(serverUrl, token)
        }
        Toast.makeText(this, "Đã đăng xuất thiết bị", Toast.LENGTH_SHORT).show()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
    }

    private fun showAdvancedServerDialog() {
        val input = EditText(this).apply {
            setText(prefs.serverBaseUrl)
            hint = BuildConfig.DEFAULT_SERVER_URL
        }
        AlertDialog.Builder(this)
            .setTitle("Cài đặt nâng cao")
            .setMessage("Địa chỉ Server BFF (chỉ thay đổi khi dev/staging):")
            .setView(input)
            .setPositiveButton("Lưu") { _, _ ->
                prefs.serverBaseUrl = input.text.toString()
                Toast.makeText(this, "Đã lưu Server URL", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Mặc định") { _, _ ->
                prefs.serverBaseUrl = BuildConfig.DEFAULT_SERVER_URL
                Toast.makeText(this, "Đã khôi phục mặc định", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun applyBadgeStyle(view: TextView, isOk: Boolean, okText: String, warnText: String) {
        view.text = if (isOk) okText else warnText
        view.setBackgroundResource(if (isOk) R.drawable.bg_badge_ok else R.drawable.bg_badge_warn)
        view.setTextColor(if (isOk) 0xFF166534.toInt() else 0xFF92400E.toInt())
    }

    private fun refreshStatusBadges() {
        val notiEnabled = NotificationManagerCompat.getEnabledListenerPackages(this)
            .contains(packageName)
        applyBadgeStyle(tvNotiStatus, notiEnabled, "ĐÃ BẬT", "CHƯA BẬT")
        btnNotiAccess.visibility = if (notiEnabled) View.GONE else View.VISIBLE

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
        val locText = when {
            hasFine && hasBg -> "ĐÃ CẤP (NỀN)"
            hasFine -> "CHỈ KHI MỞ APP"
            else -> "CHƯA CẤP"
        }
        applyBadgeStyle(tvLocationStatus, hasFine && hasBg, locText, locText)
        btnLocationPerm.visibility = if (hasFine && hasBg) View.GONE else View.VISIBLE
        tvLocationWarning.visibility = if (hasFine && hasBg) View.GONE else View.VISIBLE
        if (!hasFine) {
            tvLocationWarning.text = "⚠️ Chưa cấp quyền vị trí. App sẽ không thể lưu tọa độ và địa chỉ nơi thanh toán."
        } else if (!hasBg) {
            tvLocationWarning.text = "⚠️ Quyền vị trí hiện chỉ ở mức \"Khi dùng ứng dụng\". Vui lòng bấm Cấp quyền → chọn \"Cho phép mọi lúc\" để lưu được địa điểm khi tắt màn hình."
        }

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(packageName)
        applyBadgeStyle(tvBatteryStatus, ignoringBattery, "ĐÃ CHO PHÉP", "CẦN THIẾT LẬP")
        btnBatteryOpt.visibility = if (ignoringBattery) View.GONE else View.VISIBLE

        val loggedIn = prefs.isConfigured()
        tvAuthStatus.text = if (loggedIn) {
            "Đã đăng nhập: ${prefs.ownerEmail.ifBlank { "Chủ sở hữu" }}"
        } else {
            "Chưa đăng nhập"
        }
        btnOpenDashboard.visibility = if (loggedIn) View.VISIBLE else View.GONE
        btnAuthAction.text = if (loggedIn) "Đăng xuất" else "Quay lại Đăng nhập"

        val pending = PendingTxDbHelper.getInstance(this).countPending()
        val pendingWeb = com.minhtu.moneymanagement.data.OfflineMutationDbHelper.getInstance(this).countAll()
        val logCount = com.minhtu.moneymanagement.data.SyncLogDbHelper.getInstance(this).countLogs()
        tvPendingCount.text = when {
            pending > 0 || pendingWeb > 0 ->
                "Chờ đồng bộ: $pending notification · $pendingWeb thao tác web"
            else ->
                "Đã đồng bộ tất cả giao dịch (hàng đợi trống)"
        }
        offlineActionsRow.visibility = if (pending > 0) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.btnViewSyncLogs).text = "Xem nhật ký lỗi đồng bộ ($logCount)"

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

    private fun checkForUpdates() {
        btnCheckUpdate.isEnabled = false
        btnCheckUpdate.text = "Đang kiểm tra..."
        executor.execute {
            val result = AppUpdateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnCheckUpdate.isEnabled = true
                btnCheckUpdate.text = "Kiểm tra cập nhật"
                result.onSuccess { release ->
                    if (release == null) {
                        Toast.makeText(
                            this,
                            "Bạn đang dùng phiên bản mới nhất (v${BuildConfig.VERSION_NAME})",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        showUpdateAvailableDialog(release)
                    }
                }.onFailure { err ->
                    AlertDialog.Builder(this)
                        .setTitle("Không kiểm tra được cập nhật")
                        .setMessage(err.message ?: "Lỗi kết nối GitHub Releases")
                        .setPositiveButton("Mở trang tải") { _, _ ->
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdateChecker.RELEASES_PAGE_URL)))
                        }
                        .setNegativeButton("Đóng", null)
                        .show()
                }
            }
        }
    }

    private fun showUpdateAvailableDialog(release: AppReleaseInfo) {
        val sizeMb = if (release.sizeBytes > 0) {
            String.format("%.1f MB", release.sizeBytes / (1024.0 * 1024.0))
        } else {
            "Không rõ dung lượng"
        }
        val notes = release.releaseNotes.ifBlank { "Cập nhật tính năng và sửa lỗi mới." }
        val message = "Phiên bản mới: v${release.versionName} ($sizeMb)\n" +
            "Hiện tại: v${BuildConfig.VERSION_NAME}\n\n$notes"

        AlertDialog.Builder(this)
            .setTitle("Có bản cập nhật mới!")
            .setMessage(message)
            .setPositiveButton("Tải về & Cài đặt") { _, _ ->
                startApkDownload(release)
            }
            .setNeutralButton("Mở GitHub") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
            }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun startApkDownload(release: AppReleaseInfo) {
        val statusView = TextView(this).apply {
            setPadding(48, 32, 48, 16)
            text = "Đang tải ${release.assetName}... 0%"
            textSize = 14f
        }
        val progressDialog = AlertDialog.Builder(this)
            .setTitle("Đang tải bản cập nhật")
            .setView(statusView)
            .setCancelable(false)
            .show()

        executor.execute {
            val downloadResult = AppUpdateChecker.downloadApk(
                context = this,
                downloadUrl = release.downloadUrl,
                fileName = release.assetName
            ) { pct ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        statusView.text = "Đang tải ${release.assetName}... $pct%"
                    }
                }
            }

            runOnUiThread {
                progressDialog.dismiss()
                if (isFinishing || isDestroyed) return@runOnUiThread
                downloadResult.onSuccess { apkFile ->
                    val started = AppUpdateChecker.installApk(this, apkFile)
                    if (!started) {
                        pendingApkInstall = apkFile
                        Toast.makeText(
                            this,
                            "Vui lòng bật quyền cài đặt ứng dụng không xác định rồi quay lại",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.onFailure { err ->
                    Toast.makeText(
                        this,
                        err.message ?: "Tải APK thất bại",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
