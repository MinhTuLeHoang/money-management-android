package com.minhtu.moneymanagement.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.data.OfflineMutationDbHelper
import com.minhtu.moneymanagement.data.SyncLogDbHelper
import com.minhtu.moneymanagement.data.SyncLogEntry
import com.minhtu.moneymanagement.worker.OfflineMutationSender
import com.minhtu.moneymanagement.worker.SyncTransactionsWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class SyncLogsActivity : AppCompatActivity() {

    private lateinit var tvLogsSummary: TextView
    private lateinit var tvLogsEmpty: TextView
    private lateinit var scrollLogs: ScrollView
    private lateinit var logsContainer: LinearLayout
    private lateinit var btnRetryAllLogs: Button
    private lateinit var btnCopyAllLogs: Button
    private lateinit var btnClearAllLogs: Button

    private val executor = Executors.newSingleThreadExecutor()
    private var currentLogs: List<SyncLogEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sync_logs)

        tvLogsSummary = findViewById(R.id.tvLogsSummary)
        tvLogsEmpty = findViewById(R.id.tvLogsEmpty)
        scrollLogs = findViewById(R.id.scrollLogs)
        logsContainer = findViewById(R.id.logsContainer)
        btnRetryAllLogs = findViewById(R.id.btnRetryAllLogs)
        btnCopyAllLogs = findViewById(R.id.btnCopyAllLogs)
        btnClearAllLogs = findViewById(R.id.btnClearAllLogs)

        findViewById<ImageButton>(R.id.btnLogsBack).setOnClickListener { finish() }

        btnCopyAllLogs.setOnClickListener {
            if (currentLogs.isEmpty()) {
                Toast.makeText(this, "Không có log để copy", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val joined = currentLogs.joinToString("\n\n---\n\n") { it.toFormattedText() }
            copyToClipboard("sync_logs_all", joined)
            Toast.makeText(this, "Đã copy ${currentLogs.size} log", Toast.LENGTH_SHORT).show()
        }

        btnClearAllLogs.setOnClickListener {
            if (currentLogs.isEmpty()) {
                Toast.makeText(this, "Không có log để xoá", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("Xoá toàn bộ log?")
                .setMessage("Thao tác này sẽ xoá hết ${currentLogs.size} log lỗi đồng bộ trên thiết bị.")
                .setPositiveButton("Xoá tất cả") { _, _ ->
                    SyncLogDbHelper.getInstance(this).clearAll()
                    renderLogs()
                    Toast.makeText(this, "Đã xoá toàn bộ log", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Huỷ", null)
                .show()
        }

        btnRetryAllLogs.setOnClickListener {
            retryAll()
        }

        applyActiveTheme()
    }

    override fun onResume() {
        super.onResume()
        applyActiveTheme()
        renderLogs()
    }

    private fun applyActiveTheme() {
        val palette = NativeThemePalette.current(this)
        palette.applySystemBars(this, palette.surface)

        val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as? ViewGroup ?: return
        root.setBackgroundColor(palette.canvas)
        if (root.childCount >= 3) {
            root.getChildAt(0).setBackgroundColor(palette.surface)
            root.getChildAt(1).setBackgroundColor(palette.surface)
            root.getChildAt(2).setBackgroundColor(palette.lineSubtle)
        }
        findViewById<ImageButton>(R.id.btnLogsBack).setColorFilter(palette.inkPrimary)
        tvLogsSummary.setTextColor(palette.inkSecondary)
        tvLogsEmpty.setTextColor(palette.inkMuted)
        palette.styleTonalButton(btnRetryAllLogs)
        palette.styleOutlinedButton(btnCopyAllLogs, destructive = false)
        palette.styleOutlinedButton(btnClearAllLogs, destructive = true)
    }

    private fun renderLogs() {
        val palette = NativeThemePalette.current(this)
        val logDb = SyncLogDbHelper.getInstance(this)
        val mutationDb = OfflineMutationDbHelper.getInstance(this)
        val logs = logDb.listLogs(limit = 200)
        currentLogs = logs

        val pendingWeb = mutationDb.countAll()
        tvLogsSummary.text = "${logs.size} log lỗi · $pendingWeb yêu cầu web đang chờ"

        if (logs.isEmpty()) {
            tvLogsEmpty.visibility = View.VISIBLE
            scrollLogs.visibility = View.GONE
            return
        }

        tvLogsEmpty.visibility = View.GONE
        scrollLogs.visibility = View.VISIBLE
        logsContainer.removeAllViews()

        val inflater = LayoutInflater.from(this)
        val timeFmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())

        for (entry in logs) {
            val view = inflater.inflate(R.layout.item_sync_log, logsContainer, false)
            view.background = palette.cardDrawable(this, 14f)
            palette.styleOutlinedButton(view.findViewById(R.id.btnLogCopy), destructive = false)
            palette.styleTonalButton(view.findViewById(R.id.btnLogRetry))
            view.findViewById<TextView>(R.id.tvLogSource).text = entry.source
            view.findViewById<TextView>(R.id.tvLogStatus).text =
                entry.httpStatus?.let { "HTTP $it" } ?: "NETWORK"
            view.findViewById<TextView>(R.id.tvLogTime).text = timeFmt.format(Date(entry.createdAtMs))
            view.findViewById<TextView>(R.id.tvLogEndpoint).text = "${entry.method} ${entry.endpoint}"
            view.findViewById<TextView>(R.id.tvLogError).text = entry.errorMessage

            val tvPayload = view.findViewById<TextView>(R.id.tvLogPayload)
            val detailText = buildString {
                if (!entry.requestBody.isNullOrBlank()) appendLine("REQ: ${entry.requestBody}")
                if (!entry.responseBody.isNullOrBlank()) append("RES: ${entry.responseBody}")
            }.trim()
            if (detailText.isNotBlank()) {
                tvPayload.visibility = View.VISIBLE
                tvPayload.text = detailText.take(600)
            }

            view.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("${entry.method} ${entry.endpoint}")
                    .setMessage(entry.toFormattedText())
                    .setPositiveButton("Copy") { _, _ ->
                        copyToClipboard("sync_log_${entry.id}", entry.toFormattedText())
                        Toast.makeText(this, "Đã copy log", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Đóng", null)
                    .show()
            }

            view.findViewById<Button>(R.id.btnLogCopy).setOnClickListener {
                copyToClipboard("sync_log_${entry.id}", entry.toFormattedText())
                Toast.makeText(this, "Đã copy log", Toast.LENGTH_SHORT).show()
            }

            val btnRetry = view.findViewById<Button>(R.id.btnLogRetry)
            val canRetryWeb = entry.source == SyncLogDbHelper.SOURCE_WEB_MUTATION &&
                entry.queueItemId != null &&
                mutationDb.getById(entry.queueItemId) != null
            val canRetryIngest = entry.source == SyncLogDbHelper.SOURCE_NOTI_INGEST
            if (canRetryWeb || canRetryIngest) {
                btnRetry.visibility = View.VISIBLE
                btnRetry.setOnClickListener {
                    if (canRetryWeb && entry.queueItemId != null) {
                        retrySingleWebMutation(entry.queueItemId)
                    } else if (canRetryIngest) {
                        retryIngestQueue()
                    }
                }
            }

            logsContainer.addView(view)
        }
    }

    private fun retrySingleWebMutation(mutationId: Long) {
        val item = OfflineMutationDbHelper.getInstance(this).getById(mutationId)
        if (item == null) {
            Toast.makeText(this, "Yêu cầu này đã được gửi hoặc bị xoá khỏi hàng đợi.", Toast.LENGTH_SHORT).show()
            renderLogs()
            return
        }
        Toast.makeText(this, "Đang gửi lại...", Toast.LENGTH_SHORT).show()
        executor.execute {
            val res = OfflineMutationSender.sendApprovedBlocking(this, listOf(item))
            runOnUiThread {
                renderLogs()
                val msg = when {
                    res.authError -> "Cookie chưa hợp lệ. Vui lòng mở Dashboard để xác thực lại."
                    res.succeededCount > 0 -> "Gửi lại thành công!"
                    else -> "Gửi lại thất bại. Đã ghi thêm log mới."
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun retryIngestQueue() {
        Toast.makeText(this, "Đang đồng bộ lại notification queue...", Toast.LENGTH_SHORT).show()
        executor.execute {
            val summary = SyncTransactionsWorker.syncPendingBlocking(this, resetRetries = true)
            runOnUiThread {
                renderLogs()
                val msg = when {
                    summary.authError -> "Phiên thiết bị hết hạn (${summary.lastErrorStatus})"
                    summary.hasTransientFailure -> "Còn ${summary.remainingCount} giao dịch lỗi (${summary.lastErrorStatus})"
                    summary.syncedCount > 0 -> "Đã đồng bộ ${summary.syncedCount} giao dịch"
                    else -> "Hàng đợi notification trống"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun retryAll() {
        btnRetryAllLogs.isEnabled = false
        btnRetryAllLogs.text = "Đang retry..."
        executor.execute {
            val ingestSummary = SyncTransactionsWorker.syncPendingBlocking(this, resetRetries = true)
            val mutationDb = OfflineMutationDbHelper.getInstance(this)
            mutationDb.resetAllFailedToPending()
            val pendingWeb = mutationDb.listPendingApproval()
            val webRes = if (pendingWeb.isNotEmpty()) {
                OfflineMutationSender.sendApprovedBlocking(this, pendingWeb)
            } else {
                OfflineMutationSender.SendBatchResult()
            }
            runOnUiThread {
                btnRetryAllLogs.isEnabled = true
                btnRetryAllLogs.text = "Retry tất cả"
                renderLogs()
                val msg = "Ingest: +${ingestSummary.syncedCount} (còn ${ingestSummary.remainingCount}) · " +
                    "Web: +${webRes.succeededCount}, lỗi ${webRes.failedCount}"
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
