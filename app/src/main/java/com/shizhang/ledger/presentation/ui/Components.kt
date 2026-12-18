package com.shizhang.ledger.presentation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shizhang.ledger.domain.Money
import com.shizhang.ledger.domain.LedgerTransactionView
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.domain.model.AccountType
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import com.shizhang.ledger.domain.model.RuleChannel
import com.shizhang.ledger.domain.model.TransactionSource
import com.shizhang.ledger.domain.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val TransactionType.label: String
    get() = when (this) {
        TransactionType.INCOME -> "收入"
        TransactionType.EXPENSE -> "支出"
        TransactionType.REFUND -> "退款"
        TransactionType.TRANSFER -> "转账"
    }

val IncomeKind.label: String
    get() = if (this == IncomeKind.SALARY) "工资收入" else "其他收入"

val AccountType.label: String
    get() = when (this) {
        AccountType.CASH -> "现金"
        AccountType.BANK -> "银行账户"
        AccountType.CARD -> "银行卡"
        AccountType.EWALLET -> "电子钱包"
        AccountType.OTHER -> "其他账户"
    }

val CategoryKind.label: String
    get() = if (this == CategoryKind.EXPENSE) "支出类别" else "收入类别"

val PendingChannel.label: String
    get() = if (this == PendingChannel.WECHAT) "微信" else "支付宝"

val ParsedTransactionType.label: String
    get() = when (this) {
        ParsedTransactionType.EXPENSE -> "普通消费"
        ParsedTransactionType.OTHER_INCOME -> "其他收入"
        ParsedTransactionType.SALARY -> "疑似工资到账"
        ParsedTransactionType.REFUND -> "退款"
        ParsedTransactionType.TRANSFER -> "转账"
        ParsedTransactionType.RECHARGE -> "充值（需明确归类）"
        ParsedTransactionType.UNKNOWN -> "未知交易"
    }

val TransactionSource.label: String
    get() = when (this) {
        TransactionSource.MANUAL -> "手动记账"
        TransactionSource.WECHAT_NOTIFICATION -> "微信通知确认"
        TransactionSource.ALIPAY_NOTIFICATION -> "支付宝通知确认"
        TransactionSource.CARRYOVER -> "周期结余结转"
    }

val RuleChannel.label: String
    get() = when (this) {
        RuleChannel.ANY -> "任意渠道"
        RuleChannel.WECHAT -> "仅微信"
        RuleChannel.ALIPAY -> "仅支付宝"
    }

fun formatMoney(cents: Long, signed: Boolean = false): String {
    val prefix = if (signed && cents > 0) "+" else ""
    return prefix + Money.format(cents)
}

fun LedgerTransactionEntity.toView(): LedgerTransactionView = LedgerTransactionView(
    id = id,
    amountCents = amountCents,
    transactionType = transactionType,
    incomeKind = incomeKind,
    categoryId = categoryId,
    localDate = localDate,
    cycleId = cycleId,
    linkedTransactionId = linkedTransactionId,
)

fun formatDate(epochDay: Long, pattern: String = "yyyy-MM-dd"): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern(pattern))

fun formatDateTime(millis: Long, zoneId: String = ZoneId.systemDefault().id, pattern: String = "yyyy-MM-dd HH:mm"): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.of(zoneId)).format(DateTimeFormatter.ofPattern(pattern))

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
            }
            content()
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun StatusPill(text: String, color: Color = MaterialTheme.colorScheme.primaryContainer) {
    Text(
        text = text,
        modifier = Modifier
            .background(color, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        maxLines = 1,
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (destructive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> DropdownField(
    label: String,
    selected: T?,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = selected?.let(optionLabel).orEmpty(),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
fun DateButton(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Column(horizontalAlignment = Alignment.Start) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun AmountField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "金额（人民币元）",
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            var dots = 0
            val filtered = raw.filter { ch ->
                if (ch == '.') {
                    dots++
                    dots <= 1
                } else {
                    ch.isDigit()
                }
            }
            onValueChange(filtered)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        prefix = { Text("¥ ") },
        modifier = modifier,
    )
}

@Composable
fun MetricCell(label: String, value: String, modifier: Modifier = Modifier, emphasized: Boolean = false) {
    Column(modifier = modifier.padding(vertical = 4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontSize = 12.sp,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontSize = if (emphasized) 25.sp else 16.sp,
            lineHeight = if (emphasized) 31.sp else 21.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (emphasized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
