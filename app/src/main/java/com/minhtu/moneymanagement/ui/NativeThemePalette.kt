package com.minhtu.moneymanagement.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.Button
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton

/**
 * Native Android color palette synced with the active web theme stored in [AppIconManager].
 * Exact RGB values mirror `money-management-web/src/app/globals.css`.
 */
data class NativeThemePalette(
    val id: String,
    val canvas: Int,
    val surface: Int,
    val subtle: Int,
    val lineSubtle: Int,
    val line: Int,
    val lineStrong: Int,
    val inkPrimary: Int,
    val inkSecondary: Int,
    val inkMuted: Int,
    val primary50: Int,
    val primary100: Int,
    val primary200: Int,
    val primary500: Int,
    val primary600: Int,
    val primary700: Int
) {
    fun cardDrawable(context: Context, radiusDp: Float = 16f): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(surface)
            setStroke((1f * density).toInt().coerceAtLeast(1), line)
        }
    }

    fun roundedBoxDrawable(context: Context, fillColor: Int, radiusDp: Float = 24f): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(fillColor)
        }
    }

    fun applySystemBars(activity: Activity, barColor: Int = canvas) {
        val window = activity.window
        val isLight = ColorUtils.calculateLuminance(barColor) > 0.5
        window.statusBarColor = barColor
        window.navigationBarColor = barColor
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.isAppearanceLightStatusBars = isLight
        insets.isAppearanceLightNavigationBars = isLight
    }

    fun stylePrimaryButton(button: Button) {
        button.backgroundTintList = ColorStateList.valueOf(primary600)
        button.setTextColor(Color.WHITE)
    }

    fun styleTonalButton(button: Button) {
        button.backgroundTintList = ColorStateList.valueOf(primary100)
        button.setTextColor(primary700)
    }

    fun styleOutlinedButton(button: Button, destructive: Boolean = false) {
        if (button is MaterialButton) {
            button.strokeColor = ColorStateList.valueOf(if (destructive) 0xFFFCA5A5.toInt() else lineStrong)
            button.rippleColor = ColorStateList.valueOf(if (destructive) 0x22DC2626 else ColorUtils.setAlphaComponent(primary500, 32))
        }
        button.setTextColor(if (destructive) 0xFFDC2626.toInt() else inkPrimary)
    }

    fun styleTextButton(button: Button) {
        button.setTextColor(primary700)
    }

    companion object {
        private val LAVENDER_MIST = NativeThemePalette(
            id = "lavender-mist",
            canvas = Color.rgb(246, 245, 250),
            surface = Color.rgb(255, 255, 255),
            subtle = Color.rgb(239, 237, 247),
            lineSubtle = Color.rgb(236, 233, 245),
            line = Color.rgb(222, 216, 236),
            lineStrong = Color.rgb(203, 194, 223),
            inkPrimary = Color.rgb(43, 40, 58),
            inkSecondary = Color.rgb(93, 88, 115),
            inkMuted = Color.rgb(142, 137, 164),
            primary50 = Color.rgb(238, 240, 255),
            primary100 = Color.rgb(223, 227, 255),
            primary200 = Color.rgb(196, 204, 255),
            primary500 = Color.rgb(115, 130, 238),
            primary600 = Color.rgb(93, 108, 224),
            primary700 = Color.rgb(74, 88, 200)
        )

        private val BLUSH_PETAL = NativeThemePalette(
            id = "blush-petal",
            canvas = Color.rgb(253, 246, 248),
            surface = Color.rgb(255, 255, 255),
            subtle = Color.rgb(248, 235, 240),
            lineSubtle = Color.rgb(244, 225, 232),
            line = Color.rgb(235, 208, 218),
            lineStrong = Color.rgb(220, 181, 196),
            inkPrimary = Color.rgb(59, 40, 50),
            inkSecondary = Color.rgb(110, 83, 96),
            inkMuted = Color.rgb(159, 132, 144),
            primary50 = Color.rgb(253, 240, 244),
            primary100 = Color.rgb(250, 220, 230),
            primary200 = Color.rgb(244, 189, 208),
            primary500 = Color.rgb(226, 124, 158),
            primary600 = Color.rgb(207, 98, 135),
            primary700 = Color.rgb(178, 75, 110)
        )

        private val WARM_MOCHA = NativeThemePalette(
            id = "warm-mocha",
            canvas = Color.rgb(248, 244, 240),
            surface = Color.rgb(255, 253, 250),
            subtle = Color.rgb(239, 232, 224),
            lineSubtle = Color.rgb(234, 225, 215),
            line = Color.rgb(221, 209, 196),
            lineStrong = Color.rgb(201, 185, 168),
            inkPrimary = Color.rgb(51, 41, 34),
            inkSecondary = Color.rgb(102, 86, 74),
            inkMuted = Color.rgb(152, 135, 122),
            primary50 = Color.rgb(246, 239, 234),
            primary100 = Color.rgb(235, 221, 211),
            primary200 = Color.rgb(216, 192, 174),
            primary500 = Color.rgb(168, 124, 94),
            primary600 = Color.rgb(143, 100, 72),
            primary700 = Color.rgb(116, 79, 55)
        )

        private val EDITORIAL_SLATE = NativeThemePalette(
            id = "editorial-slate",
            canvas = Color.rgb(247, 248, 250),
            surface = Color.rgb(255, 255, 255),
            subtle = Color.rgb(239, 242, 246),
            lineSubtle = Color.rgb(234, 239, 245),
            line = Color.rgb(216, 224, 234),
            lineStrong = Color.rgb(194, 204, 217),
            inkPrimary = Color.rgb(30, 36, 48),
            inkSecondary = Color.rgb(82, 92, 110),
            inkMuted = Color.rgb(133, 144, 163),
            primary50 = Color.rgb(238, 242, 248),
            primary100 = Color.rgb(220, 229, 242),
            primary200 = Color.rgb(188, 204, 227),
            primary500 = Color.rgb(91, 115, 153),
            primary600 = Color.rgb(72, 94, 130),
            primary700 = Color.rgb(55, 74, 105)
        )

        fun forTheme(themeId: String?): NativeThemePalette {
            return when (themeId?.trim()?.lowercase()) {
                "blush-petal" -> BLUSH_PETAL
                "warm-mocha" -> WARM_MOCHA
                "editorial-slate" -> EDITORIAL_SLATE
                else -> LAVENDER_MIST
            }
        }

        fun current(context: Context): NativeThemePalette {
            return forTheme(AppIconManager.getActiveTheme(context))
        }
    }
}
