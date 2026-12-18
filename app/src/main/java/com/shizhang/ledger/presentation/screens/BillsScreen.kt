package com.shizhang.ledger.presentation.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.presentation.LedgerSnapshot
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.ui.DropdownField
import com.shizhang.ledger.presentation.ui.EmptyState
import com.shizhang.ledger.presentation.ui.SectionCard
import com.shizhang.ledger.presentation.ui.TransactionEditorDialog
import com.shizhang.ledger.presentation.ui.formatDate
import com.shizhang.ledger.presentation.ui.formatMoney
import com.shizhang.ledger.presentation.ui.label

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillsScreen(
    snapshot: LedgerSnapshot,
    viewModel: LedgerViewModel,
) {
    var transactionType by remember { mutableStateOf("ALL") }
    var cycleFilter by remember { mutableStateOf("ALL") }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<LedgerTransactionEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    val filtered = snapshot.transactions.filter { row ->
        (transactionType == "ALL" || row.transactionType.name == transactionType) &&
            when (cycleFilter) {
                "ALL" -> true
                "UNASSIGNED" -> row.cycleId == null
                else -> row.cycleId == cycleFilter
            } &&
            (query.isBlank() || row.merchant.contains(query, ignoreCase = true) || row.note.contains(query, ignoreCase = true))
    }
    val cycleOptions = listOf("ALL", "UNASSIGNED") + snapshot.cycles.map { it.id }
    Scaffold(
        topBar = { TopAppBar(title = { Text("账单", fontWeight = FontWeight.SemiBold) }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) {
                Icon(Icons.Default.Add, contentDescription = "新增账目")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                SectionCard {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(80) },
                        label = { Text("搜索商户或备注") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DropdownField(
                        label = "交易类型",
                        selected = transactionType,
                        options = listOf("ALL") + TransactionType.entries.map { it.name },
                        optionLabel = { if (it == "ALL") "全部类型" else TransactionType.valueOf(it).label },
                        onSelected = { transactionType = it },
                    )
                    DropdownField(
                        label = "归属周期",
                        selected = cycleFilter,
                        options = cycleOptions,
                        optionLabel = { id ->
                            when (id) {
                                "ALL" -> "全部周期"
                                "UNASSIGNED" -> "仅未归属周期"
                                else -> snapshot.cycles.firstOrNull { it.id == id }?.name ?: "不存在的周期"
                            }
                        },
                        onSelected = { cycleFilter = it },
                    )
                    val shown = filtered.filter { it.transactionType != TransactionType.TRANSFER }.sumOf { it.amountCents }
                    Text(
                        "当前筛选 ${filtered.size} 笔 · 收支金额绝对值 ${formatMoney(shown)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (filtered.isEmpty()) {
                item {
                    EmptyState(
                        if (snapshot.transactions.isEmpty()) "账本还是空的" else "没有符合条件的账目",
                        "点击右下角加号手动记账或补录历史账目。修改交易日期后会自动重新归属。",
                    )
                }
            }
            items(filtered, key = { it.id }) { row ->
                val cycleName = when {
                    row.cycleId != null -> snapshot.cycles.firstOrNull { it.id == row.cycleId }?.name ?: "未知周期"
                    row.transactionType == TransactionType.TRANSFER -> "转账不参与周期统计"
                    else -> "未归属周期"
                }
                Column(
                    Modifier.fillMaxWidth().clickable { editing = row }.padding(vertical = 2.dp),
                ) {
                    Text(
                        formatDate(row.localDate, "yyyy年MM月dd日"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                    )
                    SectionCard {
                        TransactionRow(row, snapshot)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(cycleName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(row.source.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (creating || editing != null) {
        val current = editing
        TransactionEditorDialog(
            initial = current,
            snapshot = snapshot,
            onDismiss = { focusManager.clearFocus(force = true); creating = false; editing = null },
            onSave = { draft, onSaved -> viewModel.saveTransaction(draft, current?.id, onSaved) },
            onDelete = if (current != null) {
                { onDeleted -> viewModel.deleteTransaction(current.id, onDeleted) }
            } else {
                null
            },
        )
    }
}
