package com.example.upitracker.domain.widget

import com.example.upitracker.data.local.entity.Budget
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.domain.budget.BudgetLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class WidgetSummaryCalculatorTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 15)

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDate.of(year, month, day)
            .atTime(hour, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    @Test
    fun calculate_computesSpentTodayAndMonthlyBudgetLeftInExactPaise() {
        val transactions = listOf(
            Transaction(1, 15000L, TransactionType.DEBIT, "Chai Point", "Food & Dining", millis(2026, 12, 15, 9), "GPay", null, "h1"),
            Transaction(2, 45050L, TransactionType.DEBIT, "Zomato", "Food & Dining", millis(2026, 12, 15, 20), "HDFC", null, "h2"),
            Transaction(3, 500000L, TransactionType.CREDIT, "Employer", "Income", millis(2026, 12, 15, 10), "HDFC", null, "h3"),
            Transaction(4, 240000L, TransactionType.DEBIT, "Rent", "Rent & Housing", millis(2026, 12, 5, 10), "HDFC", null, "h4"),
            Transaction(5, 99900L, TransactionType.DEBIT, "Old Month", "Shopping", millis(2026, 11, 28, 10), "HDFC", null, "h5")
        )
        val budgets = listOf(
            Budget(Budget.TOTAL_BUDGET_KEY, 1000000L, 1000L), // ₹10,000.00
            Budget("Food & Dining", 200000L, 1000L)
        )

        val summary = WidgetSummaryCalculator.calculate(transactions, budgets, today, zone)

        assertEquals(60050L, summary.spentTodayPaise)
        assertEquals(2, summary.todayDebitCount)
        assertEquals(300050L, summary.monthSpentPaise)
        assertEquals(1000000L, summary.overallBudgetLimitPaise)
        assertEquals(699950L, summary.budgetLeftPaise)
        assertEquals(30, summary.budgetUsedPercent)
        assertEquals(BudgetLevel.OK, summary.budgetLevel)
    }

    @Test
    fun calculate_flagsNearLimitAndOverBudgetAccurately() {
        val transactions = listOf(
            Transaction(1, 850000L, TransactionType.DEBIT, "Rent", "Rent & Housing", millis(2026, 12, 1), "HDFC", null, "h1"),
            Transaction(2, 200000L, TransactionType.DEBIT, "Groceries", "Groceries", millis(2026, 12, 15), "HDFC", null, "h2")
        )
        val budgets = listOf(Budget(Budget.TOTAL_BUDGET_KEY, 1000000L, 1000L))

        val overSummary = WidgetSummaryCalculator.calculate(transactions, budgets, today, zone)
        assertEquals(200000L, overSummary.spentTodayPaise)
        assertEquals(-50000L, overSummary.budgetLeftPaise)
        assertEquals(105, overSummary.budgetUsedPercent)
        assertEquals(BudgetLevel.OVER, overSummary.budgetLevel)

        val nearSummary = WidgetSummaryCalculator.calculate(
            transactions = listOf(transactions.first()),
            budgets = budgets,
            today = today,
            zoneId = zone
        )
        assertEquals(0L, nearSummary.spentTodayPaise)
        assertEquals(150000L, nearSummary.budgetLeftPaise)
        assertEquals(85, nearSummary.budgetUsedPercent)
        assertEquals(BudgetLevel.NEAR, nearSummary.budgetLevel)
    }

    @Test
    fun calculate_withoutOverallBudget_returnsNullBudgetMetrics() {
        val transactions = listOf(
            Transaction(1, 12500L, TransactionType.DEBIT, "Coffee", "Food & Dining", millis(2026, 12, 15), "GPay", null, "h1")
        )

        val summary = WidgetSummaryCalculator.calculate(transactions, emptyList(), today, zone)

        assertEquals(12500L, summary.spentTodayPaise)
        assertNull(summary.overallBudgetLimitPaise)
        assertNull(summary.budgetLeftPaise)
        assertNull(summary.budgetUsedPercent)
        assertNull(summary.budgetLevel)
    }
}
