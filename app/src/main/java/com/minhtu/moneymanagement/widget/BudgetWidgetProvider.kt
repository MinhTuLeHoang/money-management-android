package com.minhtu.moneymanagement.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.minhtu.moneymanagement.R
import com.minhtu.moneymanagement.ui.MainActivity

class BudgetWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        BudgetWidgetWorker.enqueuePeriodic(context)
        BudgetWidgetWorker.enqueueImmediate(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context))
        }
        BudgetWidgetWorker.enqueuePeriodic(context)
        BudgetWidgetWorker.enqueueImmediate(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            BudgetWidgetWorker.enqueueImmediate(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.minhtu.moneymanagement.ACTION_REFRESH_BUDGET_WIDGET"
        private const val MAX_CATEGORY_ROWS = 4

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, BudgetWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context)
            for (id in ids) {
                manager.updateAppWidget(id, views)
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_budget)

            // Tapping anywhere on the widget opens MainActivity (which enforces BiometricPrompt)
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                1001,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

            val refreshIntent = Intent(context, BudgetWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                1002,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_widget_refresh, refreshPendingIntent)

            val data = BudgetWidgetPrefs.load(context)
            if (data == null || data.items.isEmpty()) {
                views.setTextViewText(R.id.tv_widget_title, "Ngân sách tháng")
                views.setTextViewText(R.id.tv_expected_pace, "Dự kiến --%")
                views.setViewVisibility(R.id.tv_widget_empty, View.VISIBLE)
                views.setViewVisibility(R.id.layout_global_budget, View.GONE)
                views.removeAllViews(R.id.container_categories)
                return views
            }

            views.setTextViewText(R.id.tv_widget_title, "Ngân sách · ${data.monthLabel}")
            views.setTextViewText(R.id.tv_expected_pace, "Dự kiến ${data.expectedPct}%")
            views.setViewVisibility(R.id.tv_widget_empty, View.GONE)

            val globalItem = data.items.firstOrNull { it.isGlobal }
            val categoryItems = data.items.filter { !it.isGlobal }.take(MAX_CATEGORY_ROWS)

            if (globalItem != null) {
                views.setViewVisibility(R.id.layout_global_budget, View.VISIBLE)
                views.setTextViewText(R.id.tv_global_label, globalItem.label)
                views.setTextViewText(
                    R.id.tv_global_pct,
                    "Đã chi ${globalItem.spentPct}% · Dự kiến ${data.expectedPct}%"
                )

                val (badgeText, badgeColor) = statusDisplay(globalItem.status, globalItem.spentPct)
                views.setTextViewText(R.id.tv_global_badge, badgeText)
                views.setTextColor(R.id.tv_global_badge, badgeColor)

                bindThreeStateProgress(
                    views = views,
                    okId = R.id.pb_global_ok,
                    warnId = R.id.pb_global_warn,
                    overId = R.id.pb_global_over,
                    status = globalItem.status,
                    progress = globalItem.spentPct.coerceIn(0, 100),
                    secondaryProgress = data.expectedPct.coerceIn(0, 100)
                )
            } else {
                views.setViewVisibility(R.id.layout_global_budget, View.GONE)
            }

            views.removeAllViews(R.id.container_categories)
            for (cat in categoryItems) {
                val itemView = RemoteViews(context.packageName, R.layout.widget_budget_item)
                itemView.setTextViewText(R.id.tv_item_name, cat.label)

                val (statusLabel, statusColor) = when (cat.status) {
                    "OVER" -> "⚠ Vượt ${cat.spentPct}%" to Color.parseColor("#DC2626")
                    "PACE_WARN" -> "⚠ Vượt nhịp ${cat.spentPct}%" to Color.parseColor("#D97706")
                    else -> "${cat.spentPct}%" to Color.parseColor("#059669")
                }
                itemView.setTextViewText(R.id.tv_item_status, statusLabel)
                itemView.setTextColor(R.id.tv_item_status, statusColor)

                bindThreeStateProgress(
                    views = itemView,
                    okId = R.id.pb_item_ok,
                    warnId = R.id.pb_item_warn,
                    overId = R.id.pb_item_over,
                    status = cat.status,
                    progress = cat.spentPct.coerceIn(0, 100),
                    secondaryProgress = data.expectedPct.coerceIn(0, 100)
                )

                views.addView(R.id.container_categories, itemView)
            }

            return views
        }

        private fun statusDisplay(status: String, spentPct: Int): Pair<String, Int> {
            return when (status) {
                "OVER" -> "Vượt ngân sách ($spentPct%)" to Color.parseColor("#DC2626")
                "PACE_WARN" -> "⚠ Chi vượt nhịp" to Color.parseColor("#D97706")
                else -> "An toàn" to Color.parseColor("#059669")
            }
        }

        private fun bindThreeStateProgress(
            views: RemoteViews,
            okId: Int,
            warnId: Int,
            overId: Int,
            status: String,
            progress: Int,
            secondaryProgress: Int
        ) {
            val activeId = when (status) {
                "OVER" -> overId
                "PACE_WARN" -> warnId
                else -> okId
            }
            for (id in listOf(okId, warnId, overId)) {
                if (id == activeId) {
                    views.setViewVisibility(id, View.VISIBLE)
                    views.setProgressBar(id, 100, progress, false)
                    views.setInt(id, "setSecondaryProgress", secondaryProgress)
                } else {
                    views.setViewVisibility(id, View.GONE)
                }
            }
        }
    }
}
