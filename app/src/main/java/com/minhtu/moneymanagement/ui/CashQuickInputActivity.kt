package com.minhtu.moneymanagement.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.data.PendingTxDbHelper
import com.minhtu.moneymanagement.worker.SyncTransactionsWorker
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Compact floating dialog Activity launched from the 2x1 widget's Cash button.
 * Records a manual CASH expense (auto OUT) with amount, description (or voice STT),
 * and best-effort GPS coordinates via the existing offline-first ingest queue.
 */
class CashQuickInputActivity : AppCompatActivity() {

    private lateinit var etAmount: EditText
    private lateinit var etDescription: EditText
    private lateinit var tvAmountError: TextView
    private lateinit var btnMic: ImageButton
    private lateinit var btnSubmit: Button
    private lateinit var btnClose: ImageButton
    private lateinit var pbSaving: ProgressBar

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var isFormattingAmount = false
    private var isSaving = false

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val spoken = matches?.firstOrNull()?.trim().orEmpty()
        if (spoken.isEmpty()) return@registerForActivityResult
        applyVoiceInput(spoken)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        setContentView(R.layout.activity_cash_quick_input)

        etAmount = findViewById(R.id.etCashAmount)
        etDescription = findViewById(R.id.etCashDescription)
        tvAmountError = findViewById(R.id.tvAmountError)
        btnMic = findViewById(R.id.btnCashMic)
        btnSubmit = findViewById(R.id.btnCashSubmit)
        btnClose = findViewById(R.id.btnCloseCash)
        pbSaving = findViewById(R.id.pbCashSaving)

        findViewById<View>(R.id.cash_dialog_backdrop).setOnClickListener {
            if (!isSaving) finish()
        }
        btnClose.setOnClickListener {
            if (!isSaving) finish()
        }

        setupAmountFormatter()
        setupKeyboardSubmit()

        btnMic.setOnClickListener { launchVoiceInput() }
        btnSubmit.setOnClickListener { submitCashExpense() }

        etAmount.requestFocus()
    }

    private fun setupAmountFormatter() {
        etAmount.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                if (isFormattingAmount) return
                tvAmountError.visibility = View.GONE

                val raw = s?.toString().orEmpty()
                val digits = raw.filter { it.isDigit() }.trimStart('0')
                val formatted = if (digits.isEmpty()) "" else formatWithDots(digits)
                if (formatted == raw) return

                isFormattingAmount = true
                etAmount.setText(formatted)
                etAmount.setSelection(formatted.length)
                isFormattingAmount = false
            }
        })
    }

    private fun setupKeyboardSubmit() {
        etDescription.setOnEditorActionListener { _, actionId, event ->
            val isSubmitAction = actionId == EditorInfo.IME_ACTION_SEND ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)

            if (isSubmitAction) {
                submitCashExpense()
                true
            } else {
                false
            }
        }
    }

    private fun launchVoiceInput() {
        if (isSaving) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.cash_quick_voice_prompt))
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "Thiết bị chưa hỗ trợ nhận diện giọng nói",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun applyVoiceInput(spoken: String) {
        val currentAmount = parseAmountDigits(etAmount.text?.toString().orEmpty())
        if (currentAmount == null) {
            val extracted = extractAmountFromSpeech(spoken)
            if (extracted != null) {
                setAmountValue(extracted.amount)
                val cleanDesc = extracted.remainingText
                if (cleanDesc.isNotBlank()) {
                    etDescription.setText(cleanDesc)
                    etDescription.setSelection(cleanDesc.length)
                }
                etDescription.requestFocus()
                return
            }
        }

        etDescription.setText(spoken)
        etDescription.setSelection(spoken.length)
        etDescription.requestFocus()
    }

    private fun setAmountValue(amount: Long) {
        val formatted = formatWithDots(amount.toString())
        isFormattingAmount = true
        etAmount.setText(formatted)
        etAmount.setSelection(formatted.length)
        isFormattingAmount = false
        tvAmountError.visibility = View.GONE
    }

    private fun submitCashExpense() {
        if (isSaving) return

        val amount = parseAmountDigits(etAmount.text?.toString().orEmpty())
        if (amount == null || amount <= 0L) {
            tvAmountError.text = "Vui lòng nhập số tiền hợp lệ"
            tvAmountError.visibility = View.VISIBLE
            etAmount.requestFocus()
            return
        }

        val rawDescription = etDescription.text?.toString().orEmpty()
        val cleanDescription = sanitizeDescription(rawDescription)
            .ifBlank { DEFAULT_DESCRIPTION }

        setSavingState(true)
        val appContext = applicationContext
        val occurredAtMs = System.currentTimeMillis()

        ioExecutor.execute {
            val location = fetchBestEffortLocation(appContext)
            val body = "-${amount}đ\nBiến động tiền mặt\nNội dung: $cleanDescription"

            PendingTxDbHelper.getInstance(appContext).enqueue(
                packageName = CASH_PACKAGE_NAME,
                sourceCode = "CASH",
                title = "Tiền mặt",
                body = body,
                latitude = location?.latitude,
                longitude = location?.longitude,
                occurredAtMs = occurredAtMs
            )
            SyncTransactionsWorker.enqueue(appContext)

            runOnUiThread {
                val formatted = formatWithDots(amount.toString())
                val gpsSuffix = if (location != null) " • kèm GPS" else ""
                Toast.makeText(
                    appContext,
                    "Đã lưu chi ${formatted}đ$gpsSuffix",
                    Toast.LENGTH_SHORT
                ).show()
                if (!isFinishing && !isDestroyed) {
                    finish()
                }
            }
        }
    }

    private fun setSavingState(saving: Boolean) {
        isSaving = saving
        btnSubmit.isEnabled = !saving
        btnMic.isEnabled = !saving
        etAmount.isEnabled = !saving
        etDescription.isEnabled = !saving
        pbSaving.visibility = if (saving) View.VISIBLE else View.GONE
    }

    private fun fetchBestEffortLocation(context: android.content.Context): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return null

        val client = LocationServices.getFusedLocationProviderClient(context)
        val priority = if (hasFine) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_LOW_POWER
        }

        val current = try {
            val cts = CancellationTokenSource()
            val task = client.getCurrentLocation(priority, cts.token)
            try {
                Tasks.await(task, 2500, TimeUnit.MILLISECONDS)
            } finally {
                cts.cancel()
            }
        } catch (_: Exception) {
            null
        }
        if (current != null) return current

        val last = try {
            Tasks.await(client.lastLocation, 1000, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            null
        }
        if (last != null) return last

        return try {
            val lm = context.getSystemService(LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = if (hasFine) {
                listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER
                )
            } else {
                listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            }
            providers
                .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private data class VoiceAmountResult(val amount: Long, val remainingText: String)

    companion object {
        private const val CASH_PACKAGE_NAME = "com.minhtu.moneymanagement.cash"
        private const val DEFAULT_DESCRIPTION = "Chi tiền mặt"

        private val MILLION_REGEX = Regex(
            """(\d+(?:[.,]\d+)?)\s*(?:triệu|trieu|củ|cu)\b""",
            RegexOption.IGNORE_CASE
        )
        private val THOUSAND_REGEX = Regex(
            """(\d+(?:[.,]\d+)?)\s*(?:k|nghìn|nghin|ngàn|ngan)\b""",
            RegexOption.IGNORE_CASE
        )
        private val PLAIN_AMOUNT_REGEX = Regex(
            """(\d{1,3}(?:[.,]\d{3})+|\d{4,})\s*(?:đồng|dong|vnđ|vnd|đ)?\b""",
            RegexOption.IGNORE_CASE
        )

        private fun parseAmountDigits(input: String): Long? {
            val digits = input.filter { it.isDigit() }
            if (digits.isEmpty()) return null
            return digits.toLongOrNull()
        }

        private fun formatWithDots(digits: String): String {
            val sb = StringBuilder(digits.length + digits.length / 3)
            var count = 0
            for (i in digits.length - 1 downTo 0) {
                if (count > 0 && count % 3 == 0) {
                    sb.append('.')
                }
                sb.append(digits[i])
                count++
            }
            return sb.reverse().toString()
        }

        private fun sanitizeDescription(raw: String): String {
            return raw
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace('|', '/')
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun extractAmountFromSpeech(spoken: String): VoiceAmountResult? {
            MILLION_REGEX.find(spoken)?.let { match ->
                val value = match.groupValues[1].replace(',', '.').toDoubleOrNull()
                if (value != null && value > 0) {
                    val amount = Math.round(value * 1_000_000.0)
                    return VoiceAmountResult(amount, cleanupRemainingSpeech(spoken, match.range))
                }
            }
            THOUSAND_REGEX.find(spoken)?.let { match ->
                val value = match.groupValues[1].replace(',', '.').toDoubleOrNull()
                if (value != null && value > 0) {
                    val amount = Math.round(value * 1_000.0)
                    return VoiceAmountResult(amount, cleanupRemainingSpeech(spoken, match.range))
                }
            }
            PLAIN_AMOUNT_REGEX.find(spoken)?.let { match ->
                val amount = match.groupValues[1].filter { it.isDigit() }.toLongOrNull()
                if (amount != null && amount > 0) {
                    return VoiceAmountResult(amount, cleanupRemainingSpeech(spoken, match.range))
                }
            }
            return null
        }

        private fun cleanupRemainingSpeech(spoken: String, matchRange: IntRange): String {
            val removed = spoken.removeRange(matchRange)
            return removed
                .replace(Regex("\\s+"), " ")
                .trim(' ', ',', '-', '.', ':')
        }
    }
}
