package com.shizhang.ledger.domain.model

enum class TransactionType { INCOME, EXPENSE, REFUND, TRANSFER }

enum class IncomeKind { SALARY, OTHER_INCOME }

enum class TransactionSource { MANUAL, WECHAT_NOTIFICATION, ALIPAY_NOTIFICATION, CARRYOVER }

enum class AccountType { CASH, BANK, CARD, EWALLET, OTHER }

enum class CategoryKind { EXPENSE, INCOME }

enum class PendingChannel { WECHAT, ALIPAY }

enum class ParsedTransactionType {
    EXPENSE,
    OTHER_INCOME,
    SALARY,
    REFUND,
    TRANSFER,
    RECHARGE,
    UNKNOWN,
}

enum class RecognitionState { PARSED, PARTIAL, NEEDS_REVIEW }

enum class PendingStatus { PENDING, CONFIRMED, IGNORED }

enum class ClaimResolution { ACTIVE, CONFIRMED, IGNORED, DELETED }

enum class CaptureIssueType {
    HIDDEN_CONTENT,
    PERMISSION_UNAVAILABLE,
    PARSE_FAILED,
    UNSUPPORTED_NOTIFICATION,
    DATA_INTEGRITY,
}

enum class RuleChannel { ANY, WECHAT, ALIPAY }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class CycleWindow(
    val id: String,
    val name: String,
    val startDate: Long,
    val endDate: Long,
) {
    fun contains(epochDay: Long): Boolean = epochDay in startDate..endDate
    val days: Int get() = (endDate - startDate + 1L).toInt()
}

data class LedgerTotals(
    val salaryIncome: Long = 0,
    val otherIncome: Long = 0,
    val totalIncome: Long = 0,
    val totalExpense: Long = 0,
    val totalRefund: Long = 0,
    val netExpense: Long = 0,
    val balance: Long = 0,
    val maxSingleExpense: Long = 0,
    val dailyAverageExpense: Long = 0,
    val elapsedDailyAverageExpense: Long? = null,
    val expenseByCategory: Map<String, Long> = emptyMap(),
    val dailyExpense: Map<Long, Long> = emptyMap(),
    val dailyIncome: Map<Long, Long> = emptyMap(),
) {
    companion object {
        val Empty = LedgerTotals()
    }
}

data class RefundAnomaly(
    val originalTransactionId: String,
    val originalAmount: Long,
    val refundedAmount: Long,
)

data class RefundAudit(
    val anomalies: List<RefundAnomaly>,
    val unlinkedRefundIds: List<String>,
)

data class ParsedNotification(
    val channel: PendingChannel,
    val packageName: String,
    val notificationKey: String,
    val postedAt: Long,
    val amount: Long,
    val merchant: String,
    val transactionType: ParsedTransactionType,
    val transactionNumber: String?,
    val recognitionState: RecognitionState = RecognitionState.PARSED,
    val issue: String? = null,
)

sealed interface ParseOutcome {
    data class Transaction(val value: ParsedNotification) : ParseOutcome
    data class Failed(
        val channel: PendingChannel,
        val packageName: String,
        val type: CaptureIssueType,
        val issue: String,
    ) : ParseOutcome
}
