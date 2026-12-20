package com.minhtu.moneymanagement.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.widget.BudgetWidgetProvider
import com.minhtu.moneymanagement.widget.WidgetStyle
import com.minhtu.moneymanagement.widget.WidgetStylePrefs
import com.minhtu.moneymanagement.widget.ZaloPayQrWidgetProvider

class WidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var selectedTheme = WidgetStylePrefs.THEME_SYSTEM
    private var selectedOpacity = 95

    private lateinit var ivPreviewBg: ImageView
    private lateinit var tvPreviewTitle: TextView
    private lateinit var tvPreviewSub: TextView
    private lateinit var tvOpacityValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        setContentView(R.layout.activity_widget_config)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        ivPreviewBg = findViewById(R.id.ivPreviewBg)
        tvPreviewTitle = findViewById(R.id.tvPreviewTitle)
        tvPreviewSub = findViewById(R.id.tvPreviewSub)
        tvOpacityValue = findViewById(R.id.tvOpacityValue)

        val current = WidgetStylePrefs.load(this, appWidgetId)
        selectedTheme = current.themeMode
        selectedOpacity = current.opacityPct

        val rgTheme = findViewById<RadioGroup>(R.id.rgThemeMode)
        when (selectedTheme) {
            WidgetStylePrefs.THEME_LIGHT -> rgTheme.check(R.id.rbThemeLight)
            WidgetStylePrefs.THEME_DARK -> rgTheme.check(R.id.rbThemeDark)
            else -> rgTheme.check(R.id.rbThemeSystem)
        }

        rgTheme.setOnCheckedChangeListener { _, checkedId ->
            selectedTheme = when (checkedId) {
                R.id.rbThemeLight -> WidgetStylePrefs.THEME_LIGHT
                R.id.rbThemeDark -> WidgetStylePrefs.THEME_DARK
                else -> WidgetStylePrefs.THEME_SYSTEM
            }
            renderPreview()
        }

        val seekOpacity = findViewById<SeekBar>(R.id.seekOpacity)
        seekOpacity.progress = selectedOpacity
        seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedOpacity = progress
                renderPreview()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        findViewById<Button>(R.id.btnCancelConfig).setOnClickListener {
            finish()
        }

        findViewById<Button>(R.id.btnSaveConfig).setOnClickListener {
            WidgetStylePrefs.save(this, appWidgetId, selectedTheme, selectedOpacity)
            BudgetWidgetProvider.updateAllWidgets(this)
            ZaloPayQrWidgetProvider.updateAllWidgets(this)

            val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            setResult(RESULT_OK, resultValue)
            finish()
        }

        renderPreview()
    }

    private fun renderPreview() {
        tvOpacityValue.text = "$selectedOpacity%"
        val colors = WidgetStylePrefs.resolveColors(
            this,
            WidgetStyle(themeMode = selectedTheme, opacityPct = selectedOpacity)
        )
        ivPreviewBg.setColorFilter(colors.bgColor)
        ivPreviewBg.imageAlpha = colors.bgAlpha
        tvPreviewTitle.setTextColor(colors.primaryTextColor)
        tvPreviewSub.setTextColor(colors.secondaryTextColor)
    }
}
