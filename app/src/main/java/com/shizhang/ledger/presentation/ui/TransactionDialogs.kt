package com.shizhang.ledger.presentation.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.CycleRules
import com.shizhang.ledger.domain.Money
import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.domain.repository.TransactionDraft
import com.shizhang.ledger.presentation.LedgerSnapshot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun TransactionEditorDialog(
    initial: LedgerTransactionEntity?,
    snapshot: LedgerSnapshot,
    onDismiss: () -> Unit,
    onSave: (TransactionDraft, () -> Unit) -> Unit,
    onDelete: ((() -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current
    val zoneId = remember(initial?.id) { initial?.timeZoneId ?: ZoneId.systemDefault().id }
    val zone = remember(zoneId) { ZoneId.of(zoneId) }
    val defaultAccount = snapshot.transactions.firstOrNull { false }?.accountId
        ?: snapshot.settings.wechatAccountId
        ?: snapshot.accounts.firstOrNull { !it.isArchived }?.id.orEmpty()
    var amount by remember(initial?.id) { mutableStateOf(initial?.let { Money.plain(it.amountCents) } ?: "") }
    var type by remember(initial?.id) { mutableStateOf(initial?.transactionType ?: TransactionType.EXPENSE) }
    var incomeKind by remember(initial?.id) { mutableStateOf(initial?.incomeKind ?: IncomeKind.OTHER_INCOME) }
    var categoryId by remember(initial?.id) {
        mutableStateOf(
            initial?.categoryId
                ?: snapshot.categories.firstOrNull { it.kind == com.shizhang.ledger.domain.model.CategoryKind.EXPENSE }?.id,
        )
    }
    var accountId by remember(initial?.id) { mutableStateOf(initial?.accountId ?: defaultAccount) }
    var targetAccountId by remember(initial?.id) { mutableStateOf(initial?.targetAccountId.orEmpty()) }
    var linkedId by remember(initial?.id) { mutableStateOf(initial?.linkedTransactionId.orEmpty()) }
    var merchant by remember(initial?.id) { mutableStateOf(initial?.merchant.orEmpty()) }
    var note by remember(initial?.id) { mutableStateOf(initial?.note.orEmpty()) }
    var occurredAt by remember(initial?.id) { mutableStateOf(initial?.occurredAt ?: System.currentTimeMillis()) }
    var error by remember(initial?.id) { mutableStateOf<String?>(null) }
    var askDelete by remember(initial?.id) { mutableStateOf(false) }

    val local = remember(occurredAt, zoneId) { Instant.ofEpochMilli(occurredAt).atZone(zone) }
    val categoryOptions = snapshot.categories.filter {
        it.kind == (if (type == TransactionType.INCOME) com.shizhang.ledger.domain.model.CategoryKind.INCOME else com.shizhang.ledger.domain.model.CategoryKind.EXPENSE) &&
            (!it.isArchived || it.id == categoryId)
    }
    val accountOptions = snapshot.accounts.filter { !it.isArchived || it.id == accountId || it.id == targetAccountId }
    val originalOptions = snapshot.transactions.filter { it.transactionType == TransactionType.EXPENSE && it.id != initial?.id }
    val owner = snapshot.cycles.firstOrNull { local.toLocalDate().toEpochDay() in it.startDate..it.endDate }
    val overlapping = snapshot.cycles.count { local.toLocalDate().toEpochDay() in it.startDate..it.endDate } > 1

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.94f).imePadding(),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        if (initial == null) "新增账目" else "编辑账目",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                AmountField(amount, { amount = it; error = null }, Modifier.fillMaxWidth())
                DropdownField("交易类型", type, TransactionType.entries, { it.label }, {
                    type = it
                    categoryId = snapshot.categories.firstOrNull { category ->
                        category.kind == if (it == TransactionType.INCOME) com.shizhang.ledger.domain.model.CategoryKind.INCOME else com.shizhang.ledger.domain.model.CategoryKind.EXPENSE
                    }?.id
                    if (it == TransactionType.TRANSFER) {
                        targetAccountId = snapshot.accounts.firstOrNull { account -> account.id != accountId && !account.isArchived }?.id.orEmpty()
                    } else {
                        targetAccountId = ""
                    }
                    if (it != TransactionType.REFUND) linkedId = ""
                })
                if (type == TransactionType.INCOME) {
                    DropdownField("收入分类", incomeKind, IncomeKind.entries, { it.label }, { incomeKind = it })
                }
                if (type != TransactionType.TRANSFER) {
                    DropdownField(
                        if (type == TransactionType.REFUND) "退款类别" else "类别",
                        snapshot.categories.firstOrNull { it.id == categoryId },
                        categoryOptions,
                        { "${it.name}${if (it.isArchived) "（已归档）" else ""}" },
                        { categoryId = it.id },
                    )
                }
                DropdownField(
                    if (type == TransactionType.TRANSFER) "转出账户" else "资金账户",
                    snapshot.accounts.firstOrNull { it.id == accountId },
                    accountOptions,
                    { "${it.name} · ${it.type.label}${if (it.isArchived) "（已归档）" else ""}" },
                    { accountId = it.id },
                )
                if (type == TransactionType.TRANSFER) {
                    DropdownField(
                        "转入账户",
                        snapshot.accounts.firstOrNull { it.id == targetAccountId },
                        accountOptions.filter { it.id != accountId },
                        { "${it.name} · ${it.type.label}${if (it.isArchived) "（已归档）" else ""}" },
                        { targetAccountId = it.id },
                    )
                }
                if (type == TransactionType.REFUND) {
                    val linkOptions = listOf("") + originalOptions.map { it.id }
                    DropdownField(
                        "关联原消费（可选）",
                        linkedId,
                        linkOptions,
                        { id ->
                            if (id.isBlank()) "不关联（将提示无法自动核对）"
                            else originalOptions.firstOrNull { it.id == id }?.let {
                                "${formatDate(it.localDate)} · ${it.merchant.ifBlank { "未填写商户" }} · ${formatMoney(it.amountCents)}"
                            } ?: "不关联"
                        },
                        { linkedId = it },
                    )
                }
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it.take(120) },
                    label = { Text("商户或对方") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton(
                        "交易日期",
                        formatDate(local.toLocalDate().toEpochDay()),
                        onClick = {
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    val time = local.toLocalTime()
                                    occurredAt = LocalDate.of(year, month + 1, day).atTime(time).atZone(zone).toInstant().toEpochMilli()
                                },
                                local.year,
                                local.monthValue - 1,
                                local.dayOfMonth,
                            ).show()
                        },
                    )
                    DateButton(
                        "交易时间",
                        formatDateTime(occurredAt, zoneId, "HH:mm"),
                        onClick = {
                            TimePickerDialog(
                                context,
                                { _, hour, minute ->
                                    occurredAt = local.toLocalDate().atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
                                },
                                local.hour,
                                local.minute,
                                true,
                            ).show()
                        },
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(1000) },
                    label = { Text("备注（可选）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    when {
                        overlapping -> "数据中存在重叠周期，无法确定归属，请先修复周期"
                        owner == null -> "该时间所在日期不在任何周期内，保存后将标记为“未归属周期”"
                        else -> "保存后归属：${owner.name}（${formatDate(owner.startDate)} 至 ${formatDate(owner.endDate)}）"
                    },
                    color = if (owner == null || overlapping) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (initial != null && onDelete != null) {
                        OutlinedButton(
                            onClick = { askDelete = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("删除") }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        try {
                            val cents = Money.parseToCents(amount)
                            val draft = TransactionDraft(
                                amountCents = cents,
                                transactionType = type,
                                incomeKind = incomeKind.takeIf { type == TransactionType.INCOME },
                                categoryId = categoryId.takeIf { type != TransactionType.TRANSFER },
                                accountId = accountId,
                                targetAccountId = targetAccountId.takeIf { type == TransactionType.TRANSFER },
                                merchant = merchant.trim(),
                                note = note.trim(),
                                occurredAt = occurredAt,
                                timeZoneId = zoneId,
                                linkedTransactionId = linkedId.takeIf { type == TransactionType.REFUND && it.isNotBlank() },
                            )
                            if (draft.accountId.isBlank()) error("请选择资金账户")
                            if (type != TransactionType.TRANSFER && categoryId.isNullOrBlank()) error("请选择类别")
                            if (type == TransactionType.TRANSFER && targetAccountId.isBlank()) error("请选择转入账户")
                            onSave(draft) { onDismiss() }
                        } catch (e: IllegalArgumentException) {
                            error = e.message
                        }
                    }) { Text(if (initial == null) "记入账本" else "保存修改") }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    if (askDelete && onDelete != null) {
        ConfirmDialog(
            title = "删除这笔账目？",
            text = "账目会永久删除，指向它的退款关联会解除；已经关联的来源记录不会再次创建账目。",
            confirmLabel = "删除账目",
            destructive = true,
            onDismiss = { askDelete = false },
            onConfirm = {
                askDelete = false
                onDelete { onDismiss() }
            },
        )
    }
}

@Composable
fun CycleEditorDialog(
    initial: com.shizhang.ledger.data.local.CycleEntity?,
    snapshot: LedgerSnapshot,
    onDismiss: () -> Unit,
    onSave: (CycleDraft, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now().toEpochDay()
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var start by remember(initial?.id) { mutableStateOf(initial?.startDate ?: today) }
    var end by remember(initial?.id) { mutableStateOf(initial?.endDate ?: today) }
    var error by remember(initial?.id) { mutableStateOf<String?>(null) }

    fun pickDate(current: Long, onPicked: (Long) -> Unit) {
        val date = LocalDate.ofEpochDay(current)
        DatePickerDialog(
            context,
            { _, year, month, day -> onPicked(LocalDate.of(year, month + 1, day).toEpochDay()) },
            date.year,
            date.monthValue - 1,
            date.dayOfMonth,
        ).show()
    }

    val draft = CycleDraft(initial?.id, name.trim(), start, end)
    val windows = snapshot.cycles.map { CycleWindow(it.id, it.name, it.startDate, it.endDate) }
    val valid = runCatching {
        CycleRules.validate(draft, windows)
    }
    val closedDatesLocked = initial?.closedAt != null
    val autoContinuationStartLocked = initial?.previousCycleId != null && initial.closedAt == null
    val preview = valid.getOrNull()?.let { after ->
        val previewId = initial?.id ?: "preview"
        val newWindows = after.map { if (it.id == "preview") it.copy(id = previewId) else it }
        var gained = 0
        var lost = 0
        snapshot.transactions.forEach { tx ->
            val newOwner = CycleRules.ownerOf(tx.localDate, newWindows)?.id
            if (newOwner == previewId && tx.cycleId != previewId) gained++
            if (tx.cycleId == previewId && newOwner != previewId) lost++
        }
        gained to lost
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).imePadding(),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (initial == null) "创建自由周期" else "修改周期",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "开始和结束日期都计入周期。长度不限，也可以与其他周期之间留有空档。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40); error = null },
                    label = { Text("周期名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton(
                        "开始日期（含）",
                        formatDate(start),
                        { pickDate(start) { start = it; error = null } },
                        Modifier.weight(1f),
                        enabled = !closedDatesLocked && !autoContinuationStartLocked,
                    )
                    DateButton(
                        "结束日期（含）",
                        formatDate(end),
                        { pickDate(end) { end = it; error = null } },
                        Modifier.weight(1f),
                        enabled = !closedDatesLocked,
                    )
                }
                if (closedDatesLocked) {
                    Text(
                        "已手动结束的周期已锁定日期和结转结果，只能修改名称。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (autoContinuationStartLocked) {
                    Text(
                        "自动接续周期的开始日固定为上一周期结束日的次日，可以调整结束日。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (start <= end) "共 ${end - start + 1} 天" else "结束日期早于开始日期",
                    color = if (start <= end) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                if (preview != null) {
                    Text(
                        "保存影响：${preview.first} 笔未归属或原属其他日期的账目将归入本周期，${preview.second} 笔将离开本周期。离开的账目会按其他周期或空档重新计算。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val shownError = error ?: name.takeIf { it.isNotBlank() }?.let { valid.exceptionOrNull()?.message }
                shownError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.weight(0.05f))
                    Button(onClick = {
                        try {
                            CycleRules.validate(draft, windows)
                            onSave(draft) { onDismiss() }
                        } catch (e: IllegalArgumentException) {
                            error = e.message
                        }
                    }) { Text(if (initial == null) "创建周期" else "保存并重新归属") }
                }
            }
        }
    }
}
