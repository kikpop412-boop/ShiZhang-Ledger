package com.shizhang.ledger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {
    @Query("SELECT * FROM cycles ORDER BY startDate DESC, createdAt DESC")
    fun observeCycles(): Flow<List<CycleEntity>>

    @Query("SELECT * FROM cycles ORDER BY startDate ASC")
    suspend fun getCycles(): List<CycleEntity>

    @Query("SELECT * FROM cycles WHERE id = :id")
    suspend fun getCycle(id: String): CycleEntity?

    @Query(
        """
        SELECT * FROM cycles
        WHERE id != :excludeId AND startDate <= :endDate AND endDate >= :startDate
        ORDER BY startDate
        """,
    )
    suspend fun findOverlappingCycles(
        startDate: Long,
        endDate: Long,
        excludeId: String,
    ): List<CycleEntity>

    @Query("SELECT * FROM cycles WHERE startDate <= :epochDay AND endDate >= :epochDay LIMIT 1")
    suspend fun findCycleForDate(epochDay: Long): CycleEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCycle(cycle: CycleEntity)

    @Update
    suspend fun updateCycle(cycle: CycleEntity)

    @Update
    suspend fun updateCycles(cycles: List<CycleEntity>)

    @Query("DELETE FROM cycles WHERE id = :id")
    suspend fun deleteCycle(id: String)

    @Query("SELECT * FROM accounts ORDER BY isArchived, sortOrder, name")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY isArchived, sortOrder, name")
    suspend fun getAccounts(): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAccounts(accounts: List<AccountEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteAccount(id: String)

    @Query("SELECT COUNT(*) FROM ledger_transactions WHERE accountId = :id OR targetAccountId = :id")
    suspend fun accountReferenceCount(id: String): Int

    @Query("SELECT * FROM categories ORDER BY isArchived, kind, sortOrder, name")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY isArchived, kind, sortOrder, name")
    suspend fun getCategories(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCategories(categories: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(category: CategoryEntity)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteCategory(id: String)

    @Query("SELECT COUNT(*) FROM ledger_transactions WHERE categoryId = :id")
    suspend fun categoryReferenceCount(id: String): Int

    @Query("SELECT * FROM ledger_transactions ORDER BY occurredAt DESC, createdAt DESC")
    fun observeTransactions(): Flow<List<LedgerTransactionEntity>>

    @Query("SELECT * FROM ledger_transactions ORDER BY occurredAt DESC, createdAt DESC")
    suspend fun getTransactions(): List<LedgerTransactionEntity>

    @Query("SELECT * FROM ledger_transactions WHERE id = :id")
    suspend fun getTransaction(id: String): LedgerTransactionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransaction(transaction: LedgerTransactionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransactions(transactions: List<LedgerTransactionEntity>)

    @Update
    suspend fun updateTransaction(transaction: LedgerTransactionEntity)

    @Update
    suspend fun updateTransactions(transactions: List<LedgerTransactionEntity>)

    @Query("DELETE FROM ledger_transactions WHERE id = :id")
    suspend fun deleteTransaction(id: String)

    @Query(
        "UPDATE ledger_transactions SET cycleId = NULL, linkedTransactionId = NULL, updatedAt = :now " +
            "WHERE linkedTransactionId = :id",
    )
    suspend fun clearRefundLinks(id: String, now: Long)

    @Query("UPDATE ledger_transactions SET cycleId = NULL WHERE cycleId = :cycleId")
    suspend fun clearCycleAssignments(cycleId: String)

    @Query(
        "UPDATE pending_captures SET ledgerTransactionId = NULL, resolvedAt = :now " +
            "WHERE ledgerTransactionId = :transactionId",
    )
    suspend fun detachPendingTransaction(transactionId: String, now: Long)

    @Query("SELECT * FROM pending_captures ORDER BY status, occurredAt DESC, capturedAt DESC")
    fun observePending(): Flow<List<PendingCaptureEntity>>

    @Query("SELECT * FROM pending_captures ORDER BY status, occurredAt DESC, capturedAt DESC")
    suspend fun getPending(): List<PendingCaptureEntity>

    @Query("SELECT * FROM pending_captures WHERE id = :id")
    suspend fun getPendingCapture(id: String): PendingCaptureEntity?

    @Query("SELECT * FROM pending_captures WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getPendingByFingerprint(fingerprint: String): PendingCaptureEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPending(pending: PendingCaptureEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPendingAll(pending: List<PendingCaptureEntity>)

    @Update
    suspend fun updatePending(pending: PendingCaptureEntity)

    @Query("DELETE FROM pending_captures WHERE id = :id")
    suspend fun deletePending(id: String)

    @Query("SELECT * FROM capture_claims WHERE fingerprint = :fingerprint")
    suspend fun getClaim(fingerprint: String): CaptureClaimEntity?

    @Query("SELECT * FROM capture_claims")
    suspend fun getClaims(): List<CaptureClaimEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertClaim(claim: CaptureClaimEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertClaims(claims: List<CaptureClaimEntity>)

    @Update
    suspend fun updateClaim(claim: CaptureClaimEntity)

    @Query("SELECT * FROM capture_issues ORDER BY occurredAt DESC")
    fun observeIssues(): Flow<List<CaptureIssueEntity>>

    @Query("SELECT * FROM capture_issues ORDER BY occurredAt DESC")
    suspend fun getIssues(): List<CaptureIssueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIssue(issue: CaptureIssueEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIssues(issues: List<CaptureIssueEntity>)

    @Query("UPDATE capture_issues SET acknowledged = 1 WHERE id = :id")
    suspend fun acknowledgeIssue(id: String)

    @Query("DELETE FROM capture_issues WHERE acknowledged = 1 AND occurredAt < :olderThan")
    suspend fun deleteAcknowledgedIssues(olderThan: Long)

    @Query("SELECT * FROM merchant_rules ORDER BY priority DESC, name")
    fun observeRules(): Flow<List<MerchantRuleEntity>>

    @Query("SELECT * FROM merchant_rules ORDER BY priority DESC, name")
    suspend fun getRules(): List<MerchantRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: MerchantRuleEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRules(rules: List<MerchantRuleEntity>)

    @Query("DELETE FROM merchant_rules WHERE id = :id")
    suspend fun deleteRule(id: String)

    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)

    @Query("DELETE FROM app_settings")
    suspend fun deleteSettings()

    @Query("DELETE FROM capture_issues")
    suspend fun deleteIssues()

    @Query("DELETE FROM capture_claims")
    suspend fun deleteClaims()

    @Query("DELETE FROM pending_captures")
    suspend fun deletePendingAll()

    @Query("DELETE FROM ledger_transactions")
    suspend fun deleteTransactions()

    @Query("DELETE FROM merchant_rules")
    suspend fun deleteRules()

    @Query("DELETE FROM cycles")
    suspend fun deleteCycles()

    @Query("DELETE FROM categories")
    suspend fun deleteCategories()

    @Query("DELETE FROM accounts")
    suspend fun deleteAccounts()
}
