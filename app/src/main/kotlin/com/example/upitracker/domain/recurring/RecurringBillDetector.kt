package com.example.upitracker.domain.recurring

import com.example.upitracker.data.category.AutoCategorizer
import com.example.upitracker.data.category.Category
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class RecurringCadence(
    val label: String,
    val monthlyMultiplierNum: Long,
    val monthlyMultiplierDen: Long
) {
    WEEKLY("Weekly", 4L, 1L),
    BIWEEKLY("Bi-weekly", 2L, 1L),
    MONTHLY("Monthly", 1L, 1L),
    QUARTERLY("Quarterly", 1L, 3L)
}

data class RecurringBill(
    val merchantKey: String,
    val merchantName: String,
    val category: Category,
    val expectedAmountPaise: Long,
    val monthlyCommitmentPaise: Long,
    val cadence: RecurringCadence,
    val averageIntervalDays: Int,
    val occurrenceCount: Int,
    val lastPaidTimestamp: Long,
    val nextExpectedTimestamp: Long
)

data class RecurringBillsSummary(
    val bills: List<RecurringBill> = emptyList(),
    val totalMonthlyCommitmentPaise: Long = 0L,
    val overallBudgetLimitPaise: Long? = null,
    val budgetCommittedPercent: Int = 0,
    val dismissedCount: Int = 0
)

/**
 * Pure Kotlin statistical detector for recurring bills and subscriptions (OTT, Wi-Fi,
 * mobile recharges, rent, utilities) using exact Long paise arithmetic.
 */
object RecurringBillDetector {

    private const val AMOUNT_VARIANCE_PERCENT = 20L

    private data class DailyPayment(
        val date: LocalDate,
        val timestamp: Long,
        val amountPaise: Long,
        val merchantName: String,
        val category: Category
    )

    fun detect(
        transactions: List<Transaction>,
        overallBudgetPaise: Long? = null,
        dismissedMerchantKeys: Set<String> = emptySet(),
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecurringBillsSummary {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()

        val debitsByMerchant = transactions
            .asSequence()
            .filter { tx ->
                tx.type == TransactionType.DEBIT &&
                    tx.amountPaise > 0L &&
                    tx.merchant.isNotBlank() &&
                    !tx.merchant.trim().equals("unknown", ignoreCase = true)
            }
            .groupBy { AutoCategorizer.merchantKey(it.merchant) }

        val detectedAll = mutableListOf<RecurringBill>()

        for ((merchantKey, groupTxs) in debitsByMerchant) {
            if (merchantKey.isBlank() || groupTxs.size < 2) continue

            // Collapse multiple hits on the exact same calendar day to avoid false short-burst cycles
            val dailyPayments = groupTxs
                .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zoneId).toLocalDate() }
                .entries
                .sortedBy { it.key }
                .map { (date, dayTxs) ->
                    val representative = dayTxs.maxBy { it.amountPaise }
                    DailyPayment(
                        date = date,
                        timestamp = representative.timestamp,
                        amountPaise = representative.amountPaise,
                        merchantName = representative.merchant.trim(),
                        category = Category.fromLabel(representative.category)
                    )
                }

            if (dailyPayments.size < 2) continue

            val gaps = (1 until dailyPayments.size).map { idx ->
                ChronoUnit.DAYS.between(dailyPayments[idx - 1].date, dailyPayments[idx].date)
            }
            val sortedGaps = gaps.sorted()
            val medianGap = sortedGaps[sortedGaps.size / 2]

            val (cadence, gapTolerance) = classifyCadence(medianGap) ?: continue

            // Latest payment interval must fit the recurring cadence
            if (abs(gaps.last() - medianGap) > gapTolerance) continue

            // Majority of intervals must align with the recurring cadence
            val consistentGapCount = gaps.count { abs(it - medianGap) <= gapTolerance }
            val requiredConsistentGaps = if (gaps.size == 1) 1 else (gaps.size * 2 + 2) / 3
            if (consistentGapCount < requiredConsistentGaps) continue

            // Reject stale/cancelled series whose last payment is older than 2 cycles + 15 days
            val lastPayment = dailyPayments.last()
            val daysSinceLast = ChronoUnit.DAYS.between(lastPayment.date, today)
            val maxStaleDays = medianGap * 2L + 15L
            if (daysSinceLast > maxStaleDays) continue

            // Check amount consistency in exact Long integer paise (±20% of median)
            val sortedAmounts = dailyPayments.map { it.amountPaise }.sorted()
            val medianAmountPaise = sortedAmounts[sortedAmounts.size / 2]
            if (medianAmountPaise <= 0L) continue

            val withinToleranceCount = dailyPayments.count { payment ->
                abs(payment.amountPaise - medianAmountPaise) * 100L <= medianAmountPaise * AMOUNT_VARIANCE_PERCENT
            }
            val latestWithinTolerance =
                abs(lastPayment.amountPaise - medianAmountPaise) * 100L <= medianAmountPaise * AMOUNT_VARIANCE_PERCENT
            if (!latestWithinTolerance) continue

            val amountConsistent = if (dailyPayments.size <= 3) {
                withinToleranceCount == dailyPayments.size
            } else {
                withinToleranceCount * 100 >= dailyPayments.size * 75
            }
            if (!amountConsistent) continue

            val avgGapDays = (gaps.sum() / gaps.size).toInt().coerceAtLeast(1)
            val monthlyCommitmentPaise =
                (medianAmountPaise * cadence.monthlyMultiplierNum) / cadence.monthlyMultiplierDen

            val nextExpectedTimestamp = lastPayment.date
                .plusDays(medianGap)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()

            detectedAll += RecurringBill(
                merchantKey = merchantKey,
                merchantName = lastPayment.merchantName,
                category = lastPayment.category,
                expectedAmountPaise = medianAmountPaise,
                monthlyCommitmentPaise = monthlyCommitmentPaise,
                cadence = cadence,
                averageIntervalDays = avgGapDays,
                occurrenceCount = dailyPayments.size,
                lastPaidTimestamp = lastPayment.timestamp,
                nextExpectedTimestamp = nextExpectedTimestamp
            )
        }

        val normalizedDismissed = dismissedMerchantKeys.map { AutoCategorizer.merchantKey(it) }.toSet()
        val dismissedCount = detectedAll.count { it.merchantKey in normalizedDismissed }

        val activeBills = detectedAll
            .filterNot { it.merchantKey in normalizedDismissed }
            .sortedWith(
                compareByDescending<RecurringBill> { it.monthlyCommitmentPaise }
                    .thenBy { it.merchantName.lowercase() }
            )

        val totalCommittedPaise = activeBills.sumOf { it.monthlyCommitmentPaise }
        val budgetLimit = overallBudgetPaise?.takeIf { it > 0L }
        val committedPercent = if (budgetLimit != null) {
            ((totalCommittedPaise * 100L) / budgetLimit).toInt()
        } else {
            0
        }

        return RecurringBillsSummary(
            bills = activeBills,
            totalMonthlyCommitmentPaise = totalCommittedPaise,
            overallBudgetLimitPaise = budgetLimit,
            budgetCommittedPercent = committedPercent,
            dismissedCount = dismissedCount
        )
    }

    private fun classifyCadence(medianGapDays: Long): Pair<RecurringCadence, Long>? = when (medianGapDays) {
        in 25L..35L -> RecurringCadence.MONTHLY to 6L
        in 13L..16L -> RecurringCadence.BIWEEKLY to 3L
        in 6L..8L -> RecurringCadence.WEEKLY to 2L
        in 85L..96L -> RecurringCadence.QUARTERLY to 10L
        else -> null
    }
}
