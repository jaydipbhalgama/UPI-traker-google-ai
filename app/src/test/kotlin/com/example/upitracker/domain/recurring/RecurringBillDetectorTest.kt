package com.example.upitracker.domain.recurring

import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RecurringBillDetectorTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 15)
    private val nowMillis = today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

    private fun tx(
        id: Long,
        merchant: String,
        amountPaise: Long,
        date: LocalDate,
        category: String = "Bills & Utilities",
        type: TransactionType = TransactionType.DEBIT
    ): Transaction = Transaction(
        id = id,
        amountPaise = amountPaise,
        type = type,
        merchant = merchant,
        category = category,
        timestamp = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        bankName = "HDFC",
        balanceAfterPaise = null,
        smsHash = "h_$id"
    )

    @Test
    fun detect_identifiesMonthlySubscriptionsAndCalculatesBudgetCommitment() {
        val txs = listOf(
            tx(1, "Netflix", 64900L, LocalDate.of(2026, 10, 10), "Entertainment"),
            tx(2, "Netflix", 64900L, LocalDate.of(2026, 11, 10), "Entertainment"),
            tx(3, "Netflix", 64900L, LocalDate.of(2026, 12, 10), "Entertainment"),
            tx(4, "Airtel Fiber", 99900L, LocalDate.of(2026, 10, 5)),
            tx(5, "Airtel Fiber", 104900L, LocalDate.of(2026, 11, 5)),
            tx(6, "Airtel Fiber", 99900L, LocalDate.of(2026, 12, 5))
        )

        val summary = RecurringBillDetector.detect(
            transactions = txs,
            overallBudgetPaise = 1000000L, // ₹10,000.00
            nowMillis = nowMillis,
            zoneId = zone
        )

        assertEquals(2, summary.bills.size)
        val airtel = summary.bills.first { it.merchantKey == "airtel fiber" }
        val netflix = summary.bills.first { it.merchantKey == "netflix" }

        assertEquals(RecurringCadence.MONTHLY, airtel.cadence)
        assertEquals(99900L, airtel.expectedAmountPaise)
        assertEquals(RecurringCadence.MONTHLY, netflix.cadence)
        assertEquals(64900L, netflix.expectedAmountPaise)

        assertEquals(164800L, summary.totalMonthlyCommitmentPaise)
        assertEquals(16, summary.budgetCommittedPercent)
    }

    @Test
    fun detect_supportsWeeklyAndQuarterlyCadencesWithMonthlyEquivalents() {
        val txs = listOf(
            tx(1, "Milk Basket", 50000L, LocalDate.of(2026, 11, 24), "Groceries"),
            tx(2, "Milk Basket", 50000L, LocalDate.of(2026, 12, 1), "Groceries"),
            tx(3, "Milk Basket", 50000L, LocalDate.of(2026, 12, 8), "Groceries"),
            tx(4, "Society Maintenance", 600000L, LocalDate.of(2026, 9, 10), "Rent & Housing"),
            tx(5, "Society Maintenance", 600000L, LocalDate.of(2026, 12, 10), "Rent & Housing")
        )

        val summary = RecurringBillDetector.detect(txs, nowMillis = nowMillis, zoneId = zone)

        val weekly = summary.bills.first { it.merchantKey == "milk basket" }
        assertEquals(RecurringCadence.WEEKLY, weekly.cadence)
        assertEquals(200000L, weekly.monthlyCommitmentPaise) // 4 * ₹500

        val quarterly = summary.bills.first { it.merchantKey == "society maintenance" }
        assertEquals(RecurringCadence.QUARTERLY, quarterly.cadence)
        assertEquals(200000L, quarterly.monthlyCommitmentPaise) // ₹6,000 / 3
    }

    @Test
    fun detect_rejectsIrregularAmountsStaleSeriesAndCredits() {
        val txs = listOf(
            // Irregular spending (>20% swing)
            tx(1, "Zomato", 15000L, LocalDate.of(2026, 10, 5), "Food & Dining"),
            tx(2, "Zomato", 85000L, LocalDate.of(2026, 11, 5), "Food & Dining"),
            tx(3, "Zomato", 20000L, LocalDate.of(2026, 12, 5), "Food & Dining"),
            // Stale cancelled subscription (>2 cycles + 15 days ago)
            tx(4, "Old Gym", 150000L, LocalDate.of(2026, 7, 1)),
            tx(5, "Old Gym", 150000L, LocalDate.of(2026, 8, 1)),
            // Credits should never be detected as bills
            tx(6, "Salary", 8000000L, LocalDate.of(2026, 10, 1), "Income", TransactionType.CREDIT),
            tx(7, "Salary", 8000000L, LocalDate.of(2026, 11, 1), "Income", TransactionType.CREDIT),
            tx(8, "Salary", 8000000L, LocalDate.of(2026, 12, 1), "Income", TransactionType.CREDIT)
        )

        val summary = RecurringBillDetector.detect(txs, nowMillis = nowMillis, zoneId = zone)
        assertTrue(summary.bills.isEmpty())
    }

    @Test
    fun detect_respectsDismissedMerchantsAndCountsThem() {
        val txs = listOf(
            tx(1, "Spotify", 11900L, LocalDate.of(2026, 11, 12), "Entertainment"),
            tx(2, "Spotify", 11900L, LocalDate.of(2026, 12, 12), "Entertainment")
        )

        val summary = RecurringBillDetector.detect(
            transactions = txs,
            dismissedMerchantKeys = setOf("Spotify"),
            nowMillis = nowMillis,
            zoneId = zone
        )

        assertTrue(summary.bills.isEmpty())
        assertEquals(0L, summary.totalMonthlyCommitmentPaise)
        assertEquals(1, summary.dismissedCount)
    }
}
