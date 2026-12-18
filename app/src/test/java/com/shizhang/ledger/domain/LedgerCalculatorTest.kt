package com.shizhang.ledger.domain

import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerCalculatorTest {
    private val start = day("2026-01-01")
    private val end = day("2026-01-05")
    private val cycle = CycleWindow("a", "自由周期 A", start, end)
    private val rows = listOf(
        tx("salary", 1_000_000, TransactionType.INCOME, IncomeKind.SALARY, "income-a", start + 1, "a"),
        tx("other", 200_000, TransactionType.INCOME, IncomeKind.OTHER_INCOME, "income-b", start + 2, "a"),
        tx("food", 300_000, TransactionType.EXPENSE, null, "food", start, "a"),
        tx("transport", 200_000, TransactionType.EXPENSE, null, "transport", start + 3, "a"),
        tx("refund", 50_000, TransactionType.REFUND, null, "food", start + 4, "a", linked = "food"),
        tx("transfer", 9_999_999, TransactionType.TRANSFER, null, null, start, "a"),
    )

    @Test
    fun totals_followProductFormulasAndExcludeTransfers() {
        val totals = LedgerCalculator.totals(cycle, rows, todayEpochDay = start + 3)
        assertEquals(1_000_000, totals.salaryIncome)
        assertEquals(200_000, totals.otherIncome)
        assertEquals(1_200_000, totals.totalIncome)
        assertEquals(500_000, totals.totalExpense)
        assertEquals(50_000, totals.totalRefund)
        assertEquals(450_000, totals.netExpense)
        assertEquals(750_000, totals.balance)
        assertEquals(300_000, totals.maxSingleExpense)
        assertEquals(100_000, totals.dailyAverageExpense)
        assertEquals(125_000L, totals.elapsedDailyAverageExpense)
        assertEquals(300_000L, totals.expenseByCategory["food"])
        assertEquals(200_000L, totals.expenseByCategory["transport"])
        assertEquals(300_000L, totals.dailyExpense[start])
        assertEquals(1_000_000L, totals.dailyIncome[start + 1])
    }

    @Test
    fun refundBelongsToItsActualDateCycleNotOriginalExpenseCycle() {
        val a = cycle.copy(id = "a", startDate = start, endDate = start + 2)
        val b = cycle.copy(id = "b", name = "B", startDate = start + 3, endDate = start + 5)
        val splitRows = rows.map { row -> row.copy(cycleId = if (row.localDate >= start + 3) "b" else "a") }
        val aTotals = LedgerCalculator.totals(a, splitRows, todayEpochDay = start + 5)
        val bTotals = LedgerCalculator.totals(b, splitRows, todayEpochDay = start + 5)
        assertEquals(0, aTotals.totalRefund)
        assertEquals(50_000, bTotals.totalRefund)
        assertEquals(150_000, bTotals.netExpense)
        assertEquals(-150_000, bTotals.balance)
        // An untouched active cycle gets no "to date" average, only a historical calendar-day basis.
        assertNull(aTotals.elapsedDailyAverageExpense)
        assertEquals(100_000, aTotals.dailyAverageExpense)
    }

    @Test
    fun linkedRefundOverOriginalIsFlaggedWithoutCappingTotals() {
        val linked = rows.map { row ->
            if (row.id == "refund") row.copy(amountCents = 350_000) else row
        }
        val audit = LedgerCalculator.auditRefunds(linked)
        assertEquals(1, audit.anomalies.size)
        assertEquals("food", audit.anomalies.single().originalTransactionId)
        assertEquals(350_000, audit.anomalies.single().refundedAmount)
        assertEquals(300_000, audit.anomalies.single().originalAmount)
        val totals = LedgerCalculator.totals(cycle, linked, todayEpochDay = start + 4)
        assertEquals(350_000, totals.totalRefund)
        assertEquals(150_000, totals.netExpense)
        assertTrue(audit.unlinkedRefundIds.isEmpty())
    }

    @Test
    fun unlinkedRefundIsAdvisoryAndNotAnOverRefundAnomaly() {
        val unlinked = rows.map { if (it.id == "refund") it.copy(linkedTransactionId = null) else it }
        val audit = LedgerCalculator.auditRefunds(unlinked)
        assertTrue(audit.anomalies.isEmpty())
        assertEquals(listOf("refund"), audit.unlinkedRefundIds)
    }

    @Test
    fun emptyCycleUsesZeroesAndNoFavoriteCategory() {
        val totals = LedgerCalculator.totals(cycle, emptyList(), todayEpochDay = start)
        assertEquals(0, totals.balance)
        assertEquals(0, totals.dailyAverageExpense)
        assertTrue(totals.expenseByCategory.isEmpty())
    }

    private fun tx(
        id: String,
        amount: Long,
        type: TransactionType,
        kind: IncomeKind?,
        category: String?,
        date: Long,
        cycle: String,
        linked: String? = null,
    ) = LedgerTransactionView(
        id = id,
        amountCents = amount,
        transactionType = type,
        incomeKind = kind,
        categoryId = category,
        localDate = date,
        cycleId = cycle,
        linkedTransactionId = linked,
    )

    private fun day(value: String): Long = LocalDate.parse(value).toEpochDay()
}
