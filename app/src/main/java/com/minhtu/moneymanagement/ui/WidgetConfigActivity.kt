package com.minhtu.moneymanagement.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.widget.BudgetWidgetProvider
import com.minhtu.moneymanagement.widget.WidgetStyle
import com.minhtu.moneymanagement.widget.WidgetStylePrefs
import com.minhtu.moneymanagement.widget.ZaloPayQrWidgetProvider
import kotlin.math.roundToInt

class WidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var selectedTheme = WidgetStylePrefs.THEME_SYSTEM
    private var selectedOpacity = 90
    private var updatingSwitchProgrammatically = false

    private lateinit var palette: NativeThemePalette

    private lateinit var rootWidgetConfig: LinearLayout
    private lateinit var previewBackdrop: FrameLayout
    private lateinit var ivPreviewBg: ImageView
    private lateinit var tvPreviewTitle: TextView
    private lateinit var tvPreviewPace: TextView
    private lateinit var tvPreviewBarLabel1: TextView
    private lateinit var tvPreviewBarLabel2: TextView
    private lateinit var tvPreviewSub: TextView
    private lateinit var tvPreviewSub2: TextView
    private lateinit var vPreviewTrack1: View
    private lateinit var vPreviewTrack2: View

    private lateinit var ivRadioLight: ImageView
    private lateinit var ivRadioDark: ImageView
    private lateinit var tvThemeLightLabel: TextView
    private lateinit var tvThemeDarkLabel: TextView
    private lateinit var tvOpacityValue: TextView
    private lateinit var sliderOpacity: Slider
    private lateinit var switchMatchDark: MaterialSwitch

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

        rootWidgetConfig = findViewById(R.id.rootWidgetConfig)
        previewBackdrop = findViewById(R.id.previewBackdrop)
        ivPreviewBg = findViewById(R.id.ivPreviewBg)
        tvPreviewTitle = findViewById(R.id.tvPreviewTitle)
        tvPreviewPace = findViewById(R.id.tvPreviewPace)
        tvPreviewBarLabel1 = findViewById(R.id.tvPreviewBarLabel1)
        tvPreviewBarLabel2 = findViewById(R.id.tvPreviewBarLabel2)
        tvPreviewSub = findViewById(R.id.tvPreviewSub)
        tvPreviewSub2 = findViewById(R.id.tvPreviewSub2)
        vPreviewTrack1 = findViewById(R.id.vPreviewTrack1)
        vPreviewTrack2 = findViewById(R.id.vPreviewTrack2)

        ivRadioLight = findViewById(R.id.ivRadioLight)
        ivRadioDark = findViewById(R.id.ivRadioDark)
        tvThemeLightLabel = findViewById(R.id.tvThemeLightLabel)
        tvThemeDarkLabel = findViewById(R.id.tvThemeDarkLabel)
        tvOpacityValue = findViewById(R.id.tvOpacityValue)
        sliderOpacity = findViewById(R.id.sliderOpacity)
        switchMatchDark = findViewById(R.id.switchMatchDark)

        val current = WidgetStylePrefs.load(this, appWidgetId)
        selectedTheme = current.themeMode
        selectedOpacity = ((current.opacityPct + 5) / 10 * 10).coerceIn(0, 100)

        sliderOpacity.value = selectedOpacity.toFloat()
        sliderOpacity.addOnChangeListener { _, value, _ ->
            selectedOpacity = value.roundToInt().coerceIn(0, 100)
            renderPreview()
        }

        findViewById<View>(R.id.rowThemeLight).setOnClickListener {
            selectedTheme = WidgetStylePrefs.THEME_LIGHT
            syncSelectionControls()
            renderPreview()
        }

        findViewById<View>(R.id.rowThemeDark).setOnClickListener {
            selectedTheme = WidgetStylePrefs.THEME_DARK
            syncSelectionControls()
            renderPreview()
        }

        findViewById<View>(R.id.rowMatchDark).setOnClickListener {
            switchMatchDark.isChecked = !switchMatchDark.isChecked
        }

        switchMatchDark.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitchProgrammatically) return@setOnCheckedChangeListener
            selectedTheme = if (isChecked) {
                WidgetStylePrefs.THEME_SYSTEM
            } else {
                WidgetStylePrefs.THEME_LIGHT
            }
            syncSelectionControls()
            renderPreview()
        }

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

        applyTheme()
        syncSelectionControls()
        renderPreview()
    }

    override fun onResume() {
        super.onResume()
        applyTheme()
        syncSelectionControls()
        renderPreview()
    }

    private fun applyTheme() {
        palette = NativeThemePalette.current(this)
        palette.applySystemBars(this, palette.canvas)

        rootWidgetConfig.setBackgroundColor(palette.canvas)
        findViewById<TextView>(R.id.tvConfigTitle).setTextColor(palette.primary700)
        findViewById<TextView>(R.id.tvWidgetInfoTitle).setTextColor(palette.primary700)
        findViewById<TextView>(R.id.tvWidgetInfoSub).setTextColor(palette.inkSecondary)
        findViewById<TextView>(R.id.tvSectionBg).setTextColor(palette.primary700)
        tvOpacityValue.setTextColor(palette.primary700)
        findViewById<TextView>(R.id.tvMatchDarkLabel).setTextColor(palette.inkPrimary)

        findViewById<View>(R.id.dividerLight).setBackgroundColor(palette.lineSubtle)
        findViewById<View>(R.id.dividerDark).setBackgroundColor(palette.lineSubtle)

        // Atmospheric rounded backdrop matching the reference image
        val density = resources.displayMetrics.density
        previewBackdrop.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                ColorUtils.blendARGB(palette.primary600, 0xFF312E81.toInt(), 0.45f),
                palette.primary500,
                palette.primary200
            )
        ).apply {
            cornerRadius = 28f * density
        }

        // Style dotted pill slider matching reference
        sliderOpacity.trackActiveTintList = ColorStateList.valueOf(palette.primary100)
        sliderOpacity.trackInactiveTintList = ColorStateList.valueOf(palette.subtle)
        sliderOpacity.tickActiveTintList = ColorStateList.valueOf(palette.primary200)
        sliderOpacity.tickInactiveTintList = ColorStateList.valueOf(palette.primary200)
        sliderOpacity.thumbTintList = ColorStateList.valueOf(palette.surface)
        sliderOpacity.thumbStrokeColor = ColorStateList.valueOf(palette.primary500)
        sliderOpacity.thumbStrokeWidth = 2.5f * density
        sliderOpacity.haloTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(palette.primary500, 40))

        // Style dark mode switch
        val switchStates = arrayOf(
            intArrayOf(android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_checked)
        )
        switchMatchDark.trackTintList = ColorStateList(
            switchStates,
            intArrayOf(palette.primary200, palette.subtle)
        )
        switchMatchDark.thumbTintList = ColorStateList(
            switchStates,
            intArrayOf(palette.surface, palette.surface)
        )
        switchMatchDark.trackDecorationTintList = ColorStateList(
            switchStates,
            intArrayOf(palette.primary200, palette.lineStrong)
        )

        // Bottom flat text actions
        palette.styleTextButton(findViewById(R.id.btnCancelConfig))
        palette.styleTextButton(findViewById(R.id.btnSaveConfig))
    }

    private fun makeRadioDrawable(isSelected: Boolean, fillLight: Boolean): GradientDrawable {
        val density = resources.displayMetrics.density
        val sizePx = (22f * density).roundToInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(sizePx, sizePx)
            if (isSelected) {
                setColor(if (fillLight) Color.WHITE else palette.primary200)
                setStroke((2.5f * density).roundToInt().coerceAtLeast(2), palette.primary500)
            } else {
                setColor(Color.TRANSPARENT)
                setStroke((1.5f * density).roundToInt().coerceAtLeast(1), palette.inkMuted)
            }
        }
    }

    private fun syncSelectionControls() {
        val isSystem = selectedTheme == WidgetStylePrefs.THEME_SYSTEM
        updatingSwitchProgrammatically = true
        switchMatchDark.isChecked = isSystem
        updatingSwitchProgrammatically = false

        val isLight = selectedTheme == WidgetStylePrefs.THEME_LIGHT
        val isDark = selectedTheme == WidgetStylePrefs.THEME_DARK

        ivRadioLight.setImageDrawable(makeRadioDrawable(isLight, fillLight = true))
        ivRadioDark.setImageDrawable(makeRadioDrawable(isDark, fillLight = false))

        val labelAlpha = if (isSystem) 0.5f else 1f
        tvThemeLightLabel.setTextColor(palette.inkPrimary)
        tvThemeDarkLabel.setTextColor(palette.inkPrimary)
        tvThemeLightLabel.alpha = labelAlpha
        tvThemeDarkLabel.alpha = labelAlpha
        ivRadioLight.alpha = labelAlpha
        ivRadioDark.alpha = labelAlpha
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
        tvPreviewPace.setTextColor(colors.secondaryTextColor)
        tvPreviewBarLabel1.setTextColor(colors.primaryTextColor)
        tvPreviewBarLabel2.setTextColor(colors.primaryTextColor)
        tvPreviewSub.setTextColor(colors.secondaryTextColor)
        tvPreviewSub2.setTextColor(colors.secondaryTextColor)

        val density = resources.displayMetrics.density
        vPreviewTrack1.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 99f * density
            setColor(palette.primary500)
        }
        vPreviewTrack2.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 99f * density
            setColor(if (colors.isDark) 0xFF475569.toInt() else palette.primary200)
        }
    }
}
