package com.shizhang.ledger.domain

import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.LedgerTotals
import com.shizhang.ledger.domain.model.RefundAnomaly
import com.shizhang.ledger.domain.model.RefundAudit
import com.shizhang.ledger.domain.model.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

object Money {
    private val accepted = Regex("""^[+-]?(?:\d+(?:\.\d{0,2})?|\.\d{1,2})$""")

    fun parseToCents(raw: String): Long {
        val normalized = raw.trim()
            .replace("¥", "")
            .replace("￥", "")
            .replace("元", "")
            .replace(",", "")
            .replace("，", "")
            .replace(" ", "")
        require(accepted.matches(normalized)) { "请输入最多两位小数的金额" }
        val cents = try {
            BigDecimal(normalized).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact()
        } catch (_: ArithmeticException) {
            throw IllegalArgumentException("金额超出可记录范围")
        }
        require(cents > 0) { "金额必须大于 0" }
        return cents
    }

    fun format(cents: Long): String {
        val formatter = NumberFormat.getCurrencyInstance(Locale.CHINA).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
        return formatter.format(BigDecimal.valueOf(cents, 2))
    }

    fun plain(cents: Long): String = BigDecimal.valueOf(cents, 2)
        .setScale(2, RoundingMode.UNNECESSARY)
        .toPlainString()
}

data class CycleDraft(
    val id: String? = null,
    val name: String,
    val startDate: Long,
    val endDate: Long,
)

object CycleRules {
    fun validate(draft: CycleDraft, existing: List<CycleWindow>): List<CycleWindow> {
        require(draft.name.trim().isNotEmpty()) { "请输入周期名称" }
        require(draft.name.trim().length <= 40) { "周期名称不能超过 40 个字" }
        require(draft.startDate <= draft.endDate) { "开始日期不能晚于结束日期" }
        val conflict = existing.firstOrNull {
            it.id != draft.id && it.startDate <= draft.endDate && it.endDate >= draft.startDate
        }
        require(conflict == null) {
            "与周期“${conflict?.name}”日期重叠，请调整日期"
        }
        return existing.filterNot { it.id == draft.id } + CycleWindow(
            id = draft.id ?: "preview",
            name = draft.name.trim(),
            startDate = draft.startDate,
            endDate = draft.endDate,
        )
    }

    fun ownerOf(epochDay: Long, cycles: List<CycleWindow>): CycleWindow? {
        val matches = cycles.filter { it.contains(epochDay) }
        require(matches.size <= 1) { "数据中存在日期重叠的周期，请先修复周期" }
        return matches.singleOrNull()
    }
}

object LedgerCalculator {
    fun totals(
        cycle: CycleWindow,
        transactions: List<LedgerTransactionView>,
        todayEpochDay: Long,
    ): LedgerTotals {
        val scoped = transactions.filter { it.cycleId == cycle.id }
        val salary = scoped
            .filter { it.transactionType == TransactionType.INCOME && it.incomeKind == IncomeKind.SALARY }
            .sumOf { it.amountCents }
        val otherIncome = scoped
            .filter { it.transactionType == TransactionType.INCOME && it.incomeKind == IncomeKind.OTHER_INCOME }
            .sumOf { it.amountCents }
        val expenseRows = scoped.filter { it.transactionType == TransactionType.EXPENSE }
        val totalExpense = expenseRows.sumOf { it.amountCents }
        val totalRefund = scoped.filter { it.transactionType == TransactionType.REFUND }.sumOf { it.amountCents }
        val totalIncome = salary + otherIncome
        val netExpense = totalExpense - totalRefund
        val balance = totalIncome - totalExpense + totalRefund
        val expenseByCategory = expenseRows.groupBy { it.categoryId.orEmpty() }
            .mapValues { (_, rows) -> rows.sumOf { it.amountCents } }
        val dailyExpense = expenseRows.groupBy { it.localDate }
            .mapValues { (_, rows) -> rows.sumOf { it.amountCents } }
        val dailyIncome = scoped
            .filter { it.transactionType == TransactionType.INCOME }
            .groupBy { it.localDate }
            .mapValues { (_, rows) -> rows.sumOf { it.amountCents } }
        val elapsedDays = if (todayEpochDay in cycle.startDate..cycle.endDate) {
            (todayEpochDay - cycle.startDate + 1L).coerceAtLeast(1L)
        } else {
            null
        }
        return LedgerTotals(
            salaryIncome = salary,
            otherIncome = otherIncome,
            totalIncome = totalIncome,
            totalExpense = totalExpense,
            totalRefund = totalRefund,
            netExpense = netExpense,
            balance = balance,
            maxSingleExpense = expenseRows.maxOfOrNull { it.amountCents } ?: 0,
            dailyAverageExpense = totalExpense / cycle.days.coerceAtLeast(1),
            elapsedDailyAverageExpense = elapsedDays?.let { totalExpense / it },
            expenseByCategory = expenseByCategory,
            dailyExpense = dailyExpense,
            dailyIncome = dailyIncome,
        )
    }

    fun auditRefunds(transactions: List<LedgerTransactionView>): RefundAudit {
        val originals = transactions
            .filter { it.transactionType == TransactionType.EXPENSE }
            .associateBy { it.id }
        val refunds = transactions.filter { it.transactionType == TransactionType.REFUND }
        val linked = refunds.filter { it.linkedTransactionId != null }
        val anomalies = linked.groupBy { it.linkedTransactionId!! }.mapNotNull { (originalId, rows) ->
            val original = originals[originalId] ?: return@mapNotNull null
            val refunded = rows.sumOf { it.amountCents }
            if (refunded > original.amountCents) {
                RefundAnomaly(originalId, original.amountCents, refunded)
            } else {
                null
            }
        }
        val unlinked = refunds.filter { it.linkedTransactionId == null }.map { it.id }
        return RefundAudit(anomalies, unlinked)
    }
}

/**
 * The narrow projection used by pure calculators. It mirrors formal ledger rows without carrying Room metadata.
 */
data class LedgerTransactionView(
    val id: String,
    val amountCents: Long,
    val transactionType: TransactionType,
    val incomeKind: IncomeKind?,
    val categoryId: String?,
    val localDate: Long,
    val cycleId: String?,
    val linkedTransactionId: String?,
)
