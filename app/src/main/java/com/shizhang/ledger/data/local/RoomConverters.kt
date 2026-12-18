package com.shizhang.ledger.data.local

import androidx.room.TypeConverter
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

class RoomConverters {
    @TypeConverter fun transactionType(value: TransactionType): String = value.name
    @TypeConverter fun transactionType(value: String): TransactionType = TransactionType.valueOf(value)
    @TypeConverter fun incomeKind(value: IncomeKind?): String? = value?.name
    @TypeConverter fun incomeKind(value: String?): IncomeKind? = value?.let(IncomeKind::valueOf)
    @TypeConverter fun source(value: TransactionSource): String = value.name
    @TypeConverter fun source(value: String): TransactionSource = TransactionSource.valueOf(value)
    @TypeConverter fun accountType(value: AccountType): String = value.name
    @TypeConverter fun accountType(value: String): AccountType = AccountType.valueOf(value)
    @TypeConverter fun categoryKind(value: CategoryKind): String = value.name
    @TypeConverter fun categoryKind(value: String): CategoryKind = CategoryKind.valueOf(value)
    @TypeConverter fun channel(value: PendingChannel): String = value.name
    @TypeConverter fun channel(value: String): PendingChannel = PendingChannel.valueOf(value)
    @TypeConverter fun parsedType(value: ParsedTransactionType): String = value.name
    @TypeConverter fun parsedType(value: String): ParsedTransactionType = ParsedTransactionType.valueOf(value)
    @TypeConverter fun recognition(value: RecognitionState): String = value.name
    @TypeConverter fun recognition(value: String): RecognitionState = RecognitionState.valueOf(value)
    @TypeConverter fun pendingStatus(value: PendingStatus): String = value.name
    @TypeConverter fun pendingStatus(value: String): PendingStatus = PendingStatus.valueOf(value)
    @TypeConverter fun claimResolution(value: ClaimResolution): String = value.name
    @TypeConverter fun claimResolution(value: String): ClaimResolution = ClaimResolution.valueOf(value)
    @TypeConverter fun issueType(value: CaptureIssueType): String = value.name
    @TypeConverter fun issueType(value: String): CaptureIssueType = CaptureIssueType.valueOf(value)
    @TypeConverter fun ruleChannel(value: RuleChannel): String = value.name
    @TypeConverter fun ruleChannel(value: String): RuleChannel = RuleChannel.valueOf(value)
    @TypeConverter fun theme(value: ThemeMode): String = value.name
    @TypeConverter fun theme(value: String): ThemeMode = ThemeMode.valueOf(value)
}
