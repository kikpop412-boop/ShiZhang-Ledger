package com.shizhang.ledger.presentation

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shizhang.ledger.data.backup.BackupManager
import com.shizhang.ledger.data.backup.LegacyBackupImporter
import com.shizhang.ledger.data.backup.LegacyImportPreview
import com.shizhang.ledger.data.backup.LegacyImportResult
import com.shizhang.ledger.data.local.AccountEntity
import com.shizhang.ledger.data.local.AppSettingsEntity
import com.shizhang.ledger.data.local.CaptureIssueEntity
import com.shizhang.ledger.data.local.CategoryEntity
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.data.local.MerchantRuleEntity
import com.shizhang.ledger.data.local.PendingCaptureEntity
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.Money
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.domain.repository.LedgerRepository
import com.shizhang.ledger.domain.repository.CycleClosureResult
import com.shizhang.ledger.domain.repository.PendingDraft
import com.shizhang.ledger.domain.repository.TransactionDraft
import com.shizhang.ledger.service.CaptureRuntime
import com.shizhang.ledger.service.CaptureRuntimeState
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LedgerSnapshot(
    val cycles: List<CycleEntity> = emptyList(),
    val accounts: List<AccountEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val transactions: List<LedgerTransactionEntity> = emptyList(),
    val pending: List<PendingCaptureEntity> = emptyList(),
    val issues: List<CaptureIssueEntity> = emptyList(),
    val rules: List<MerchantRuleEntity> = emptyList(),
    val settings: AppSettingsEntity = AppSettingsEntity(),
    val capture: CaptureRuntimeState = CaptureRuntimeState(),
    val selectedCycleId: String? = null,
)

private data class CorePart(
    val cycles: List<CycleEntity>,
    val accounts: List<AccountEntity>,
    val categories: List<CategoryEntity>,
)

private data class OperationPart(
    val transactions: List<LedgerTransactionEntity>,
    val pending: List<PendingCaptureEntity>,
    val issues: List<CaptureIssueEntity>,
)

private data class ConfigPart(
    val rules: List<MerchantRuleEntity>,
    val settings: AppSettingsEntity?,
    val capture: CaptureRuntimeState,
)

class LedgerViewModel(
    private val repository: LedgerRepository,
    private val backupManager: BackupManager,
    private val legacyBackupImporter: LegacyBackupImporter,
    captureRuntime: CaptureRuntime,
) : ViewModel() {
    private val selectedCycleId = MutableStateFlow<String?>(null)
    private var pendingSelectionId: String? = null
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private val core = combine(
        repository.observeCycles(),
        repository.observeAccounts(),
        repository.observeCategories(),
    ) { cycles, accounts, categories -> CorePart(cycles, accounts, categories) }
    private val operations = combine(
        repository.observeTransactions(),
        repository.observePending(),
        repository.observeIssues(),
    ) { transactions, pending, issues -> OperationPart(transactions, pending, issues) }
    private val config = combine(
        repository.observeRules(),
        repository.observeSettings(),
        captureRuntime.state,
    ) { rules, settings, capture -> ConfigPart(rules, settings, capture) }

    val snapshot: StateFlow<LedgerSnapshot> = combine(
        core,
        operations,
        config,
        selectedCycleId,
    ) { corePart, operationPart, configPart, selected ->
        LedgerSnapshot(
            cycles = corePart.cycles,
            accounts = corePart.accounts,
            categories = corePart.categories,
            transactions = operationPart.transactions,
            pending = operationPart.pending,
            issues = operationPart.issues,
            rules = configPart.rules,
            settings = configPart.settings ?: AppSettingsEntity(),
            capture = configPart.capture,
            selectedCycleId = selected,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerSnapshot())

    init {
        viewModelScope.launch {
            snapshot.collectLatest { state ->
                val pending = pendingSelectionId
                if (pending != null) {
                    if (state.cycles.any { it.id == pending }) {
                        selectedCycleId.value = pending
                        pendingSelectionId = null
                    }
                    return@collectLatest
                }
                val current = state.selectedCycleId
                if (current == null || state.cycles.none { it.id == current }) {
                    val preferred = state.settings.defaultCycleId?.takeIf { id -> state.cycles.any { it.id == id } }
                        ?: state.cycles.firstOrNull { cycle ->
                            val today = LocalDate.now().toEpochDay()
                            today in cycle.startDate..cycle.endDate
                        }?.id
                        ?: state.cycles.firstOrNull()?.id
                    selectedCycleId.value = preferred
                }
            }
        }
    }

    fun selectCycle(id: String?) {
        selectedCycleId.value = id
    }

    fun saveCycle(draft: CycleDraft, onSaved: (String) -> Unit = {}) = action {
        val id = repository.saveCycle(draft, System.currentTimeMillis())
        pendingSelectionId = id
        selectedCycleId.value = id
        onSaved(id)
        _messages.emit(if (draft.id == null) "周期已创建，相关账目已按日期自动归属" else "周期已更新，相关账目已重新归属")
    }

    fun deleteCycle(id: String, onDeleted: () -> Unit = {}) = action {
        repository.deleteCycle(id, System.currentTimeMillis())
        if (selectedCycleId.value == id) selectedCycleId.value = null
        onDeleted()
        _messages.emit("周期已删除；正式账目全部保留，并按剩余周期重新归属")
    }

    fun setDefaultCycle(id: String?) = action {
        repository.setDefaultCycle(id)
        _messages.emit(if (id == null) "已取消首页默认周期" else "已设为首页默认展示周期")
    }

    fun endCycleAndStartNext(
        cycleId: String,
        nextName: String,
        nextEndDate: Long,
        onDone: (CycleClosureResult) -> Unit = {},
    ) = action {
        val result = repository.closeCycleAndStartNext(
            cycleId = cycleId,
            nextName = nextName,
            nextEndDate = nextEndDate,
            todayEpochDay = LocalDate.now().toEpochDay(),
            now = System.currentTimeMillis(),
        )
        pendingSelectionId = result.nextCycleId
        selectedCycleId.value = result.nextCycleId
        onDone(result)
        val carried = when {
            result.carriedBalanceCents > 0 ->
                "上一周期结余 ${Money.format(result.carriedBalanceCents)} 已作为新周期其他收入入账"
            result.carriedBalanceCents < 0 ->
                "上一周期赤字 ${Money.format(-result.carriedBalanceCents)} 已作为新周期支出结转"
            else -> "上一周期结余为零，无需生成结转账目"
        }
        _messages.emit("本周期已结束，已进入“${result.nextCycleName}”；$carried")
    }

    fun saveTransaction(draft: TransactionDraft, id: String?, onSaved: () -> Unit = {}) = action {
        repository.saveTransaction(draft, id, System.currentTimeMillis())
        onSaved()
        _messages.emit(if (id == null) "账目已记入，周期归属已按交易日期计算" else "账目已更新，周期归属已重新计算")
    }

    fun deleteTransaction(id: String, onDeleted: () -> Unit = {}) = action {
        repository.deleteTransaction(id, System.currentTimeMillis())
        onDeleted()
        _messages.emit("账目已删除；原有关联退款已解除关联")
    }

    fun saveAccount(account: AccountEntity) = action {
        repository.saveAccount(account)
        _messages.emit("账户已保存")
    }

    fun deleteAccount(id: String) = action {
        val wasUsed = snapshot.value.accounts.firstOrNull { it.id == id }?.isArchived != true &&
            snapshot.value.transactions.any { it.accountId == id || it.targetAccountId == id }
        repository.deleteAccount(id, System.currentTimeMillis())
        _messages.emit(if (wasUsed) "账户已有历史账目，已改为归档保留" else "账户已删除")
    }

    fun saveCategory(category: CategoryEntity) = action {
        repository.saveCategory(category)
        _messages.emit("类别已保存")
    }

    fun deleteCategory(id: String) = action {
        val wasUsed = snapshot.value.categories.firstOrNull { it.id == id }?.isArchived != true &&
            snapshot.value.transactions.any { it.categoryId == id }
        repository.deleteCategory(id, System.currentTimeMillis())
        _messages.emit(if (wasUsed) "类别已有历史账目，已改为归档保留" else "类别已删除")
    }

    fun saveRule(rule: MerchantRuleEntity) = action {
        repository.saveRule(rule)
        _messages.emit("商户规则已保存；只用于推荐，不会自动确认入账")
    }

    fun deleteRule(id: String) = action {
        repository.deleteRule(id)
        _messages.emit("商户规则已删除")
    }

    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity, success: String? = null) = action {
        repository.updateSettings(transform)
        success?.let { _messages.emit(it) }
    }

    fun acknowledgeIssue(id: String) = action {
        repository.acknowledgeIssue(id)
    }

    fun confirmPending(id: String, draft: TransactionDraft, onDone: () -> Unit = {}) = action {
        repository.confirmPending(id, draft, System.currentTimeMillis())
        onDone()
        _messages.emit("已在同一事务中确认并入账，重复通知不会再次生成账目")
    }

    fun editPending(id: String, draft: PendingDraft) = action {
        repository.editPending(id, draft)
        _messages.emit("待确认信息已修改；尚未写入正式账本")
    }

    fun confirmPendingSelected(ids: Set<String>) = action {
        require(ids.isNotEmpty()) { "请先勾选要确认的记录" }
        val state = snapshot.value
        val drafts = ids.associateWith { id ->
            val pending = state.pending.firstOrNull { it.id == id } ?: error("选中的记录已不存在")
            defaultDraft(state, pending)
        }
        val count = repository.confirmPendingBatch(drafts, System.currentTimeMillis())
        _messages.emit("已原子确认 $count 笔账目；任一失败时本批全部不入账")
    }

    fun ignorePending(id: String) = action {
        repository.ignorePending(id, System.currentTimeMillis())
        _messages.emit("已忽略；同一通知再次出现时不会重新加入待确认")
    }

    fun deletePending(id: String) = action {
        repository.deletePending(id, System.currentTimeMillis())
        _messages.emit("待确认记录已删除；仅保留不可还原通知内容的去重指纹")
    }

    fun exportBackup(uri: Uri) = action {
        backupManager.export(uri)
        _messages.emit("完整 JSON 备份已写入所选文件")
    }

    fun restoreBackup(uri: Uri) = action {
        if (legacyBackupImporter.looksLikeLegacy(uri)) {
            throw IllegalArgumentException("这是旧版网页备份，请点击“导入旧版网页备份”并保留当前账本")
        }
        val summary = backupManager.restore(uri)
        selectedCycleId.value = null
        _messages.emit(
            "恢复完成：${summary.cycles} 个周期、${summary.transactions} 笔正式账目、${summary.pending} 条待确认记录。恢复前副本已保存。",
        )
    }

    fun previewLegacyBackup(uri: Uri, onReady: (LegacyImportPreview) -> Unit) = action {
        onReady(legacyBackupImporter.preview(uri))
    }

    fun importLegacyBackup(
        uri: Uri,
        onDone: (LegacyImportResult) -> Unit = {},
    ) = action {
        val result = legacyBackupImporter.import(uri)
        onDone(result)
        val skipped = if (result.skippedExistingCycles > 0) {
            "；另有 ${result.skippedExistingCycles} 个周期和 ${result.skippedExistingRecords} 笔记录此前已经导入，已跳过"
        } else {
            ""
        }
        _messages.emit(
            "旧版备份导入完成：新增 ${result.addedCycles} 个周期、${result.addedTransactions} 笔正式账目$skipped",
        )
    }

    fun restoreSafetyCopy() = action {
        val summary = backupManager.restoreSafetyCopy()
        selectedCycleId.value = null
        _messages.emit(
            "已恢复上次替换前的数据：${summary.cycles} 个周期、${summary.transactions} 笔正式账目。",
        )
    }

    fun checkIntegrity() = action {
        val problems = repository.integrityProblems()
        _messages.emit(if (problems.isEmpty()) "数据检查通过：周期归属、金额、引用和时区均一致" else "发现 ${problems.size} 个问题：${problems.first()}")
    }

    fun defaultDraft(state: LedgerSnapshot, pending: PendingCaptureEntity): TransactionDraft {
        val amount = pending.amountCents?.takeIf { it > 0 } ?: error("“${pending.merchant}”缺少金额，请先修改")
        val activeAccounts = state.accounts.filterNot { it.isArchived }.ifEmpty { state.accounts }
        val account = pending.recommendedAccountId?.takeIf { id -> state.accounts.any { it.id == id } }
            ?: when (pending.channel) {
                com.shizhang.ledger.domain.model.PendingChannel.WECHAT -> state.settings.wechatAccountId
                com.shizhang.ledger.domain.model.PendingChannel.ALIPAY -> state.settings.alipayAccountId
            }?.takeIf { id -> state.accounts.any { it.id == id } }
            ?: activeAccounts.firstOrNull()?.id
            ?: error("请先创建资金账户")
        val expenseCategories = state.categories.filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }
        val incomeCategories = state.categories.filter { it.kind == CategoryKind.INCOME && !it.isArchived }
        fun recommended(kind: CategoryKind): String? = pending.recommendedCategoryId
            ?.takeIf { id -> state.categories.any { it.id == id && it.kind == kind } }
            ?: state.categories.firstOrNull { it.id == pending.recommendedCategoryId && it.kind == kind }?.id
        val formalType = pending.recommendedTransactionType ?: when (pending.parsedType) {
            ParsedTransactionType.EXPENSE -> TransactionType.EXPENSE
            ParsedTransactionType.REFUND -> TransactionType.REFUND
            ParsedTransactionType.SALARY, ParsedTransactionType.OTHER_INCOME -> TransactionType.INCOME
            ParsedTransactionType.TRANSFER -> TransactionType.TRANSFER
            ParsedTransactionType.RECHARGE, ParsedTransactionType.UNKNOWN -> null
        } ?: error("“${pending.merchant}”是充值或未知交易，请先修改并明确选择正式交易类型")
        return when (formalType) {
            TransactionType.EXPENSE -> TransactionDraft(
                amountCents = amount,
                transactionType = TransactionType.EXPENSE,
                categoryId = recommended(CategoryKind.EXPENSE) ?: expenseCategories.firstOrNull()?.id,
                accountId = account,
                merchant = pending.merchant,
                note = "",
                occurredAt = pending.occurredAt,
                timeZoneId = pending.timeZoneId,
            )
            TransactionType.REFUND -> TransactionDraft(
                amountCents = amount,
                transactionType = TransactionType.REFUND,
                categoryId = recommended(CategoryKind.EXPENSE) ?: expenseCategories.firstOrNull()?.id,
                accountId = account,
                merchant = pending.merchant,
                note = "",
                occurredAt = pending.occurredAt,
                timeZoneId = pending.timeZoneId,
            )
            TransactionType.INCOME -> TransactionDraft(
                amountCents = amount,
                transactionType = TransactionType.INCOME,
                incomeKind = if (pending.parsedType == ParsedTransactionType.SALARY) IncomeKind.SALARY else IncomeKind.OTHER_INCOME,
                categoryId = recommended(CategoryKind.INCOME) ?: incomeCategories.firstOrNull { category ->
                    category.name.contains(if (pending.parsedType == ParsedTransactionType.SALARY) "工资" else "其他")
                }?.id ?: incomeCategories.firstOrNull()?.id,
                accountId = account,
                merchant = pending.merchant,
                note = "",
                occurredAt = pending.occurredAt,
                timeZoneId = pending.timeZoneId,
            )
            TransactionType.TRANSFER -> TransactionDraft(
                amountCents = amount,
                transactionType = TransactionType.TRANSFER,
                accountId = account,
                targetAccountId = activeAccounts.firstOrNull { it.id != account }?.id,
                merchant = pending.merchant,
                note = "",
                occurredAt = pending.occurredAt,
                timeZoneId = pending.timeZoneId,
            )
        }.also {
            if (it.categoryId == null && it.transactionType != TransactionType.TRANSFER) error("请先创建所需类别")
            if (it.targetAccountId == null && it.transactionType == TransactionType.TRANSFER) error("转账至少需要两个账户")
        }
    }

    private fun action(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: IllegalArgumentException) {
                _messages.emit(e.message ?: "输入内容无效")
            } catch (e: IllegalStateException) {
                _messages.emit(e.message ?: "操作无法完成")
            } catch (e: Exception) {
                _messages.emit("操作失败：${e.message ?: "请稍后重试，数据未被部分写入"}")
            }
        }
    }
}
