package com.minhtu.moneymanagement.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.ui.ZaloPayQrLauncherActivity

class ZaloPayQrWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, appWidgetId))
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        for (id in appWidgetIds) {
            WidgetStylePrefs.delete(context, id)
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ZaloPayQrWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            for (id in ids) {
                manager.updateAppWidget(id, buildRemoteViews(context, id))
            }
        }

        private fun buildRemoteViews(context: Context, appWidgetId: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_zalopay_qr)
            val style = WidgetStylePrefs.load(context, appWidgetId)
            val colors = WidgetStylePrefs.resolveColors(context, style)

            views.setInt(R.id.iv_zalopay_bg, "setColorFilter", colors.bgColor)
            views.setInt(R.id.iv_zalopay_bg, "setImageAlpha", colors.bgAlpha)
            views.setTextColor(R.id.tv_zalopay_label, colors.primaryTextColor)

            val launchIntent = Intent(context, ZaloPayQrLauncherActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                2001,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_zalopay_root, pendingIntent)

            return views
        }
    }
}
