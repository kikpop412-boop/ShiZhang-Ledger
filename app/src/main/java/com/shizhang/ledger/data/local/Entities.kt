package com.shizhang.ledger.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.shizhang.ledger.domain.model.AccountType
import com.shizhang.ledger.domain.model.CaptureIssueType
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.ClaimResolution
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import com.shizhang.ledger.domain.model.PendingStatus
import com.shizhang.ledger.domain.model.RecognitionState
import com.shizhang.ledger.domain.model.RuleChannel
import com.shizhang.ledger.domain.model.ThemeMode
import com.shizhang.ledger.domain.model.TransactionSource
import com.shizhang.ledger.domain.model.TransactionType
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "cycles", indices = [Index("startDate"), Index("endDate")])
data class CycleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val startDate: Long,
    val endDate: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val closedAt: Long? = null,
    val nextCycleId: String? = null,
    val carryoverTransactionId: String? = null,
    val previousCycleId: String? = null,
)

@Serializable
@Entity(tableName = "accounts", indices = [Index("isArchived")])
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: AccountType,
    val colorArgb: Long,
    val sortOrder: Int,
    val isArchived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
@Entity(tableName = "categories", indices = [Index("kind"), Index("isArchived")])
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: CategoryKind,
    val colorArgb: Long,
    val sortOrder: Int,
    val isArchived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
@Entity(
    tableName = "ledger_transactions",
    foreignKeys = [
        ForeignKey(
            entity = CycleEntity::class,
            parentColumns = ["id"],
            childColumns = ["cycleId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("cycleId"),
        Index("categoryId"),
        Index("accountId"),
        Index("occurredAt"),
        Index("localDate"),
        Index("pendingCaptureId", unique = true),
    ],
)
data class LedgerTransactionEntity(
    @PrimaryKey val id: String,
    val amountCents: Long,
    val transactionType: TransactionType,
    val incomeKind: IncomeKind? = null,
    val categoryId: String?,
    val accountId: String,
    val targetAccountId: String? = null,
    val merchant: String,
    val note: String,
    val occurredAt: Long,
    val timeZoneId: String,
    val localDate: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val cycleId: String? = null,
    val source: TransactionSource,
    val linkedTransactionId: String? = null,
    val pendingCaptureId: String? = null,
)

@Serializable
@Entity(
    tableName = "pending_captures",
    indices = [
        Index("status"),
        Index("channel"),
        Index("occurredAt"),
        Index("fingerprint", unique = true),
    ],
)
data class PendingCaptureEntity(
    @PrimaryKey val id: String,
    val channel: PendingChannel,
    val packageName: String,
    val notificationKey: String,
    val fingerprint: String,
    val amountCents: Long?,
    val merchant: String,
    val occurredAt: Long,
    val timeZoneId: String,
    val localDate: Long,
    val parsedType: ParsedTransactionType,
    val recommendedTransactionType: TransactionType? = null,
    val transactionNumber: String?,
    val recognitionState: RecognitionState,
    val issue: String?,
    val recommendedCategoryId: String?,
    val recommendedAccountId: String?,
    val status: PendingStatus = PendingStatus.PENDING,
    val ledgerTransactionId: String? = null,
    val userModified: Boolean = false,
    val capturedAt: Long,
    val lastSeenAt: Long,
    val resolvedAt: Long? = null,
)

@Serializable
@Entity(
    tableName = "capture_claims",
    indices = [Index("pendingCaptureId"), Index("ledgerTransactionId")],
)
data class CaptureClaimEntity(
    @PrimaryKey val fingerprint: String,
    val channel: PendingChannel,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val resolution: ClaimResolution,
    val pendingCaptureId: String?,
    val ledgerTransactionId: String?,
)

@Serializable
@Entity(tableName = "capture_issues", indices = [Index("occurredAt"), Index("issueType")])
data class CaptureIssueEntity(
    @PrimaryKey val id: String,
    val channel: PendingChannel?,
    val packageName: String,
    val issueType: CaptureIssueType,
    val issueCode: String,
    val occurredAt: Long,
    val acknowledged: Boolean = false,
)

@Serializable
@Entity(tableName = "merchant_rules", indices = [Index("enabled"), Index("priority")])
data class MerchantRuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val channel: RuleChannel,
    val merchantPattern: String,
    val targetType: TransactionType,
    val categoryId: String?,
    val accountId: String?,
    val priority: Int,
    val enabled: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val defaultCycleId: String? = null,
    val captureEnabled: Boolean = false,
    val wechatAccountId: String? = null,
    val alipayAccountId: String? = null,
    val lastBackupAt: Long? = null,
    val lastRestoreAt: Long? = null,
)
