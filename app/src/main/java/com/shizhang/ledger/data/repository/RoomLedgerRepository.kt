package com.shizhang.ledger.data.repository

import androidx.room.withTransaction
import com.shizhang.ledger.data.local.AccountEntity
import com.shizhang.ledger.data.local.AppSettingsEntity
import com.shizhang.ledger.data.local.CaptureClaimEntity
import com.shizhang.ledger.data.local.CaptureIssueEntity
import com.shizhang.ledger.data.local.CategoryEntity
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.data.local.LedgerDao
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.local.LedgerCategoryPresets
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.data.local.MerchantRuleEntity
import com.shizhang.ledger.data.local.PendingCaptureEntity
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.CycleRules
import com.shizhang.ledger.domain.model.AccountType
import com.shizhang.ledger.domain.model.CaptureIssueType
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.ClaimResolution
import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.ParsedNotification
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import com.shizhang.ledger.domain.model.PendingStatus
import com.shizhang.ledger.domain.model.RecognitionState
import com.shizhang.ledger.domain.model.RuleChannel
import com.shizhang.ledger.domain.model.TransactionSource
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.domain.repository.CaptureWriteResult
import com.shizhang.ledger.domain.repository.CycleClosureResult
import com.shizhang.ledger.domain.repository.LedgerRepository
import com.shizhang.ledger.domain.repository.PendingDraft
import com.shizhang.ledger.domain.repository.TransactionDraft
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

class RoomLedgerRepository(
    private val database: LedgerDatabase,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
) : LedgerRepository {
    private val dao: LedgerDao = database.ledgerDao()

    override fun observeCycles(): Flow<List<CycleEntity>> = dao.observeCycles()
    override fun observeAccounts(): Flow<List<AccountEntity>> = dao.observeAccounts()
    override fun observeCategories(): Flow<List<CategoryEntity>> = dao.observeCategories()
    override fun observeTransactions(): Flow<List<LedgerTransactionEntity>> = dao.observeTransactions()
    override fun observePending(): Flow<List<PendingCaptureEntity>> = dao.observePending()
    override fun observeIssues(): Flow<List<CaptureIssueEntity>> = dao.observeIssues()
    override fun observeRules(): Flow<List<MerchantRuleEntity>> = dao.observeRules()
    override fun observeSettings(): Flow<AppSettingsEntity?> = dao.observeSettings()

    override suspend fun ensureDefaults(now: Long) {
        database.withTransaction {
            if (dao.getAccounts().isEmpty()) {
                dao.insertAccounts(
                    listOf(
                        AccountEntity(DEFAULT_CASH, "现金", AccountType.CASH, 0xFF52796F, 0, createdAt = now, updatedAt = now),
                        AccountEntity(DEFAULT_WECHAT, "微信", AccountType.EWALLET, 0xFF2A9D5B, 1, createdAt = now, updatedAt = now),
                        AccountEntity(DEFAULT_ALIPAY, "支付宝", AccountType.EWALLET, 0xFF1677FF, 2, createdAt = now, updatedAt = now),
                        AccountEntity(DEFAULT_BANK, "银行卡", AccountType.BANK, 0xFFE09F3E, 3, createdAt = now, updatedAt = now),
                    ),
                )
            }
            if (dao.getCategories().isEmpty()) {
                dao.insertCategories(LedgerCategoryPresets.entities(now))
            }
            if (dao.getSettings() == null) {
                dao.upsertSettings(
                    AppSettingsEntity(
                        wechatAccountId = DEFAULT_WECHAT,
                        alipayAccountId = DEFAULT_ALIPAY,
                    ),
                )
            }
        }
    }

    override suspend fun saveCycle(draft: CycleDraft, now: Long): String {
        return database.withTransaction {
            val existing = dao.getCycles()
            CycleRules.validate(
                draft,
                existing.map { CycleWindow(it.id, it.name, it.startDate, it.endDate) },
            )
            val id = draft.id ?: newId()
            val old = draft.id?.let { dao.getCycle(it) }
            if (old?.closedAt != null && (old.startDate != draft.startDate || old.endDate != draft.endDate)) {
                error("已手动结束的周期只能修改名称，不能修改日期，以免已结转结余失真")
            }
            if (
                old?.previousCycleId != null &&
                old.closedAt == null &&
                old.startDate != draft.startDate
            ) {
                error("自动接续周期的开始日期固定为上一周期结束日的次日")
            }
            val entity = if (old == null) {
                CycleEntity(
                    id = id,
                    name = draft.name.trim(),
                    startDate = draft.startDate,
                    endDate = draft.endDate,
                    createdAt = now,
                    updatedAt = now,
                )
            } else {
                old.copy(
                    name = draft.name.trim(),
                    startDate = draft.startDate,
                    endDate = draft.endDate,
                    updatedAt = now,
                )
            }
            if (old == null) dao.insertCycle(entity) else dao.updateCycle(entity)
            val settings = dao.getSettings() ?: AppSettingsEntity()
            if (settings.defaultCycleId == null) dao.upsertSettings(settings.copy(defaultCycleId = id))
            recomputeAssignmentsLocked(now)
            id
        }
    }

    override suspend fun deleteCycle(id: String, now: Long) {
        database.withTransaction {
            dao.clearCycleAssignments(id)
            val remaining = dao.getCycles()
                .filter { it.id != id }
                .map { cycle ->
                    if (cycle.nextCycleId == id || cycle.previousCycleId == id) {
                        cycle.copy(
                            nextCycleId = cycle.nextCycleId.takeUnless { it == id },
                            carryoverTransactionId = if (cycle.nextCycleId == id) null else cycle.carryoverTransactionId,
                            previousCycleId = cycle.previousCycleId.takeUnless { it == id },
                            updatedAt = now,
                        )
                    } else {
                        cycle
                    }
                }
            if (remaining.isNotEmpty()) dao.updateCycles(remaining)
            dao.deleteCycle(id)
            val settings = dao.getSettings()
            if (settings?.defaultCycleId == id) dao.upsertSettings(settings.copy(defaultCycleId = null))
            recomputeAssignmentsLocked(now)
        }
    }

    override suspend fun closeCycleAndStartNext(
        cycleId: String,
        nextName: String,
        nextEndDate: Long,
        todayEpochDay: Long,
        now: Long,
    ): CycleClosureResult = database.withTransaction {
        require(nextName.trim().isNotEmpty()) { "请输入下一周期名称" }
        require(nextName.trim().length <= 40) { "下一周期名称不能超过 40 个字" }
        val current = dao.getCycle(cycleId) ?: error("要结束的周期不存在")
        require(current.closedAt == null) { "这个周期已经手动结束，不会重复结转" }
        require(todayEpochDay in current.startDate..current.endDate) {
            "只能手动结束今天正在进行中的周期"
        }
        val nextStartDate = todayEpochDay + 1L
        val nextId = newId()
        val existing = dao.getCycles()
        val shortenedCurrent = current.copy(
            endDate = todayEpochDay,
            closedAt = now,
            updatedAt = now,
        )
        val adjustedWindows = existing.map {
            if (it.id == cycleId) shortenedCurrent else it
        }.map { CycleWindow(it.id, it.name, it.startDate, it.endDate) }
        CycleRules.validate(
            CycleDraft(
                id = nextId,
                name = nextName.trim(),
                startDate = nextStartDate,
                endDate = nextEndDate,
            ),
            adjustedWindows,
        )
        val next = CycleEntity(
            id = nextId,
            name = nextName.trim(),
            startDate = nextStartDate,
            endDate = nextEndDate,
            createdAt = now,
            updatedAt = now,
            previousCycleId = cycleId,
        )
        dao.updateCycle(shortenedCurrent)
        dao.insertCycle(next)
        recomputeAssignmentsLocked(now)

        val balance = dao.getTransactions()
            .filter { it.cycleId == cycleId }
            .sumOf { row ->
                when (row.transactionType) {
                    TransactionType.INCOME -> row.amountCents
                    TransactionType.EXPENSE -> -row.amountCents
                    TransactionType.REFUND -> row.amountCents
                    TransactionType.TRANSFER -> 0L
                }
            }
        val carryoverId = if (balance == 0L) {
            null
        } else {
            val income = balance > 0
            val categoryId = if (income) CARRYOVER_INCOME_CATEGORY else CARRYOVER_DEFICIT_CATEGORY
            if (dao.getCategories().none { it.id == categoryId }) {
                dao.upsertCategory(
                    CategoryEntity(
                        id = categoryId,
                        name = if (income) "上周期结余" else "上周期赤字",
                        kind = if (income) CategoryKind.INCOME else CategoryKind.EXPENSE,
                        colorArgb = if (income) 0xFF2A9D5B else 0xFFD65C5C,
                        sortOrder = 10_000,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }
            if (dao.getAccounts().none { it.id == CARRYOVER_ACCOUNT_ID }) {
                dao.upsertAccount(
                    AccountEntity(
                        id = CARRYOVER_ACCOUNT_ID,
                        name = "周期结转",
                        type = AccountType.OTHER,
                        colorArgb = 0xFF52796F,
                        sortOrder = 10_000,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }
            val zone = ZoneId.systemDefault()
            val occurredAt = java.time.LocalDate.ofEpochDay(nextStartDate)
                .atTime(12, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
            val generatedCarryoverId = newId()
            dao.insertTransaction(
                LedgerTransactionEntity(
                    id = generatedCarryoverId,
                    amountCents = kotlin.math.abs(balance),
                    transactionType = if (income) TransactionType.INCOME else TransactionType.EXPENSE,
                    incomeKind = if (income) IncomeKind.OTHER_INCOME else null,
                    categoryId = categoryId,
                    accountId = CARRYOVER_ACCOUNT_ID,
                    merchant = if (income) "上周期结余" else "上周期赤字",
                    note = "由“${current.name}”结束结转；来源周期 $cycleId",
                    occurredAt = occurredAt,
                    timeZoneId = zone.id,
                    localDate = nextStartDate,
                    createdAt = now,
                    updatedAt = now,
                    cycleId = nextId,
                    source = TransactionSource.CARRYOVER,
                ),
            )
            generatedCarryoverId
        }
        dao.updateCycle(
            shortenedCurrent.copy(
                nextCycleId = nextId,
                carryoverTransactionId = carryoverId,
            ),
        )
        val settings = dao.getSettings()
        if (settings?.defaultCycleId == cycleId) {
            dao.upsertSettings(settings.copy(defaultCycleId = nextId))
        }
        CycleClosureResult(
            closedCycleId = cycleId,
            nextCycleId = nextId,
            nextCycleName = next.name,
            nextCycleEndDate = nextEndDate,
            carriedBalanceCents = balance,
            carryoverTransactionId = carryoverId,
        )
    }

    override suspend fun setDefaultCycle(id: String?) {
        database.withTransaction {
            if (id != null && dao.getCycle(id) == null) error("要设为默认的周期不存在")
            val settings = dao.getSettings() ?: AppSettingsEntity()
            dao.upsertSettings(settings.copy(defaultCycleId = id))
        }
    }

    private suspend fun recomputeAssignmentsLocked(now: Long) {
        val cycles = dao.getCycles().map { CycleWindow(it.id, it.name, it.startDate, it.endDate) }
        val changed = dao.getTransactions().mapNotNull { row ->
            val owner = CycleRules.ownerOf(row.localDate, cycles)?.id
            if (row.cycleId == owner) null else row.copy(cycleId = owner, updatedAt = now)
        }
        if (changed.isNotEmpty()) dao.updateTransactions(changed)
    }

    override suspend fun saveTransaction(
        draft: TransactionDraft,
        id: String?,
        now: Long,
        source: TransactionSource,
        pendingCaptureId: String?,
    ): String = database.withTransaction {
        saveTransactionLocked(draft, id, now, source, pendingCaptureId)
    }

    private suspend fun saveTransactionLocked(
        draft: TransactionDraft,
        id: String?,
        now: Long,
        source: TransactionSource,
        pendingCaptureId: String?,
    ): String {
        val old = id?.let { dao.getTransaction(it) ?: error("账目不存在或已被删除") }
        validateTransactionDraftLocked(draft, old)
        val transactionId = id ?: newId()
        val all = dao.getTransactions()
        if (old?.transactionType == TransactionType.EXPENSE && draft.transactionType != TransactionType.EXPENSE) {
            if (all.any { it.transactionType == TransactionType.REFUND && it.linkedTransactionId == id }) {
                error("这笔消费有关联退款，请先解除退款关联")
            }
        }
        val date = localDate(draft.occurredAt, draft.timeZoneId)
        val owner = CycleRules.ownerOf(
            date,
            dao.getCycles().map { CycleWindow(it.id, it.name, it.startDate, it.endDate) },
        )?.id
        val entity = LedgerTransactionEntity(
            id = transactionId,
            amountCents = draft.amountCents,
            transactionType = draft.transactionType,
            incomeKind = draft.incomeKind,
            categoryId = draft.categoryId,
            accountId = draft.accountId,
            targetAccountId = draft.targetAccountId,
            merchant = draft.merchant.trim().take(120),
            note = draft.note.trim().take(1000),
            occurredAt = draft.occurredAt,
            timeZoneId = draft.timeZoneId,
            localDate = date,
            createdAt = old?.createdAt ?: now,
            updatedAt = now,
            cycleId = owner,
            source = old?.source ?: source,
            linkedTransactionId = draft.linkedTransactionId,
            pendingCaptureId = old?.pendingCaptureId ?: pendingCaptureId,
        )
        if (old == null) dao.insertTransaction(entity) else dao.updateTransaction(entity)
        return transactionId
    }

    private suspend fun validateTransactionDraftLocked(
        draft: TransactionDraft,
        old: LedgerTransactionEntity?,
    ) {
        require(draft.amountCents > 0) { "金额必须大于 0" }
        require(dao.getAccounts().any { it.id == draft.accountId }) { "请选择存在的账户" }
        require(draft.merchant.length <= 120) { "商户名称不能超过 120 个字" }
        require(draft.note.length <= 1000) { "备注不能超过 1000 个字" }
        localDate(draft.occurredAt, draft.timeZoneId)
        when (draft.transactionType) {
            TransactionType.INCOME -> {
                require(draft.incomeKind != null) { "收入必须区分工资或其他收入" }
                val category = dao.getCategories().firstOrNull { it.id == draft.categoryId }
                require(category?.kind == CategoryKind.INCOME) { "收入必须选择收入类别" }
                require(draft.targetAccountId == null) { "收入不需要目标账户" }
                require(draft.linkedTransactionId == null) { "收入不能关联其他交易" }
            }
            TransactionType.EXPENSE -> {
                require(draft.incomeKind == null) { "支出不能设置收入类型" }
                val category = dao.getCategories().firstOrNull { it.id == draft.categoryId }
                require(category?.kind == CategoryKind.EXPENSE) { "支出必须选择支出类别" }
                require(draft.targetAccountId == null) { "支出不需要目标账户" }
                require(draft.linkedTransactionId == null) { "支出不能作为退款关联项" }
            }
            TransactionType.REFUND -> {
                require(draft.incomeKind == null) { "退款不能设置收入类型" }
                val category = dao.getCategories().firstOrNull { it.id == draft.categoryId }
                require(category?.kind == CategoryKind.EXPENSE) { "退款请选择支出类别或留空后在详情中检查" }
                require(draft.targetAccountId == null) { "退款不需要目标账户" }
                val originalId = draft.linkedTransactionId
                if (originalId != null) {
                    require(originalId != old?.id) { "退款不能关联自身" }
                    val original = dao.getTransaction(originalId)
                    require(original?.transactionType == TransactionType.EXPENSE) { "退款只能关联一笔支出" }
                }
            }
            TransactionType.TRANSFER -> {
                require(draft.incomeKind == null) { "转账不计作收入" }
                require(draft.categoryId == null) { "转账不归入收支类别" }
                require(draft.targetAccountId != null && draft.targetAccountId != draft.accountId) { "转账必须选择不同的转入账户" }
                require(dao.getAccounts().any { it.id == draft.targetAccountId }) { "请选择存在的转入账户" }
                require(draft.linkedTransactionId == null) { "转账不能作为普通收支关联项" }
            }
        }
    }

    override suspend fun deleteTransaction(id: String, now: Long) {
        database.withTransaction {
            if (dao.getTransaction(id) == null) return@withTransaction
            dao.clearRefundLinks(id, now)
            dao.detachPendingTransaction(id, now)
            val cycles = dao.getCycles()
                .filter { it.carryoverTransactionId == id }
                .map { it.copy(carryoverTransactionId = null, updatedAt = now) }
            if (cycles.isNotEmpty()) dao.updateCycles(cycles)
            dao.deleteTransaction(id)
        }
    }

    override suspend fun saveAccount(account: AccountEntity) {
        require(account.name.trim().isNotEmpty()) { "请输入账户名称" }
        require(account.name.trim().length <= 30) { "账户名称不能超过 30 个字" }
        dao.upsertAccount(account.copy(name = account.name.trim()))
    }

    override suspend fun deleteAccount(id: String, now: Long) {
        database.withTransaction {
            val account = dao.getAccounts().firstOrNull { it.id == id } ?: return@withTransaction
            if (dao.accountReferenceCount(id) > 0) {
                dao.upsertAccount(account.copy(isArchived = true, updatedAt = now))
            } else {
                dao.deleteAccount(id)
            }
            val settings = dao.getSettings()
            if (settings != null) {
                dao.upsertSettings(
                    settings.copy(
                        wechatAccountId = settings.wechatAccountId.takeUnless { it == id },
                        alipayAccountId = settings.alipayAccountId.takeUnless { it == id },
                    ),
                )
            }
        }
    }

    override suspend fun saveCategory(category: CategoryEntity) {
        require(category.name.trim().isNotEmpty()) { "请输入类别名称" }
        require(category.name.trim().length <= 30) { "类别名称不能超过 30 个字" }
        dao.upsertCategory(category.copy(name = category.name.trim()))
    }

    override suspend fun deleteCategory(id: String, now: Long) {
        database.withTransaction {
            val category = dao.getCategories().firstOrNull { it.id == id } ?: return@withTransaction
            if (dao.categoryReferenceCount(id) > 0) {
                dao.upsertCategory(category.copy(isArchived = true, updatedAt = now))
            } else {
                dao.deleteCategory(id)
            }
        }
    }

    override suspend fun saveRule(rule: MerchantRuleEntity) {
        require(rule.name.trim().isNotEmpty()) { "请输入规则名称" }
        require(rule.merchantPattern.trim().isNotEmpty()) { "请输入商户匹配文字" }
        require(rule.merchantPattern.trim().length <= 100) { "匹配文字不能超过 100 个字" }
        dao.upsertRule(
            rule.copy(name = rule.name.trim(), merchantPattern = rule.merchantPattern.trim()),
        )
    }

    override suspend fun deleteRule(id: String) = dao.deleteRule(id)

    override suspend fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        database.withTransaction {
            val current = dao.getSettings() ?: AppSettingsEntity()
            dao.upsertSettings(transform(current).copy(id = 1))
        }
    }

    override suspend fun capture(parsed: ParsedNotification, now: Long): CaptureWriteResult {
        return database.withTransaction {
            val fingerprint = fingerprint(parsed)
            val claim = dao.getClaim(fingerprint)
            if (claim != null) {
                dao.updateClaim(claim.copy(lastSeenAt = now))
                val current = claim.pendingCaptureId?.let { dao.getPendingCapture(it) }
                if (
                    claim.resolution == ClaimResolution.ACTIVE &&
                    current != null &&
                    current.status == PendingStatus.PENDING &&
                    !current.userModified
                ) {
                    dao.updatePending(
                        current.copy(
                            amountCents = parsed.amount,
                            merchant = parsed.merchant.ifBlank { current.merchant },
                            parsedType = parsed.transactionType,
                            transactionNumber = parsed.transactionNumber,
                            recognitionState = parsed.recognitionState,
                            issue = parsed.issue,
                            lastSeenAt = now,
                        ),
                    )
                    return@withTransaction CaptureWriteResult.COALESCED
                }
                return@withTransaction CaptureWriteResult.SUPPRESSED
            }
            val date = localDate(parsed.postedAt, ZoneId.systemDefault().id)
            val recommendation = recommendationLocked(parsed, date)
            val normalizedMerchant = normalizeText(parsed.merchant)
            val similarPending = dao.getPending().any { row ->
                row.status == PendingStatus.PENDING &&
                    row.channel == parsed.channel &&
                    row.amountCents == parsed.amount &&
                    normalizedMerchant.isNotBlank() &&
                    normalizeText(row.merchant) == normalizedMerchant &&
                    kotlin.math.abs(row.occurredAt - parsed.postedAt) <= 15L * 60L * 1000L
            }
            val similarLedger = dao.getTransactions().any { row ->
                row.transactionType != TransactionType.TRANSFER &&
                    row.amountCents == parsed.amount &&
                    normalizedMerchant.isNotBlank() &&
                    normalizeText(row.merchant) == normalizedMerchant &&
                    kotlin.math.abs(row.occurredAt - parsed.postedAt) <= 15L * 60L * 1000L
            }
            val duplicateIssue = if (similarPending || similarLedger) {
                "发现同一商户、金额且相差不超过 15 分钟的相似记录；可能是重复通知，也可能是两笔相似交易，请核对后再确认"
            } else {
                parsed.issue
            }
            val pendingId = newId()
            val pending = PendingCaptureEntity(
                id = pendingId,
                channel = parsed.channel,
                packageName = parsed.packageName,
                notificationKey = parsed.notificationKey.take(256),
                fingerprint = fingerprint,
                amountCents = parsed.amount,
                merchant = parsed.merchant.trim().take(120),
                occurredAt = parsed.postedAt,
                timeZoneId = ZoneId.systemDefault().id,
                localDate = date,
                parsedType = parsed.transactionType,
                recommendedTransactionType = recommendation.third,
                transactionNumber = parsed.transactionNumber,
                recognitionState = if (duplicateIssue != null && parsed.recognitionState == RecognitionState.PARSED) {
                    RecognitionState.NEEDS_REVIEW
                } else {
                    parsed.recognitionState
                },
                issue = duplicateIssue,
                recommendedCategoryId = recommendation.first,
                recommendedAccountId = recommendation.second,
                capturedAt = now,
                lastSeenAt = now,
            )
            dao.insertPending(pending)
            dao.insertClaim(
                CaptureClaimEntity(
                    fingerprint = fingerprint,
                    channel = parsed.channel,
                    firstSeenAt = now,
                    lastSeenAt = now,
                    resolution = ClaimResolution.ACTIVE,
                    pendingCaptureId = pendingId,
                    ledgerTransactionId = null,
                ),
            )
            CaptureWriteResult.INSERTED
        }
    }

    private suspend fun recommendationLocked(
        parsed: ParsedNotification,
        epochDay: Long,
    ): Triple<String?, String?, TransactionType?> {
        val settings = dao.getSettings() ?: AppSettingsEntity()
        val channel = if (parsed.channel == PendingChannel.WECHAT) RuleChannel.WECHAT else RuleChannel.ALIPAY
        val normalizedMerchant = normalizeText(parsed.merchant)
        val rule = dao.getRules().firstOrNull {
            it.enabled &&
                (it.channel == RuleChannel.ANY || it.channel == channel) &&
                parsed.merchant.isNotBlank() &&
                normalizeText(parsed.merchant).contains(normalizeText(it.merchantPattern))
        }
        val accountFromRule = rule?.accountId?.takeIf { id -> dao.getAccounts().any { it.id == id && !it.isArchived } }
        val accountFromChannel = if (parsed.channel == PendingChannel.WECHAT) settings.wechatAccountId else settings.alipayAccountId
        val account = accountFromRule ?: accountFromChannel
        val recommendedType = rule?.targetType
        val categoryFromRule = rule?.categoryId?.takeIf { id ->
            dao.getCategories().any { category ->
                category.id == id && !category.isArchived && when (recommendedType) {
                    TransactionType.INCOME -> category.kind == CategoryKind.INCOME
                    TransactionType.EXPENSE, TransactionType.REFUND -> category.kind == CategoryKind.EXPENSE
                    TransactionType.TRANSFER, null -> false
                }
            }
        }
        val categories = dao.getCategories()
        val effectiveParsed = when (recommendedType) {
            TransactionType.INCOME -> if (parsed.transactionType == ParsedTransactionType.SALARY) {
                ParsedTransactionType.SALARY
            } else {
                ParsedTransactionType.OTHER_INCOME
            }
            TransactionType.EXPENSE -> ParsedTransactionType.EXPENSE
            TransactionType.REFUND -> ParsedTransactionType.REFUND
            TransactionType.TRANSFER -> ParsedTransactionType.TRANSFER
            null -> parsed.transactionType
        }
        val fallback = when (effectiveParsed) {
            ParsedTransactionType.SALARY -> categories.firstOrNull { it.kind == CategoryKind.INCOME && it.name.contains("工资") }
                ?: categories.firstOrNull { it.kind == CategoryKind.INCOME }
            ParsedTransactionType.OTHER_INCOME -> categories.lastOrNull { it.kind == CategoryKind.INCOME && it.name.contains("其他") }
                ?: categories.firstOrNull { it.kind == CategoryKind.INCOME }
            ParsedTransactionType.EXPENSE, ParsedTransactionType.REFUND -> categories.firstOrNull { it.kind == CategoryKind.EXPENSE && it.name.contains("其他") }
                ?: categories.firstOrNull { it.kind == CategoryKind.EXPENSE }
            ParsedTransactionType.TRANSFER, ParsedTransactionType.RECHARGE, ParsedTransactionType.UNKNOWN -> null
        }
        // Date is part of the interface to keep rules future-proof; cycle ownership is never persisted on pending rows.
        @Suppress("UNUSED_VARIABLE") val recommendationDate = epochDay
        return Triple(categoryFromRule ?: fallback?.id, account, recommendedType)
    }

    override suspend fun recordIssue(
        channel: PendingChannel?,
        packageName: String,
        type: CaptureIssueType,
        code: String,
        now: Long,
    ) {
        dao.insertIssue(
            CaptureIssueEntity(
                id = newId(),
                channel = channel,
                packageName = packageName.take(160),
                issueType = type,
                issueCode = code.take(160),
                occurredAt = now,
            ),
        )
    }

    override suspend fun acknowledgeIssue(id: String) = dao.acknowledgeIssue(id)

    override suspend fun editPending(id: String, draft: PendingDraft) {
        database.withTransaction {
            val pending = dao.getPendingCapture(id) ?: error("待确认记录不存在")
            require(pending.status == PendingStatus.PENDING) { "这笔记录已经处理" }
            draft.amountCents?.let { require(it > 0) { "金额必须大于 0" } }
            require(draft.merchant.length <= 120) { "商户名称过长" }
            val date = localDate(draft.occurredAt, draft.timeZoneId)
            dao.updatePending(
                pending.copy(
                    amountCents = draft.amountCents,
                    merchant = draft.merchant.trim(),
                    occurredAt = draft.occurredAt,
                    timeZoneId = draft.timeZoneId,
                    localDate = date,
                    parsedType = draft.parsedType,
                    recommendedCategoryId = draft.recommendedCategoryId,
                    recommendedAccountId = draft.recommendedAccountId,
                    recognitionState = draft.recognitionState,
                    issue = if (draft.recognitionState == RecognitionState.NEEDS_REVIEW) pending.issue else null,
                    userModified = true,
                ),
            )
        }
    }

    override suspend fun confirmPending(id: String, draft: TransactionDraft, now: Long): String =
        database.withTransaction {
            confirmPendingLocked(id, draft, now)
        }

    private suspend fun confirmPendingLocked(id: String, draft: TransactionDraft, now: Long): String {
        val pending = dao.getPendingCapture(id) ?: error("待确认记录不存在")
        require(pending.status == PendingStatus.PENDING) { "这笔记录已经处理，不会重复入账" }
        val source = when (pending.channel) {
            PendingChannel.WECHAT -> TransactionSource.WECHAT_NOTIFICATION
            PendingChannel.ALIPAY -> TransactionSource.ALIPAY_NOTIFICATION
        }
        val transactionId = saveTransactionLocked(
            draft = draft,
            id = null,
            now = now,
            source = source,
            pendingCaptureId = pending.id,
        )
        dao.updatePending(
            pending.copy(
                amountCents = draft.amountCents,
                merchant = draft.merchant.trim(),
                occurredAt = draft.occurredAt,
                timeZoneId = draft.timeZoneId,
                localDate = localDate(draft.occurredAt, draft.timeZoneId),
                status = PendingStatus.CONFIRMED,
                ledgerTransactionId = transactionId,
                resolvedAt = now,
                userModified = true,
            ),
        )
        val claim = dao.getClaim(pending.fingerprint)
        if (claim != null) {
            dao.updateClaim(
                claim.copy(
                    resolution = ClaimResolution.CONFIRMED,
                    ledgerTransactionId = transactionId,
                    lastSeenAt = now,
                ),
            )
        }
        return transactionId
    }

    override suspend fun confirmPendingBatch(entries: Map<String, TransactionDraft>, now: Long): Int {
        require(entries.isNotEmpty()) { "请选择要确认的记录" }
        return database.withTransaction {
            entries.entries.forEach { confirmPendingLocked(it.key, it.value, now) }
            entries.size
        }
    }

    override suspend fun ignorePending(id: String, now: Long) {
        database.withTransaction {
            val pending = dao.getPendingCapture(id) ?: return@withTransaction
            if (pending.status != PendingStatus.PENDING) return@withTransaction
            dao.updatePending(pending.copy(status = PendingStatus.IGNORED, resolvedAt = now))
            dao.getClaim(pending.fingerprint)?.let {
                dao.updateClaim(it.copy(resolution = ClaimResolution.IGNORED, lastSeenAt = now))
            }
        }
    }

    override suspend fun deletePending(id: String, now: Long) {
        database.withTransaction {
            val pending = dao.getPendingCapture(id) ?: return@withTransaction
            require(pending.status == PendingStatus.PENDING) { "已确认或已忽略的记录不能从待确认中删除" }
            val claim = dao.getClaim(pending.fingerprint)
            if (claim != null) {
                dao.updateClaim(
                    claim.copy(
                        resolution = ClaimResolution.DELETED,
                        pendingCaptureId = null,
                        lastSeenAt = now,
                    ),
                )
            }
            dao.deletePending(id)
        }
    }

    override suspend fun integrityProblems(): List<String> {
        val problems = mutableListOf<String>()
        val cycles = dao.getCycles()
        cycles.forEach { left ->
            if (left.startDate > left.endDate) problems += "周期“${left.name}”起止日期无效"
            cycles.filter { it.id > left.id }.forEach { right ->
                if (left.startDate <= right.endDate && right.startDate <= left.endDate) {
                    problems += "周期“${left.name}”与“${right.name}”重叠"
                }
            }
        }
        val windows = cycles.map { CycleWindow(it.id, it.name, it.startDate, it.endDate) }
        val cycleMap = cycles.associateBy { it.id }
        val transactions = dao.getTransactions()
        val transactionsById = transactions.associateBy { it.id }
        cycles.forEach { cycle ->
            if (cycle.closedAt == null && (cycle.nextCycleId != null || cycle.carryoverTransactionId != null)) {
                problems += "周期“${cycle.name}”未手动结束，却带有接续或结转信息"
            }
            cycle.nextCycleId?.let { nextId ->
                val next = cycleMap[nextId]
                if (next == null || next.previousCycleId != cycle.id || next.startDate != cycle.endDate + 1L) {
                    problems += "周期“${cycle.name}”与下一周期的接续关系不正确"
                }
            }
            cycle.carryoverTransactionId?.let { transactionId ->
                val carry = transactionsById[transactionId]
                if (carry == null || carry.cycleId != cycle.nextCycleId || carry.source != TransactionSource.CARRYOVER) {
                    problems += "周期“${cycle.name}”的结转账目关联不正确"
                }
            }
        }
        val accounts = dao.getAccounts().map { it.id }.toSet()
        val categories = dao.getCategories().associateBy { it.id }
        transactions.forEach { row ->
            val calculated = try {
                localDate(row.occurredAt, row.timeZoneId)
            } catch (_: Exception) {
                problems += "账目 ${row.id.take(8)} 的时区无效"
                return@forEach
            }
            if (calculated != row.localDate) problems += "账目 ${row.id.take(8)} 的交易日期与时间不一致"
            val owner = CycleRules.ownerOf(row.localDate, windows)?.id
            if (owner != row.cycleId) problems += "账目 ${row.id.take(8)} 的周期归属不正确"
            if (row.accountId !in accounts) problems += "账目 ${row.id.take(8)} 引用了不存在的账户"
            row.targetAccountId?.let { if (it !in accounts) problems += "账目 ${row.id.take(8)} 引用了不存在的转入账户" }
            row.categoryId?.let {
                if (it !in categories) problems += "账目 ${row.id.take(8)} 引用了不存在的类别"
            }
            if (row.amountCents <= 0) problems += "账目 ${row.id.take(8)} 的金额无效"
        }
        val pending = dao.getPending()
        val claims = dao.getClaims().associateBy { it.fingerprint }
        pending.forEach { if (it.fingerprint !in claims) problems += "待确认记录 ${it.id.take(8)} 缺少去重声明" }
        return problems
    }

    private fun localDate(occurredAt: Long, zoneId: String): Long {
        return Instant.ofEpochMilli(occurredAt).atZone(ZoneId.of(zoneId)).toLocalDate().toEpochDay()
    }

    private fun fingerprint(parsed: ParsedNotification): String {
        val zone = ZoneId.systemDefault()
        val local = Instant.ofEpochMilli(parsed.postedAt).atZone(zone)
        val material = if (!parsed.transactionNumber.isNullOrBlank()) {
            listOf(parsed.channel.name, "number", normalizeText(parsed.transactionNumber))
        } else {
            val minute = local.withSecond(0).withNano(0).toInstant().toEpochMilli()
            listOf(
                parsed.channel.name,
                parsed.amount.toString(),
                normalizeText(parsed.merchant),
                minute.toString(),
            )
        }.joinToString("|")
        return sha256(material)
    }

    private fun normalizeText(value: String): String =
        value.lowercase().replace(Regex("""[\s\p{Punct}，。：:；;、（）()\[\]【】]+"""), "")

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        const val DEFAULT_CASH = "default-account-cash"
        const val DEFAULT_WECHAT = "default-account-wechat"
        const val DEFAULT_ALIPAY = "default-account-alipay"
        const val DEFAULT_BANK = "default-account-bank"
        const val CARRYOVER_ACCOUNT_ID = "system-account-carryover"
        const val CARRYOVER_INCOME_CATEGORY = "system-category-carryover-income"
        const val CARRYOVER_DEFICIT_CATEGORY = "system-category-carryover-deficit"
    }
}
