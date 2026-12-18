package com.shizhang.ledger.presentation.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shizhang.ledger.data.local.PendingCaptureEntity
import com.shizhang.ledger.domain.Money
import com.shizhang.ledger.domain.model.CaptureIssueType
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingStatus
import com.shizhang.ledger.domain.model.RecognitionState
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.domain.repository.PendingDraft
import com.shizhang.ledger.domain.repository.TransactionDraft
import com.shizhang.ledger.presentation.LedgerSnapshot
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.ui.AmountField
import com.shizhang.ledger.presentation.ui.DateButton
import com.shizhang.ledger.presentation.ui.DropdownField
import com.shizhang.ledger.presentation.ui.EmptyState
import com.shizhang.ledger.presentation.ui.SectionCard
import com.shizhang.ledger.presentation.ui.formatDate
import com.shizhang.ledger.presentation.ui.formatDateTime
import com.shizhang.ledger.presentation.ui.formatMoney
import com.shizhang.ledger.presentation.ui.label
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingScreen(
    snapshot: LedgerSnapshot,
    viewModel: LedgerViewModel,
    notificationAccessGranted: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onReconnectNotificationListener: () -> Unit,
) {
    var statusFilter by remember { mutableStateOf(PendingStatus.PENDING) }
    var selected = remember { mutableStateMapOf<String, Boolean>() }
    var editing by remember { mutableStateOf<PendingCaptureEntity?>(null) }
    val shown = snapshot.pending.filter { it.status == statusFilter }
    val pendingCount = snapshot.pending.count { it.status == PendingStatus.PENDING }
    val displayIssues = snapshot.issues.filter { !it.acknowledged }.take(4)
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("待确认账单", fontWeight = FontWeight.SemiBold)
                    Text("$pendingCount 笔等待确认 · 确认前不改动账本", style = MaterialTheme.typography.labelMedium)
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard(title = "本地通知捕获") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (notificationAccessGranted) "通知访问已授权" else "通知访问未授权", fontWeight = FontWeight.Medium)
                            Text(
                                when {
                                    !notificationAccessGranted -> "需要你在系统页面明确授权；应用无法自行开启"
                                    !snapshot.capture.connected -> "已授权，但系统当前未连接监听服务"
                                    snapshot.settings.captureEnabled -> "正在捕获微信、支付宝的支付通知"
                                    else -> "监听已连接，但捕获开关已关闭"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = snapshot.settings.captureEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.updateSettings({ it.copy(captureEnabled = enabled) })
                            },
                        )
                    }
                    snapshot.capture.lastMessage?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (notificationAccessGranted && !snapshot.capture.connected) {
                            Button(onClick = onReconnectNotificationListener) {
                                Text("重新连接监听")
                            }
                        }
                        TextButton(onClick = onOpenNotificationSettings) {
                            Text(if (notificationAccessGranted) "系统通知访问设置" else "前往系统设置授权")
                        }
                    }
                    Text(
                        "只处理授权且服务连接时出现的支付通知。通知可能被隐藏、合并或因系统限制而漏掉，不能据此获得完整支付流水。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (displayIssues.isNotEmpty()) {
                item {
                    SectionCard(title = "需要处理的识别提示") {
                        displayIssues.forEach { issue ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        when (issue.issueType) {
                                            CaptureIssueType.HIDDEN_CONTENT -> "通知内容被隐藏"
                                            CaptureIssueType.PERMISSION_UNAVAILABLE -> "通知访问不可用"
                                            CaptureIssueType.PARSE_FAILED -> "支付通知解析失败"
                                            CaptureIssueType.UNSUPPORTED_NOTIFICATION -> "无法确认的微信/支付宝通知"
                                            CaptureIssueType.DATA_INTEGRITY -> "数据定期检查发现异常"
                                        },
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(issue.issueCode, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(formatDateTime(issue.occurredAt), style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { viewModel.acknowledgeIssue(issue.id) }) { Text("知道了") }
                            }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PendingStatus.entries.forEach { status ->
                            FilterChip(
                                selected = statusFilter == status,
                                onClick = { statusFilter = status },
                                label = {
                                    Text(
                                        when (status) {
                                            PendingStatus.PENDING -> "待确认 ${snapshot.pending.count { it.status == status }}"
                                            PendingStatus.CONFIRMED -> "已确认 ${snapshot.pending.count { it.status == status }}"
                                            PendingStatus.IGNORED -> "已忽略 ${snapshot.pending.count { it.status == status }}"
                                        },
                                    )
                                },
                            )
                        }
                    }
                    if (statusFilter == PendingStatus.PENDING && shown.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("批量确认仅处理能自动补全类型的记录", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Button(
                                onClick = {
                                    viewModel.confirmPendingSelected(shown.filter { selected[it.id] == true }.map { it.id }.toSet())
                                    selected.clear()
                                },
                                enabled = shown.any { selected[it.id] == true },
                            ) { Text("确认所选") }
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
                item {
                    EmptyState(
                        when (statusFilter) {
                            PendingStatus.PENDING -> "没有等待确认的交易"
                            PendingStatus.CONFIRMED -> "还没有由待确认账单入账的记录"
                            PendingStatus.IGNORED -> "还没有忽略的记录"
                        },
                        "只有你确认之后，通知捕获的交易才会进入正式账本。",
                    )
                }
            }
            items(shown, key = { it.id }) { pending ->
                val date = pending.localDate
                val cycle = snapshot.cycles.firstOrNull { date in it.startDate..it.endDate }
                val category = snapshot.categories.firstOrNull { it.id == pending.recommendedCategoryId }
                val account = snapshot.accounts.firstOrNull { it.id == pending.recommendedAccountId }
                SectionCard(
                    title = pending.merchant.ifBlank { "未识别商户" },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (pending.status == PendingStatus.PENDING) {
                            Checkbox(
                                checked = selected[pending.id] == true,
                                onCheckedChange = { selected[pending.id] = it },
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                pending.amountCents?.let(::formatMoney) ?: "金额未识别",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (pending.amountCents == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                            Text("${pending.channel.label} · ${formatDateTime(pending.occurredAt, pending.timeZoneId)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("识别：${pending.parsedType.label}", fontWeight = FontWeight.Medium)
                    pending.recommendedTransactionType?.let {
                        Text("商户规则建议正式类型：${it.label}")
                    }
                    Text("推荐类别：${category?.name ?: "无，请选择"} · 推荐账户：${account?.name ?: "渠道默认账户"}")
                    Text("将归属：${cycle?.name ?: "未归属周期（交易日期处于空档）"}")
                    if (pending.issue != null) {
                        Text(pending.issue, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                    }
                    if (pending.parsedType == ParsedTransactionType.SALARY) {
                        Text(
                            "这只是疑似工资到账。确认时可决定是否标记为工资收入，拾账不会自动创建或调整周期。",
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (pending.status == PendingStatus.PENDING) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(onClick = { editing = pending }) { Text("修改并确认") }
                            TextButton(onClick = { viewModel.ignorePending(pending.id) }) { Text("忽略") }
                            TextButton(onClick = { viewModel.deletePending(pending.id) }) { Text("删除") }
                        }
                    }
                }
            }
        }
    }
    editing?.let { pending ->
        PendingDecisionDialog(
            pending = pending,
            snapshot = snapshot,
            onDismiss = { editing = null },
            onSavePending = { draft ->
                viewModel.editPending(pending.id, draft)
                editing = null
            },
            onConfirm = { draft, onDone -> viewModel.confirmPending(pending.id, draft, onDone) },
        )
    }
}

@Composable
private fun PendingDecisionDialog(
    pending: PendingCaptureEntity,
    snapshot: LedgerSnapshot,
    onDismiss: () -> Unit,
    onSavePending: (PendingDraft) -> Unit,
    onConfirm: (TransactionDraft, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val zoneId = pending.timeZoneId
    val zone = remember(zoneId) { ZoneId.of(zoneId) }
    var amount by remember(pending.id) { mutableStateOf(pending.amountCents?.let(Money::plain).orEmpty()) }
    var merchant by remember(pending.id) { mutableStateOf(pending.merchant) }
    var occurredAt by remember(pending.id) { mutableStateOf(pending.occurredAt) }
    var parsedType by remember(pending.id) { mutableStateOf(pending.parsedType) }
    var recommendedCategoryId by remember(pending.id) { mutableStateOf(pending.recommendedCategoryId.orEmpty()) }
    var recommendedAccountId by remember(pending.id) { mutableStateOf(pending.recommendedAccountId.orEmpty()) }
    val initialFormalType = pending.recommendedTransactionType ?: when (pending.parsedType) {
        ParsedTransactionType.EXPENSE -> TransactionType.EXPENSE
        ParsedTransactionType.REFUND -> TransactionType.REFUND
        ParsedTransactionType.SALARY, ParsedTransactionType.OTHER_INCOME -> TransactionType.INCOME
        ParsedTransactionType.TRANSFER -> TransactionType.TRANSFER
        ParsedTransactionType.RECHARGE, ParsedTransactionType.UNKNOWN -> null
    }
    var formalType by remember(pending.id) {
        mutableStateOf<TransactionType?>(initialFormalType)
    }
    var incomeKind by remember(pending.id) {
        mutableStateOf(if (pending.parsedType == ParsedTransactionType.SALARY) IncomeKind.SALARY else IncomeKind.OTHER_INCOME)
    }
    var categoryId by remember(pending.id) {
        mutableStateOf(
            snapshot.categories.firstOrNull { it.id == pending.recommendedCategoryId }?.id
                ?: snapshot.categories.firstOrNull { it.kind != CategoryKind.INCOME }?.id.orEmpty(),
        )
    }
    var accountId by remember(pending.id) {
        mutableStateOf(
            pending.recommendedAccountId?.takeIf { id -> snapshot.accounts.any { it.id == id } }
                ?: snapshot.accounts.firstOrNull { !it.isArchived }?.id.orEmpty(),
        )
    }
    var targetAccountId by remember(pending.id) { mutableStateOf("") }
    var linkedId by remember(pending.id) { mutableStateOf("") }
    var error by remember(pending.id) { mutableStateOf<String?>(null) }
    val local = remember(occurredAt) { Instant.ofEpochMilli(occurredAt).atZone(zone) }
    val accountOptions = snapshot.accounts.filter { !it.isArchived || it.id == accountId || it.id == targetAccountId }
    val expenseCategories = snapshot.categories.filter { it.kind == CategoryKind.EXPENSE && !it.isArchived }
    val incomeCategories = snapshot.categories.filter { it.kind == CategoryKind.INCOME && !it.isArchived }
    val categoryOptions = if (formalType == TransactionType.INCOME) incomeCategories else expenseCategories
    val originals = snapshot.transactions.filter { it.transactionType == TransactionType.EXPENSE }
    val owner = snapshot.cycles.firstOrNull { local.toLocalDate().toEpochDay() in it.startDate..it.endDate }
    val cycleCount = snapshot.cycles.count { local.toLocalDate().toEpochDay() in it.startDate..it.endDate }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.94f).imePadding(),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("核对待确认交易", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text("${pending.channel.label} · 识别状态：${pending.recognitionState.name}", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                AmountField(amount, { amount = it; error = null })
                OutlinedTextField(value = merchant, onValueChange = { merchant = it.take(120) }, label = { Text("商户或对方") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton("交易日期", formatDate(local.toLocalDate().toEpochDay()), onClick = {
                        DatePickerDialog(
                            context,
                            { _, year, month, day ->
                                occurredAt = LocalDate.of(year, month + 1, day).atTime(local.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
                            },
                            local.year,
                            local.monthValue - 1,
                            local.dayOfMonth,
                        ).show()
                    })
                    DateButton("交易时间", formatDateTime(occurredAt, zoneId, "HH:mm"), onClick = {
                        TimePickerDialog(
                            context,
                            { _, hour, minute ->
                                occurredAt = local.toLocalDate().atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
                            },
                            local.hour,
                            local.minute,
                            true,
                        ).show()
                    })
                }
                DropdownField("通知识别结果（可修改）", parsedType, ParsedTransactionType.entries, { it.label }, { parsedType = it })
                if (pending.parsedType == ParsedTransactionType.SALARY || parsedType == ParsedTransactionType.SALARY) {
                    Text("请自行确认是否属于工资收入；不会据此创建周期。", color = MaterialTheme.colorScheme.secondary)
                }
                DropdownField(
                    "推荐类别（仅影响建议）",
                    recommendedCategoryId,
                    listOf("") + expenseCategories.map { it.id } + incomeCategories.map { it.id },
                    { id -> snapshot.categories.firstOrNull { it.id == id }?.let { "${it.name} · ${it.kind.label}" } ?: "暂不推荐" },
                    { recommendedCategoryId = it },
                )
                DropdownField(
                    "推荐账户（仅影响建议）",
                    recommendedAccountId,
                    listOf("") + snapshot.accounts.filter { !it.isArchived }.map { it.id },
                    { id -> snapshot.accounts.firstOrNull { it.id == id }?.name ?: "渠道默认账户" },
                    { recommendedAccountId = it },
                )
                SectionCard(title = "确认入账设置") {
                    DropdownField(
                        label = "正式交易类型（必须明确）",
                        selected = formalType,
                        options = TransactionType.entries,
                        optionLabel = { it.label },
                        onSelected = { selected ->
                            formalType = selected
                            if (selected == TransactionType.INCOME) {
                                categoryId = incomeCategories.firstOrNull()?.id.orEmpty()
                            } else if (selected != TransactionType.TRANSFER) {
                                categoryId = expenseCategories.firstOrNull()?.id.orEmpty()
                            }
                            if (selected == TransactionType.TRANSFER) {
                                targetAccountId = snapshot.accounts.firstOrNull { it.id != accountId && !it.isArchived }?.id.orEmpty()
                            }
                        },
                    )
                    if (formalType == TransactionType.INCOME) {
                        DropdownField("收入分类", incomeKind, IncomeKind.entries, { it.label }, { incomeKind = it })
                    }
                    if (formalType != null && formalType != TransactionType.TRANSFER) {
                        DropdownField(
                            "正式类别",
                            snapshot.categories.firstOrNull { it.id == categoryId },
                            categoryOptions,
                            { it.name },
                            { categoryId = it.id },
                        )
                    }
                    DropdownField(
                        if (formalType == TransactionType.TRANSFER) "转出账户" else "入账账户",
                        snapshot.accounts.firstOrNull { it.id == accountId },
                        accountOptions,
                        { it.name },
                        { accountId = it.id },
                    )
                    if (formalType == TransactionType.TRANSFER) {
                        DropdownField(
                            "转入账户",
                            snapshot.accounts.firstOrNull { it.id == targetAccountId },
                            accountOptions.filter { it.id != accountId },
                            { it.name },
                            { targetAccountId = it.id },
                        )
                    }
                    if (formalType == TransactionType.REFUND) {
                        DropdownField(
                            "关联原消费（可选）",
                            linkedId,
                            listOf("") + originals.map { it.id },
                            { id ->
                                originals.firstOrNull { it.id == id }?.let {
                                    "${formatDate(it.localDate)} · ${it.merchant.ifBlank { "未填写商户" }} · ${formatMoney(it.amountCents)}"
                                } ?: "不关联（会提示无法核对）"
                            },
                            { linkedId = it },
                        )
                    }
                }
                Text(
                    when {
                        cycleCount > 1 -> "周期数据存在重叠，请先到周期管理修复"
                        owner == null -> "按当前交易时间：未归属周期（日期处于周期空档）"
                        else -> "按当前交易时间归属：${owner.name}"
                    },
                    color = if (owner == null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = {
                        try {
                            val cents = amount.takeIf { it.isNotBlank() }?.let(Money::parseToCents)
                            onSavePending(
                                PendingDraft(
                                    amountCents = cents,
                                    merchant = merchant.trim(),
                                    occurredAt = occurredAt,
                                    timeZoneId = zoneId,
                                    parsedType = parsedType,
                                    recommendedCategoryId = recommendedCategoryId.takeIf { it.isNotBlank() },
                                    recommendedAccountId = recommendedAccountId.takeIf { it.isNotBlank() },
                                    recognitionState = if (cents == null) RecognitionState.PARTIAL else RecognitionState.NEEDS_REVIEW,
                                ),
                            )
                        } catch (e: IllegalArgumentException) {
                            error = e.message
                        }
                    }) { Text("只保存修改") }
                    Spacer(Modifier.weight(0.05f))
                    Button(onClick = {
                        try {
                            val cents = Money.parseToCents(amount)
                            val selectedType = formalType ?: error("充值或未知交易必须由你明确选择正式交易类型")
                            val draft = TransactionDraft(
                                amountCents = cents,
                                transactionType = selectedType,
                                incomeKind = incomeKind.takeIf { selectedType == TransactionType.INCOME },
                                categoryId = categoryId.takeIf { selectedType != TransactionType.TRANSFER },
                                accountId = accountId,
                                targetAccountId = targetAccountId.takeIf { selectedType == TransactionType.TRANSFER },
                                merchant = merchant.trim(),
                                note = "",
                                occurredAt = occurredAt,
                                timeZoneId = zoneId,
                                linkedTransactionId = linkedId.takeIf { selectedType == TransactionType.REFUND && it.isNotBlank() },
                            )
                            if (draft.accountId.isBlank()) error("请选择入账账户")
                            if (selectedType != TransactionType.TRANSFER && categoryId.isBlank()) error("请选择正式类别")
                            if (selectedType == TransactionType.TRANSFER && targetAccountId.isBlank()) error("请选择不同的转入账户")
                            onConfirm(draft) { onDismiss() }
                        } catch (e: IllegalArgumentException) {
                            error = e.message
                        }
                    }) { Text("确认并入账") }
                }
            }
        }
    }
}
