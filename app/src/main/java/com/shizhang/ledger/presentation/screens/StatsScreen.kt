package com.shizhang.ledger.presentation.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.domain.LedgerCalculator
import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.LedgerTotals
import com.shizhang.ledger.presentation.LedgerSnapshot
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.ui.DropdownField
import com.shizhang.ledger.presentation.ui.EmptyState
import com.shizhang.ledger.presentation.ui.MetricCell
import com.shizhang.ledger.presentation.ui.SectionCard
import com.shizhang.ledger.presentation.ui.formatDate
import com.shizhang.ledger.presentation.ui.formatMoney
import com.shizhang.ledger.presentation.ui.toView
import java.time.LocalDate
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(snapshot: LedgerSnapshot, viewModel: LedgerViewModel) {
    val selected = snapshot.cycles.firstOrNull { it.id == snapshot.selectedCycleId }
    val views = snapshot.transactions.map { it.toView() }
    val totals = selected?.let {
        LedgerCalculator.totals(CycleWindow(it.id, it.name, it.startDate, it.endDate), views, LocalDate.now().toEpochDay())
    } ?: LedgerTotals.Empty
    val audit = remember(snapshot.transactions) { LedgerCalculator.auditRefunds(views) }
    var firstCompareId by remember(selected?.id, snapshot.cycles) { mutableStateOf(selected?.id ?: snapshot.cycles.firstOrNull()?.id.orEmpty()) }
    var secondCompareId by remember(snapshot.cycles) {
        mutableStateOf(snapshot.cycles.firstOrNull { it.id != selected?.id }?.id.orEmpty())
    }
    val firstCompare = snapshot.cycles.firstOrNull { it.id == firstCompareId }
    val secondCompare = snapshot.cycles.firstOrNull { it.id == secondCompareId }
    val firstTotals = firstCompare?.let {
        LedgerCalculator.totals(CycleWindow(it.id, it.name, it.startDate, it.endDate), views, LocalDate.now().toEpochDay())
    }
    val secondTotals = secondCompare?.let {
        LedgerCalculator.totals(CycleWindow(it.id, it.name, it.startDate, it.endDate), views, LocalDate.now().toEpochDay())
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("周期统计", fontWeight = FontWeight.SemiBold) })
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (snapshot.cycles.isEmpty()) {
                item { EmptyState("暂无可统计周期", "创建周期并记账后，这里会按真实交易计算每项指标。") }
            } else {
                item {
                    SectionCard(title = "当前查看周期") {
                        DropdownField(
                            "选择周期",
                            selected,
                            snapshot.cycles,
                            { "${it.name} · ${formatDate(it.startDate)} 至 ${formatDate(it.endDate)}" },
                            { viewModel.selectCycle(it.id) },
                        )
                        selected?.let {
                            Text(
                                "${it.endDate - it.startDate + 1} 天 · ${formatDate(it.startDate)} 至 ${formatDate(it.endDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item { CoreMetrics(totals) }
                item {
                    SectionCard(title = "消费类别分布（支出原额）") {
                        if (totals.expenseByCategory.isEmpty()) {
                            Text("本周期暂无支出", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            totals.expenseByCategory.entries.sortedByDescending { it.value }.forEach { (id, amount) ->
                                val category = snapshot.categories.firstOrNull { it.id == id }
                                val fraction = if (totals.totalExpense == 0L) 0f else amount.toFloat() / totals.totalExpense
                                RoundedBarRow(category?.name ?: "已删除类别", amount, fraction, Color(category?.colorArgb ?: 0xFF7A8793))
                            }
                            Text(
                                "类别分布按支出原额统计；退款在退款总额中单独抵减，不悄悄分配到某个类别。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (selected != null) {
                    item {
                        SectionCard(title = "每日收入与支出趋势") {
                            DailyTrendChart(selected, totals)
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                LegendDot("支出", Color(0xFFE76F51))
                                LegendDot("收入", Color(0xFF2A9D8F))
                            }
                            Text("按周期自然日排列；转账和退款不混入支出柱。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item {
                    SectionCard(title = "退款核对") {
                        if (audit.anomalies.isEmpty() && audit.unlinkedRefundIds.isEmpty()) {
                            Text("没有超额退款，所有退款均已关联原消费。", color = MaterialTheme.colorScheme.primary)
                        }
                        audit.anomalies.forEach { anomaly ->
                            val original = snapshot.transactions.firstOrNull { it.id == anomaly.originalTransactionId }
                            Text(
                                "异常：${original?.merchant?.ifBlank { "一笔消费" } ?: "原消费"} 原额 ${formatMoney(anomaly.originalAmount)}，关联退款累计 ${formatMoney(anomaly.refundedAmount)}，超出 ${formatMoney(anomaly.refundedAmount - anomaly.originalAmount)}。请检查退款关联或金额。",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (audit.unlinkedRefundIds.isNotEmpty()) {
                            Text(
                                "另有 ${audit.unlinkedRefundIds.size} 笔退款尚未关联原消费，无法自动判断是否超额。统计仍按实际退款日期和全额计算。",
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        Text("超额标记不截断金额：净支出 = 总支出 − 退款总额，周期结余 = 总收入 − 总支出 + 退款总额。")
                    }
                }
                item {
                    SectionCard(title = "任选两个周期比较") {
                        DropdownField(
                            "周期 A",
                            firstCompare,
                            snapshot.cycles,
                            { "${it.name} · ${formatDate(it.startDate, "yyyy.MM.dd")}" },
                            { firstCompareId = it.id },
                        )
                        DropdownField(
                            "周期 B",
                            secondCompare,
                            snapshot.cycles,
                            { "${it.name} · ${formatDate(it.startDate, "yyyy.MM.dd")}" },
                            { secondCompareId = it.id },
                        )
                        if (firstTotals != null && secondTotals != null) {
                            CycleComparison(firstTotals, secondTotals, snapshot)
                        } else {
                            Text("至少需要两个周期才能比较；也可以选择同一个周期核对数据。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoreMetrics(totals: LedgerTotals) {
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
            MetricCell("退款总额", formatMoney(totals.totalRefund), Modifier.weight(1f))
            MetricCell("净支出", formatMoney(totals.netExpense), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricCell("日均支出", formatMoney(totals.dailyAverageExpense), Modifier.weight(1f))
            MetricCell(
                "截至今日日均",
                totals.elapsedDailyAverageExpense?.let(::formatMoney) ?: "不适用",
                Modifier.weight(1f),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricCell("最大单笔", formatMoney(totals.maxSingleExpense), Modifier.weight(1f))
        }
        Text(
            "日均支出使用完整周期天数，便于比较不同长度周期；“截至今日日均”仅供进行中周期参考。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RoundedBarRow(label: String, amount: Long, fraction: Float, color: Color) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
            Text("${formatMoney(amount)} · ${(fraction * 100).toInt()}%")
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50)),
        ) {
            Box(
                Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).background(color, RoundedCornerShape(50)),
            )
        }
    }
}

@Composable
private fun DailyTrendChart(cycle: CycleEntity, totals: LedgerTotals) {
    val maxAmount = max(
        totals.dailyExpense.values.maxOrNull() ?: 0L,
        totals.dailyIncome.values.maxOrNull() ?: 0L,
    ).coerceAtLeast(1L)
    Column {
        Canvas(Modifier.fillMaxWidth().height(180.dp).padding(top = 8.dp)) {
            val days = (cycle.endDate - cycle.startDate + 1).coerceAtLeast(1)
            val slot = size.width / days
            val base = size.height - 2f
            drawLine(Color.Gray.copy(alpha = 0.35f), Offset(0f, base), Offset(size.width, base), strokeWidth = 2f)
            for (offset in 0 until days) {
                val date = cycle.startDate + offset
                val expense = totals.dailyExpense[date] ?: 0L
                val income = totals.dailyIncome[date] ?: 0L
                val expenseHeight = (expense.toFloat() / maxAmount) * (size.height - 12f)
                val incomeHeight = (income.toFloat() / maxAmount) * (size.height - 12f)
                val x = offset * slot + slot * 0.5f
                if (expense > 0) {
                    drawLine(
                        Color(0xFFE76F51),
                        Offset(x, base),
                        Offset(x, base - expenseHeight),
                        strokeWidth = (slot * 0.30f).coerceIn(2f, 14f),
                    )
                }
                if (income > 0) {
                    drawLine(
                        Color(0xFF2A9D8F),
                        Offset(x + slot * 0.16f, base),
                        Offset(x + slot * 0.16f, base - incomeHeight),
                        strokeWidth = (slot * 0.20f).coerceIn(2f, 10f),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDate(cycle.startDate, "MM-dd"), style = MaterialTheme.typography.labelSmall)
            Text("单柱最高 ${formatMoney(maxAmount)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatDate(cycle.endDate, "MM-dd"), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(50)))
        Text("  $label", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun CycleComparison(a: LedgerTotals, b: LedgerTotals, snapshot: LedgerSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("指标差 = 周期 A − 周期 B", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CompareRow("总收入", a.totalIncome, b.totalIncome)
        CompareRow("总支出", a.totalExpense, b.totalExpense)
        CompareRow("净支出", a.netExpense, b.netExpense)
        CompareRow("周期结余", a.balance, b.balance)
        CompareRow("日均支出", a.dailyAverageExpense, b.dailyAverageExpense)
        val categories = (a.expenseByCategory.keys + b.expenseByCategory.keys).distinct()
        if (categories.isNotEmpty()) {
            Text("各类别支出", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            categories.forEach { id ->
                val left = a.expenseByCategory[id] ?: 0L
                val right = b.expenseByCategory[id] ?: 0L
                val label = snapshot.categories.firstOrNull { it.id == id }?.name ?: "已删除类别"
                Text("$label：${formatMoney(left)} / ${formatMoney(right)} / 差 ${formatMoney(left - right, true)}")
            }
        }
    }
}

@Composable
private fun CompareRow(label: String, a: Long, b: Long) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Text("${formatMoney(a)} / ${formatMoney(b)}", modifier = Modifier.weight(1.4f))
        Text(formatMoney(a - b, signed = true), modifier = Modifier.weight(1.1f), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
    }
}
