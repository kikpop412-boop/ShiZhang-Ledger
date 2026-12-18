package com.shizhang.ledger.presentation.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.CycleRules
import com.shizhang.ledger.domain.Money
import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.presentation.LedgerSnapshot
import java.time.LocalDate

@Composable
fun CycleClosureDialog(
    cycle: CycleEntity,
    snapshot: LedgerSnapshot,
    onDismiss: () -> Unit,
    onConfirm: (String, Long) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now().toEpochDay()
    val nextStart = today + 1L
    val duration = (cycle.endDate - cycle.startDate + 1L).coerceAtLeast(1L)
    val nextBlockingCycle = snapshot.cycles
        .filter { it.id != cycle.id && it.startDate > today }
        .minByOrNull { it.startDate }
    val maxEndBeforeConflict = nextBlockingCycle?.startDate?.minus(1L)
    val desiredEnd = nextStart + duration - 1L
    val defaultEnd = if (maxEndBeforeConflict != null) minOf(desiredEnd, maxEndBeforeConflict) else desiredEnd
    var name by remember(cycle.id) { mutableStateOf(defaultNextCycleName(cycle.name)) }
    var nextEnd by remember(cycle.id) { mutableStateOf(defaultEnd.coerceAtLeast(nextStart)) }
    var error by remember(cycle.id) { mutableStateOf<String?>(null) }
    val otherWindows = snapshot.cycles.map {
        if (it.id == cycle.id) {
            CycleWindow(it.id, it.name, it.startDate, today)
        } else {
            CycleWindow(it.id, it.name, it.startDate, it.endDate)
        }
    }
    val draft = CycleDraft("__next_cycle_preview__", name.trim(), nextStart, nextEnd)
    val validation = runCatching { CycleRules.validate(draft, otherWindows) }
    val futureCount = snapshot.transactions.count { it.cycleId == cycle.id && it.localDate > today }
    val closingBalance = snapshot.transactions
        .filter { it.cycleId == cycle.id && it.localDate <= today }
        .sumOf { row ->
            when (row.transactionType) {
                TransactionType.INCOME -> row.amountCents
                TransactionType.EXPENSE -> -row.amountCents
                TransactionType.REFUND -> row.amountCents
                TransactionType.TRANSFER -> 0L
            }
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("结束本周期并开启下一周期") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("“${cycle.name}”将在今天（${formatDate(today)}）结束；新周期从明天（${formatDate(nextStart)}）开始。")
                Text(
                    when {
                        closingBalance > 0 ->
                            "预计结转结余 ${formatMoney(closingBalance)}，会在新周期生成一笔“上周期结余”收入（其他收入）。"
                        closingBalance < 0 ->
                            "预计结转为赤字 ${formatMoney(-closingBalance)}。因正式收入金额必须为正数，会生成一笔“上周期赤字”支出，累计结果与直接转入下周期一致。"
                        else -> "截至今天结余为零，不生成结转账目。"
                    },
                    color = if (closingBalance < 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (futureCount > 0) {
                    Text(
                        "另有 $futureCount 笔交易时间在今天之后；结束后会按实际交易日期归入新周期或未归属，不计入本次结转。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40); error = null },
                    label = { Text("下一周期名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton("下一周期开始（固定）", formatDate(nextStart), onClick = {}, enabled = false, modifier = Modifier.weight(1f))
                    DateButton(
                        "下一周期结束",
                        formatDate(nextEnd),
                        onClick = {
                            val date = LocalDate.ofEpochDay(nextEnd)
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    nextEnd = LocalDate.of(year, month + 1, day).toEpochDay()
                                    error = null
                                },
                                date.year,
                                date.monthValue - 1,
                                date.dayOfMonth,
                            ).show()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "默认延续本周期 $duration 天的长度，可修改结束日；周期仍不能与已有周期重叠。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val shown = error ?: if (name.isNotBlank()) validation.exceptionOrNull()?.message else null
                shown?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    try {
                        CycleRules.validate(draft, otherWindows)
                        onConfirm(name.trim(), nextEnd)
                    } catch (e: IllegalArgumentException) {
                        error = e.message
                    }
                },
                enabled = name.isNotBlank() && validation.isSuccess,
            ) { Text("确认结束并结转") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun defaultNextCycleName(currentName: String): String {
    val base = currentName.replace(Regex("""（原未设结束日）\s*$"""), "").trim()
    val number = Regex("""(\d+)(?!.*\d)""").find(base)
    return if (number != null) {
        base.replaceRange(number.range, (number.groupValues[1].toLong() + 1L).toString())
    } else {
        "$base · 下一周期"
    }.take(40)
}
