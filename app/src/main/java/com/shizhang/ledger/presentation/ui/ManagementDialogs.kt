package com.shizhang.ledger.presentation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shizhang.ledger.data.local.AccountEntity
import com.shizhang.ledger.data.local.CategoryEntity
import com.shizhang.ledger.data.local.MerchantRuleEntity
import com.shizhang.ledger.domain.model.AccountType
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.RuleChannel
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.presentation.LedgerSnapshot
import java.util.UUID

@Composable
fun AccountEditorDialog(
    initial: AccountEntity?,
    nextSortOrder: Int,
    onDismiss: () -> Unit,
    onSave: (AccountEntity) -> Unit,
) {
    val now = System.currentTimeMillis()
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var type by remember(initial?.id) { mutableStateOf(initial?.type ?: AccountType.CASH) }
    var archived by remember(initial?.id) { mutableStateOf(initial?.isArchived ?: false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增账户" else "编辑账户") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, label = { Text("账户名称") }, singleLine = true)
                DropdownField("账户类型", type, AccountType.entries, { it.label }, { type = it })
                if (initial != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("归档（保留历史账目）", Modifier.weight(1f))
                        Switch(checked = archived, onCheckedChange = { archived = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    AccountEntity(
                        id = initial?.id ?: "account-${UUID.randomUUID()}",
                        name = name,
                        type = type,
                        colorArgb = initial?.colorArgb ?: 0xFF52796F,
                        sortOrder = initial?.sortOrder ?: nextSortOrder,
                        isArchived = archived,
                        createdAt = initial?.createdAt ?: now,
                        updatedAt = now,
                    ),
                )
                onDismiss()
            }, enabled = name.isNotBlank()) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun CategoryEditorDialog(
    initial: CategoryEntity?,
    nextSortOrder: Int,
    fixedKind: CategoryKind? = null,
    onDismiss: () -> Unit,
    onSave: (CategoryEntity) -> Unit,
) {
    val now = System.currentTimeMillis()
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var kind by remember(initial?.id) { mutableStateOf(initial?.kind ?: fixedKind ?: CategoryKind.EXPENSE) }
    var archived by remember(initial?.id) { mutableStateOf(initial?.isArchived ?: false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增类别" else "编辑类别") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, label = { Text("类别名称") }, singleLine = true)
                if (initial == null && fixedKind == null) {
                    DropdownField("适用类型", kind, CategoryKind.entries, { it.label }, { kind = it })
                } else {
                    Text(kind.label)
                }
                if (initial != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("归档（保留历史统计）", Modifier.weight(1f))
                        Switch(checked = archived, onCheckedChange = { archived = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    CategoryEntity(
                        id = initial?.id ?: "category-${UUID.randomUUID()}",
                        name = name,
                        kind = kind,
                        colorArgb = initial?.colorArgb ?: if (kind == CategoryKind.EXPENSE) 0xFFE76F51 else 0xFF2A9D5B,
                        sortOrder = initial?.sortOrder ?: nextSortOrder,
                        isArchived = archived,
                        createdAt = initial?.createdAt ?: now,
                        updatedAt = now,
                    ),
                )
                onDismiss()
            }, enabled = name.isNotBlank()) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun RuleEditorDialog(
    initial: MerchantRuleEntity?,
    snapshot: LedgerSnapshot,
    onDismiss: () -> Unit,
    onSave: (MerchantRuleEntity) -> Unit,
) {
    val now = System.currentTimeMillis()
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var channel by remember(initial?.id) { mutableStateOf(initial?.channel ?: RuleChannel.ANY) }
    var pattern by remember(initial?.id) { mutableStateOf(initial?.merchantPattern.orEmpty()) }
    var targetType by remember(initial?.id) { mutableStateOf(initial?.targetType ?: TransactionType.EXPENSE) }
    var categoryId by remember(initial?.id) { mutableStateOf(initial?.categoryId.orEmpty()) }
    var accountId by remember(initial?.id) { mutableStateOf(initial?.accountId.orEmpty()) }
    var priority by remember(initial?.id) { mutableStateOf((initial?.priority ?: 0).toString()) }
    var enabled by remember(initial?.id) { mutableStateOf(initial?.enabled ?: true) }
    val categories = snapshot.categories.filter { !it.isArchived }
    val accounts = snapshot.accounts.filter { !it.isArchived }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增商户规则" else "编辑商户规则") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("命中后只推荐类别和账户，仍必须由你确认。优先级高的规则先匹配。")
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text("规则名称") }, singleLine = true)
                DropdownField("通知渠道", channel, RuleChannel.entries, { it.label }, { channel = it })
                OutlinedTextField(value = pattern, onValueChange = { pattern = it.take(100) }, label = { Text("商户名称包含") }, singleLine = true)
                DropdownField("建议交易类型", targetType, TransactionType.entries, { it.label }, { targetType = it })
                DropdownField(
                    "推荐类别（可不选）",
                    categoryId,
                    listOf("") + categories.map { it.id },
                    { id -> categories.firstOrNull { it.id == id }?.let { "${it.name} · ${it.kind.label}" } ?: "不推荐类别" },
                    { categoryId = it },
                )
                DropdownField(
                    "推荐账户（可不选）",
                    accountId,
                    listOf("") + accounts.map { it.id },
                    { id -> accounts.firstOrNull { it.id == id }?.name ?: "使用渠道默认账户" },
                    { accountId = it },
                )
                OutlinedTextField(
                    value = priority,
                    onValueChange = { priority = it.filter(Char::isDigit).take(4) },
                    label = { Text("优先级（0–9999）") },
                    singleLine = true,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("启用规则", Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    MerchantRuleEntity(
                        id = initial?.id ?: "rule-${UUID.randomUUID()}",
                        name = name,
                        channel = channel,
                        merchantPattern = pattern,
                        targetType = targetType,
                        categoryId = categoryId.takeIf { it.isNotBlank() },
                        accountId = accountId.takeIf { it.isNotBlank() },
                        priority = priority.toIntOrNull()?.coerceIn(0, 9999) ?: 0,
                        enabled = enabled,
                        createdAt = initial?.createdAt ?: now,
                        updatedAt = now,
                    ),
                )
                onDismiss()
            }, enabled = name.isNotBlank() && pattern.isNotBlank()) { Text("保存规则") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
