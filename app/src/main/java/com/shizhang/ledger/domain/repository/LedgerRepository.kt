package com.shizhang.ledger.domain.repository

import com.shizhang.ledger.data.local.AccountEntity
import com.shizhang.ledger.data.local.AppSettingsEntity
import com.shizhang.ledger.data.local.CaptureIssueEntity
import com.shizhang.ledger.data.local.CategoryEntity
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.data.local.MerchantRuleEntity
import com.shizhang.ledger.data.local.PendingCaptureEntity
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.model.CaptureIssueType
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.ParsedNotification
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import com.shizhang.ledger.domain.model.RecognitionState
import com.shizhang.ledger.domain.model.TransactionSource
import com.shizhang.ledger.domain.model.TransactionType
import kotlinx.coroutines.flow.Flow

data class TransactionDraft(
    val amountCents: Long,
    val transactionType: TransactionType,
    val incomeKind: IncomeKind? = null,
    val categoryId: String? = null,
    val accountId: String,
    val targetAccountId: String? = null,
    val merchant: String,
    val note: String,
    val occurredAt: Long,
    val timeZoneId: String,
    val linkedTransactionId: String? = null,
)

data class PendingDraft(
    val amountCents: Long?,
    val merchant: String,
    val occurredAt: Long,
    val timeZoneId: String,
    val parsedType: ParsedTransactionType,
    val recommendedCategoryId: String?,
    val recommendedAccountId: String?,
    val recognitionState: RecognitionState = RecognitionState.NEEDS_REVIEW,
)

enum class CaptureWriteResult { INSERTED, COALESCED, SUPPRESSED }

data class CycleClosureResult(
    val closedCycleId: String,
    val nextCycleId: String,
    val nextCycleName: String,
    val nextCycleEndDate: Long,
    val carriedBalanceCents: Long,
    val carryoverTransactionId: String?,
)

interface LedgerRepository {
    fun observeCycles(): Flow<List<CycleEntity>>
    fun observeAccounts(): Flow<List<AccountEntity>>
    fun observeCategories(): Flow<List<CategoryEntity>>
    fun observeTransactions(): Flow<List<LedgerTransactionEntity>>
    fun observePending(): Flow<List<PendingCaptureEntity>>
    fun observeIssues(): Flow<List<CaptureIssueEntity>>
    fun observeRules(): Flow<List<MerchantRuleEntity>>
    fun observeSettings(): Flow<AppSettingsEntity?>

    suspend fun ensureDefaults(now: Long)
    suspend fun saveCycle(draft: CycleDraft, now: Long): String
    suspend fun deleteCycle(id: String, now: Long)
    suspend fun closeCycleAndStartNext(
        cycleId: String,
        nextName: String,
        nextEndDate: Long,
        todayEpochDay: Long,
        now: Long,
    ): CycleClosureResult
    suspend fun setDefaultCycle(id: String?)
    suspend fun saveTransaction(
        draft: TransactionDraft,
        id: String?,
        now: Long,
        source: TransactionSource = TransactionSource.MANUAL,
        pendingCaptureId: String? = null,
    ): String
    suspend fun deleteTransaction(id: String, now: Long)
    suspend fun saveAccount(account: AccountEntity)
    suspend fun deleteAccount(id: String, now: Long)
    suspend fun saveCategory(category: CategoryEntity)
    suspend fun deleteCategory(id: String, now: Long)
    suspend fun saveRule(rule: MerchantRuleEntity)
    suspend fun deleteRule(id: String)
    suspend fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity)
    suspend fun capture(parsed: ParsedNotification, now: Long): CaptureWriteResult
    suspend fun recordIssue(
        channel: PendingChannel?,
        packageName: String,
        type: CaptureIssueType,
        code: String,
        now: Long,
    )
    suspend fun acknowledgeIssue(id: String)
    suspend fun editPending(id: String, draft: PendingDraft)
    suspend fun confirmPending(id: String, draft: TransactionDraft, now: Long): String
    suspend fun confirmPendingBatch(entries: Map<String, TransactionDraft>, now: Long): Int
    suspend fun ignorePending(id: String, now: Long)
    suspend fun deletePending(id: String, now: Long)
    suspend fun integrityProblems(): List<String>
}
