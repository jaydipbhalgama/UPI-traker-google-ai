package com.example.upitracker.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class MonthSelectionTest {

    private val fixedZone = ZoneId.of("Asia/Kolkata")
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Test
    fun monthSelection_withNoTransactions_allowsOnlyCurrentMonth() {
        val currentMonth = YearMonth.now(fixedZone)
        val selection = MonthSelection(
            oldestTimestampFlow = flowOf(null),
            scope = scope,
            zoneId = fixedZone,
            initialMonth = currentMonth
        )

        assertEquals(currentMonth, selection.selectedMonth.value)
        assertFalse(selection.canGoNext.value)
        assertFalse(selection.canGoPrevious.value)

        // Attempting previous or next does not change month
        selection.previous()
        assertEquals(currentMonth, selection.selectedMonth.value)
        selection.next()
        assertEquals(currentMonth, selection.selectedMonth.value)
    }

    @Test
    fun monthSelection_withOldestTransaction_allowsNavigationWithinBounds() {
        val currentMonth = YearMonth.now(fixedZone)
        val oneMonthAgo = currentMonth.minusMonths(1)
        val twoMonthsAgo = currentMonth.minusMonths(2)
        val oldestTs = twoMonthsAgo.atDay(15).atTime(12, 0)
            .atZone(fixedZone).toInstant().toEpochMilli()

        val selection = MonthSelection(
            oldestTimestampFlow = flowOf(oldestTs),
            scope = scope,
            zoneId = fixedZone,
            initialMonth = currentMonth
        )

        // At current month: cannot go next, can go previous
        assertFalse(selection.canGoNext.value)
        assertTrue(selection.canGoPrevious.value)

        // Go to 1 month ago
        selection.previous()
        assertEquals(oneMonthAgo, selection.selectedMonth.value)
        assertTrue(selection.canGoNext.value)
        assertTrue(selection.canGoPrevious.value)

        // Go to 2 months ago (oldest month)
        selection.previous()
        assertEquals(twoMonthsAgo, selection.selectedMonth.value)
        assertTrue(selection.canGoNext.value)
        assertFalse(selection.canGoPrevious.value) // reached oldest boundary

        // Trying to go before oldest does nothing
        selection.previous()
        assertEquals(twoMonthsAgo, selection.selectedMonth.value)

        // Navigate forward back to current month
        selection.next()
        assertEquals(oneMonthAgo, selection.selectedMonth.value)
        selection.next()
        assertEquals(currentMonth, selection.selectedMonth.value)
        assertFalse(selection.canGoNext.value) // reached current month
    }
}
