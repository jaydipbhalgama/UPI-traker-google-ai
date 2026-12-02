package com.example.upitracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.example.upitracker.MainActivity
import com.example.upitracker.R
import com.example.upitracker.UpiTrackerApplication
import com.example.upitracker.di.DefaultAppContainer
import com.example.upitracker.domain.budget.BudgetLevel
import com.example.upitracker.domain.widget.WidgetSummaryCalculator
import com.example.upitracker.util.CurrencyUtils
import com.example.upitracker.util.DateTimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

object WidgetUpdateHelper {

    const val EXTRA_OPEN_ADD_EXPENSE = "com.example.upitracker.EXTRA_OPEN_ADD_EXPENSE"
    private const val ACTION_ADD_EXPENSE = "com.example.upitracker.ACTION_WIDGET_ADD_EXPENSE"
    private const val REQUEST_CODE_OPEN_APP = 1001
    private const val REQUEST_CODE_ADD_EXPENSE = 1002

    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val ids = manager.getAppWidgetIds(ComponentName(appContext, UpiSummaryWidgetProvider::class.java))
        if (ids.isEmpty()) return

        widgetScope.launch {
            runCatching {
                updateWidgetsNow(appContext, ids)
            }
        }
    }

    suspend fun updateWidgetsNow(context: Context, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        val container = (appContext as? UpiTrackerApplication)?.container
            ?: DefaultAppContainer(appContext)

        val today = LocalDate.now()
        val month = YearMonth.from(today)
        val monthStart = DateTimeUtils.monthStartMillis(month)
        val monthEnd = DateTimeUtils.monthEndExclusiveMillis(month)

        val transactions = container.transactionRepository
            .getTransactionsBetween(monthStart, monthEnd)
            .first()
        val budgets = container.budgetRepository.getAll()
        val summary = WidgetSummaryCalculator.calculate(
            transactions = transactions,
            budgets = budgets,
            today = today
        )

        val manager = AppWidgetManager.getInstance(appContext)
        val views = RemoteViews(appContext.packageName, R.layout.widget_upi_summary)

        views.setTextViewText(R.id.widget_month_label, summary.monthLabel)
        views.setTextViewText(
            R.id.widget_spent_today_value,
            CurrencyUtils.formatRupees(summary.spentTodayPaise)
        )
        views.setTextViewText(
            R.id.widget_spent_today_sub,
            if (summary.todayDebitCount == 0) {
                "No debits yet"
            } else {
                "${summary.todayDebitCount} payment${if (summary.todayDebitCount != 1) "s" else ""}"
            }
        )

        val limitPaise = summary.overallBudgetLimitPaise
        val leftPaise = summary.budgetLeftPaise
        val usedPercent = summary.budgetUsedPercent

        if (limitPaise == null || leftPaise == null || usedPercent == null) {
            views.setTextViewText(R.id.widget_budget_label, appContext.getString(R.string.widget_budget_left))
            views.setTextViewText(R.id.widget_budget_value, appContext.getString(R.string.widget_no_budget))
            views.setTextColor(
                R.id.widget_budget_value,
                ContextCompat.getColor(appContext, R.color.widget_text_secondary)
            )
            views.setTextViewText(R.id.widget_budget_sub, "Tap to set cap")
            views.setViewVisibility(R.id.widget_budget_progress, View.GONE)
        } else {
            val isOver = leftPaise < 0L
            views.setTextViewText(
                R.id.widget_budget_label,
                if (isOver) "OVER BUDGET" else appContext.getString(R.string.widget_budget_left)
            )
            views.setTextViewText(
                R.id.widget_budget_value,
                CurrencyUtils.formatRupees(abs(leftPaise))
            )
            val colorRes = when (summary.budgetLevel) {
                BudgetLevel.OVER -> R.color.widget_error
                BudgetLevel.NEAR -> R.color.widget_near
                else -> R.color.widget_primary
            }
            views.setTextColor(R.id.widget_budget_value, ContextCompat.getColor(appContext, colorRes))
            views.setTextViewText(
                R.id.widget_budget_sub,
                "$usedPercent% of ${CurrencyUtils.formatRupees(limitPaise)}"
            )
            views.setViewVisibility(R.id.widget_budget_progress, View.VISIBLE)
            views.setProgressBar(R.id.widget_budget_progress, 100, usedPercent.coerceIn(0, 100), false)
        }

        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            appContext,
            REQUEST_CODE_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val addExpenseIntent = Intent(appContext, MainActivity::class.java).apply {
            action = ACTION_ADD_EXPENSE
            putExtra(EXTRA_OPEN_ADD_EXPENSE, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val addExpensePendingIntent = PendingIntent.getActivity(
            appContext,
            REQUEST_CODE_ADD_EXPENSE,
            addExpenseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)
        views.setOnClickPendingIntent(R.id.widget_add_expense_btn, addExpensePendingIntent)

        for (widgetId in appWidgetIds) {
            manager.updateAppWidget(widgetId, views)
        }
    }
}
