package com.minhtu.moneymanagement.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.ui.CashQuickInputActivity
import com.minhtu.moneymanagement.ui.ZaloPayQrLauncherActivity

class ZaloPayQrWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        for (appWidgetId in appWidgetIds) {
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            appWidgetManager.updateAppWidget(
                appWidgetId,
                buildRemoteViews(context, appWidgetId, options)
            )
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            buildRemoteViews(context, appWidgetId, newOptions)
        )
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        for (id in appWidgetIds) {
            WidgetStylePrefs.delete(context, id)
        }
    }

    companion object {
        // Standard Android threshold: >= 110dp width corresponds to 2+ horizontal cells
        private const val WIDE_WIDGET_MIN_WIDTH_DP = 110

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ZaloPayQrWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                manager.updateAppWidget(id, buildRemoteViews(context, id, options))
            }
        }

        private fun buildRemoteViews(
            context: Context,
            appWidgetId: Int,
            options: Bundle?
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_zalopay_qr)
            val style = WidgetStylePrefs.load(context, appWidgetId)
            val colors = WidgetStylePrefs.resolveColors(context, style)

            views.setInt(R.id.iv_zalopay_bg, "setColorFilter", colors.bgColor)
            views.setInt(R.id.iv_zalopay_bg, "setImageAlpha", colors.bgAlpha)
            views.setTextColor(R.id.tv_zalopay_label, colors.primaryTextColor)
            views.setTextColor(R.id.tv_cash_label, colors.primaryTextColor)

            val dividerColor = if (colors.isDark) {
                Color.parseColor("#33CBD5E1")
            } else {
                Color.parseColor("#3364748B")
            }
            views.setInt(R.id.divider_widget_actions, "setBackgroundColor", dividerColor)

            val minWidthDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val isWide = minWidthDp >= WIDE_WIDGET_MIN_WIDTH_DP

            views.setViewVisibility(R.id.divider_widget_actions, if (isWide) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.btn_widget_cash, if (isWide) View.VISIBLE else View.GONE)
            views.setInt(
                R.id.btn_widget_qr,
                "setBackgroundResource",
                if (isWide) R.drawable.widget_btn_ripple_left else R.drawable.widget_btn_ripple_full
            )

            val qrLaunchIntent = Intent(context, ZaloPayQrLauncherActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val qrPendingIntent = PendingIntent.getActivity(
                context,
                2001,
                qrLaunchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_widget_qr, qrPendingIntent)

            val cashLaunchIntent = Intent(context, CashQuickInputActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val cashPendingIntent = PendingIntent.getActivity(
                context,
                2002,
                cashLaunchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_widget_cash, cashPendingIntent)

            return views
        }
    }
}
