package com.example.upitracker.domain.widget

import com.example.upitracker.data.local.entity.Budget
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.domain.budget.BudgetLevel
import com.example.upitracker.util.DateTimeUtils
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class WidgetSummary(
    val month: YearMonth,
    val monthLabel: String,
    val spentTodayPaise: Long,
    val todayDebitCount: Int,
    val monthSpentPaise: Long,
    val overallBudgetLimitPaise: Long?,
    val budgetLeftPaise: Long?,
    val budgetUsedPercent: Int?,
    val budgetLevel: BudgetLevel?
)

/**
 * Pure Kotlin calculator for the Android Home Screen Widget using exact Long paise arithmetic.
 */
object WidgetSummaryCalculator {

    private val shortMonthFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())

    fun calculate(
        transactions: List<Transaction>,
        budgets: List<Budget>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): WidgetSummary {
        val month = YearMonth.from(today)
        val todayStart = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val todayEnd = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val monthStart = DateTimeUtils.monthStartMillis(month, zoneId)
        val monthEnd = DateTimeUtils.monthEndExclusiveMillis(month, zoneId)

        var spentTodayPaise = 0L
        var todayDebitCount = 0
        var monthSpentPaise = 0L

        for (tx in transactions) {
            if (tx.type != TransactionType.DEBIT) continue
            if (tx.timestamp in monthStart until monthEnd) {
                monthSpentPaise += tx.amountPaise
            }
            if (tx.timestamp in todayStart until todayEnd) {
                spentTodayPaise += tx.amountPaise
                todayDebitCount++
            }
        }

        val overallBudgetLimitPaise = budgets
            .firstOrNull { it.budgetKey == Budget.TOTAL_BUDGET_KEY }
            ?.limitPaise
            ?.takeIf { it > 0L }

        val budgetLeftPaise = overallBudgetLimitPaise?.let { it - monthSpentPaise }
        val budgetUsedPercent = if (overallBudgetLimitPaise != null && overallBudgetLimitPaise > 0L) {
            ((monthSpentPaise * 100L) / overallBudgetLimitPaise).toInt()
        } else {
            null
        }
        val budgetLevel = budgetUsedPercent?.let { pct ->
            when {
                pct >= 100 -> BudgetLevel.OVER
                pct >= 80 -> BudgetLevel.NEAR
                else -> BudgetLevel.OK
            }
        }

        return WidgetSummary(
            month = month,
            monthLabel = month.format(shortMonthFormatter),
            spentTodayPaise = spentTodayPaise,
            todayDebitCount = todayDebitCount,
            monthSpentPaise = monthSpentPaise,
            overallBudgetLimitPaise = overallBudgetLimitPaise,
            budgetLeftPaise = budgetLeftPaise,
            budgetUsedPercent = budgetUsedPercent,
            budgetLevel = budgetLevel
        )
    }
}
