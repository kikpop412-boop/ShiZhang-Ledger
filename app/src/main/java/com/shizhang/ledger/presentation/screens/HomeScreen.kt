package com.shizhang.ledger.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.domain.LedgerCalculator
import com.shizhang.ledger.domain.model.LedgerTotals
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.presentation.LedgerSnapshot
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.ui.DropdownField
import com.shizhang.ledger.presentation.ui.CycleClosureDialog
import com.shizhang.ledger.presentation.ui.EmptyState
import com.shizhang.ledger.presentation.ui.MetricCell
import com.shizhang.ledger.presentation.ui.SectionCard
import com.shizhang.ledger.presentation.ui.formatDate
import com.shizhang.ledger.presentation.ui.formatDateTime
import com.shizhang.ledger.presentation.ui.formatMoney
import com.shizhang.ledger.presentation.ui.label
import com.shizhang.ledger.presentation.ui.toView
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    snapshot: LedgerSnapshot,
    viewModel: LedgerViewModel,
    modifier: Modifier = Modifier,
    onManageCycles: () -> Unit,
    onSettings: () -> Unit,
    onOpenPending: () -> Unit,
    onOpenBills: () -> Unit,
) {
    val selected = snapshot.cycles.firstOrNull { it.id == snapshot.selectedCycleId }
    var closingCycle by remember { mutableStateOf<CycleEntity?>(null) }
    val pendingCount = snapshot.pending.count { it.status == com.shizhang.ledger.domain.model.PendingStatus.PENDING }
    val totals = selected?.let {
        LedgerCalculator.totals(
            com.shizhang.ledger.domain.model.CycleWindow(it.id, it.name, it.startDate, it.endDate),
            snapshot.transactions.map { row -> row.toView() },
            LocalDate.now().toEpochDay(),
        )
    } ?: LedgerTotals.Empty

    Column(modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("拾账", fontWeight = FontWeight.Bold)
                    Text("按你定义的周期，看清每一笔", style = MaterialTheme.typography.labelMedium)
                }
            },
            actions = {
                IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, contentDescription = "设置") }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (snapshot.cycles.isEmpty()) {
                item {
                    SectionCard(title = "先定义属于你的记账周期") {
                        Text("周期长度和起止日期完全由你决定，也允许空档。账目按实际交易日期归属，空档内的记录保持未归属。")
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onManageCycles) { Text("创建第一个周期") }
                    }
                }
            } else {
                item {
                    SectionCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("当前查看周期", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (selected != null && snapshot.settings.defaultCycleId == selected.id) {
                                Text("首页默认", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        DropdownField(
                            label = "切换查看周期",
                            selected = selected,
                            options = snapshot.cycles,
                            optionLabel = { "${it.name} · ${formatDate(it.startDate, "MM.dd")}–${formatDate(it.endDate, "MM.dd")}" },
                            onSelected = { viewModel.selectCycle(it.id) },
                        )
                        selected?.let { cycle ->
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "${formatDate(cycle.startDate)} 至 ${formatDate(cycle.endDate)} · 共 ${cycle.endDate - cycle.startDate + 1} 天",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = onManageCycles) { Text("管理 / 修改周期") }
                                if (snapshot.settings.defaultCycleId != cycle.id) {
                                    TextButton(onClick = { viewModel.setDefaultCycle(cycle.id) }) { Text("设为首页默认") }
                                }
                            }
                            when {
                                cycle.closedAt != null -> Text(
                                    "已手动结束，结余结转状态已锁定；仍可修改名称。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                LocalDate.now().toEpochDay() in cycle.startDate..cycle.endDate -> {
                                    Spacer(Modifier.height(4.dp))
                                    Button(
                                        onClick = { closingCycle = cycle },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text("手动结束本周期并进入下一周期") }
                                    Text(
                                        "将在今天结束，下一周期从明天开始；本周期结余会自动结转到新周期。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (pendingCount > 0) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.large)
                                .clickable(onClick = onOpenPending)
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("$pendingCount 笔交易等待确认", fontWeight = FontWeight.SemiBold)
                                Text("通知捕获不会直接写入正式账本", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("去确认", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                item { CycleOverview(totals) }
                item {
                    SectionCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("最近交易", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            TextButton(onClick = onOpenBills) { Text("全部账单") }
                        }
                        val recent = snapshot.transactions.filter { it.cycleId == selected?.id }.take(5)
                        if (recent.isEmpty()) {
                            EmptyState("这个周期还没有账目", "可以手动记一笔，或到待确认页面处理通知捕获的交易。")
                        } else {
                            recent.forEach { row ->
                                TransactionRow(row, snapshot)
                            }
                        }
                    }
                }
                if (snapshot.transactions.any { it.cycleId == null }) {
                    item {
                        SectionCard(title = "未归属周期的账目") {
                            val count = snapshot.transactions.count { it.cycleId == null }
                            val sum = snapshot.transactions.filter { it.cycleId == null && it.transactionType != TransactionType.TRANSFER }.sumOf { it.amountCents }
                            Text("$count 笔账目不在任何现有周期的日期范围内，共 ${formatMoney(sum)}。它们不会被随意归入当前周期；创建覆盖对应日期的周期后会自动归属。")
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = onOpenBills) { Text("查看未归属账单") }
                        }
                    }
                }
            }
        }
    }
    closingCycle?.let { cycle ->
        CycleClosureDialog(
            cycle = cycle,
            snapshot = snapshot,
            onDismiss = { closingCycle = null },
            onConfirm = { name, endDate ->
                viewModel.endCycleAndStartNext(cycle.id, name, endDate) {
                    closingCycle = null
                }
            },
        )
    }
}

@Composable
private fun CycleOverview(totals: LedgerTotals) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionCard {
            MetricCell("周期结余", formatMoney(totals.balance, signed = true), Modifier.fillMaxWidth(), emphasized = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("工资收入", formatMoney(totals.salaryIncome), Modifier.weight(1f))
                MetricCell("其他收入", formatMoney(totals.otherIncome), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("总收入", formatMoney(totals.totalIncome), Modifier.weight(1f))
                MetricCell("总支出", formatMoney(totals.totalExpense), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("退款", formatMoney(totals.totalRefund), Modifier.weight(1f))
                MetricCell("净支出", formatMoney(totals.netExpense), Modifier.weight(1f))
            }
        }
        SectionCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("周期日均支出", formatMoney(totals.dailyAverageExpense), Modifier.weight(1f))
                MetricCell(
                    "截至今日日均",
                    totals.elapsedDailyAverageExpense?.let(::formatMoney) ?: "不适用",
                    Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("最大单笔支出", formatMoney(totals.maxSingleExpense), Modifier.weight(1f))
            }
            Text(
                "周期日均 = 总支出 ÷ 完整周期天数；结余 = 总收入 − 总支出 + 退款。转账不计入收支。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun TransactionRow(row: LedgerTransactionEntity, snapshot: LedgerSnapshot) {
    val category = snapshot.categories.firstOrNull { it.id == row.categoryId }?.name
        ?: if (row.transactionType == TransactionType.TRANSFER) "账户转账" else "未分类"
    val positive = row.transactionType == TransactionType.INCOME || row.transactionType == TransactionType.REFUND
    val sign = when (row.transactionType) {
        TransactionType.INCOME, TransactionType.REFUND -> "+"
        TransactionType.EXPENSE -> "−"
        TransactionType.TRANSFER -> ""
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(40.dp).background(
                if (positive) Color(0xFF2A9D5B).copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(category.take(1), fontWeight = FontWeight.Bold, color = if (positive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.merchant.ifBlank { row.transactionType.label }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$category · ${formatDateTime(row.occurredAt, row.timeZoneId, "MM-dd HH:mm")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                "$sign${formatMoney(row.amountCents)}",
                fontWeight = FontWeight.SemiBold,
                color = if (positive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            if (row.cycleId == null && row.transactionType != TransactionType.TRANSFER) {
                Text("未归属", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}
