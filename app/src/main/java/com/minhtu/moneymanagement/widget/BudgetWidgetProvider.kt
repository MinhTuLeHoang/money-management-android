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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, appWidgetId))
        }
        BudgetWidgetWorker.enqueuePeriodic(context)
        BudgetWidgetWorker.enqueueImmediate(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        for (id in appWidgetIds) {
            WidgetStylePrefs.delete(context, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            updateAllWidgets(context, isRefreshing = true)
            BudgetWidgetWorker.enqueueImmediate(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.minhtu.moneymanagement.ACTION_REFRESH_BUDGET_WIDGET"
        private const val MAX_CATEGORY_ROWS = 4

        fun updateAllWidgets(context: Context, isRefreshing: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, BudgetWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            for (id in ids) {
                manager.updateAppWidget(id, buildRemoteViews(context, id, isRefreshing))
            }
        }

        private fun buildRemoteViews(
            context: Context,
            appWidgetId: Int,
            isRefreshing: Boolean = false
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_budget)
            val style = WidgetStylePrefs.load(context, appWidgetId)
            val colors = WidgetStylePrefs.resolveColors(context, style)

            views.setInt(R.id.iv_widget_bg, "setColorFilter", colors.bgColor)
            views.setInt(R.id.iv_widget_bg, "setImageAlpha", colors.bgAlpha)
            views.setTextColor(R.id.tv_widget_title, colors.primaryTextColor)
            views.setTextColor(R.id.tv_expected_pace, colors.secondaryTextColor)
            views.setTextColor(R.id.btn_widget_refresh, colors.secondaryTextColor)
            views.setTextColor(R.id.tv_widget_empty_title, colors.primaryTextColor)
            views.setTextColor(R.id.tv_widget_empty, colors.secondaryTextColor)
            views.setTextColor(R.id.tv_widget_updated_at, colors.secondaryTextColor)

            if (isRefreshing) {
                views.setViewVisibility(R.id.btn_widget_refresh, View.GONE)
                views.setViewVisibility(R.id.pb_widget_refresh, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.btn_widget_refresh, View.VISIBLE)
                views.setViewVisibility(R.id.pb_widget_refresh, View.GONE)
            }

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
            if (isRefreshing) {
                views.setViewVisibility(R.id.tv_widget_updated_at, View.VISIBLE)
                views.setTextViewText(R.id.tv_widget_updated_at, "Đang đồng bộ...")
            } else if (data != null && data.updatedAtMs > 0L) {
                val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
                views.setViewVisibility(R.id.tv_widget_updated_at, View.VISIBLE)
                views.setTextViewText(R.id.tv_widget_updated_at, fmt.format(Date(data.updatedAtMs)))
            } else {
                views.setViewVisibility(R.id.tv_widget_updated_at, View.GONE)
            }

            if (data == null || data.items.isEmpty()) {
                views.setTextViewText(R.id.tv_widget_title, "Ngân sách tháng")
                views.setViewVisibility(R.id.tv_expected_pace, View.GONE)
                views.setViewVisibility(R.id.layout_widget_empty, View.VISIBLE)
                views.setViewVisibility(R.id.layout_global_budget, View.GONE)
                views.removeAllViews(R.id.container_categories)
                return views
            }

            views.setTextViewText(R.id.tv_widget_title, "Ngân sách · ${data.monthLabel}")
            views.setTextViewText(R.id.tv_expected_pace, "Dự kiến ${data.expectedPct}%")
            views.setViewVisibility(R.id.tv_expected_pace, View.VISIBLE)
            views.setViewVisibility(R.id.layout_widget_empty, View.GONE)

            val globalItem = data.items.firstOrNull { it.isGlobal }
            val categoryItems = data.items.filter { !it.isGlobal }.take(MAX_CATEGORY_ROWS)

            if (globalItem != null) {
                views.setViewVisibility(R.id.layout_global_budget, View.VISIBLE)
                views.setTextViewText(R.id.tv_global_label, globalItem.label)
                views.setTextColor(R.id.tv_global_label, colors.primaryTextColor)
                views.setTextViewText(
                    R.id.tv_global_pct,
                    "Đã chi ${globalItem.spentPct}% · Dự kiến ${data.expectedPct}%"
                )
                views.setTextColor(R.id.tv_global_pct, colors.secondaryTextColor)

                val (badgeText, badgeColor) = statusDisplay(globalItem.status, globalItem.spentPct, colors.isDark)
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
                itemView.setTextColor(R.id.tv_item_name, colors.primaryTextColor)

                val (statusLabel, statusColor) = when (cat.status) {
                    "OVER" -> "⚠ Vượt ${cat.spentPct}%" to Color.parseColor(if (colors.isDark) "#F87171" else "#DC2626")
                    "PACE_WARN" -> "⚠ Vượt nhịp ${cat.spentPct}%" to Color.parseColor(if (colors.isDark) "#FBBF24" else "#D97706")
                    else -> "${cat.spentPct}%" to Color.parseColor(if (colors.isDark) "#34D399" else "#059669")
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

        private fun statusDisplay(status: String, spentPct: Int, isDark: Boolean): Pair<String, Int> {
            return when (status) {
                "OVER" -> "Vượt ngân sách ($spentPct%)" to Color.parseColor(if (isDark) "#F87171" else "#DC2626")
                "PACE_WARN" -> "⚠ Chi vượt nhịp" to Color.parseColor(if (isDark) "#FBBF24" else "#D97706")
                else -> "An toàn" to Color.parseColor(if (isDark) "#34D399" else "#059669")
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
