package com.shizhang.ledger.presentation.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.presentation.LedgerSnapshot
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.ui.ConfirmDialog
import com.shizhang.ledger.presentation.ui.CycleEditorDialog
import com.shizhang.ledger.presentation.ui.EmptyState
import com.shizhang.ledger.presentation.ui.SectionCard
import com.shizhang.ledger.presentation.ui.formatDate
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CyclesScreen(
    snapshot: LedgerSnapshot,
    viewModel: LedgerViewModel,
    onBack: () -> Unit,
    onOpenCycle: (String) -> Unit,
) {
    var editing by remember { mutableStateOf<CycleEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CycleEntity?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("周期管理", fontWeight = FontWeight.SemiBold)
                        Text("自由起止 · 禁止重叠 · 允许空档", style = MaterialTheme.typography.labelMedium)
                    }
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) {
                Icon(Icons.Default.Add, contentDescription = "创建周期")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "每个周期独立统计。账目只按交易发生日期归属；修改或删除周期会重算相关账目，但不会删除账本记录。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (snapshot.cycles.isEmpty()) {
                item { EmptyState("还没有周期", "点击右下角加号，自由选择开始日期和结束日期。") }
            }
            items(snapshot.cycles, key = { it.id }) { cycle ->
                val today = LocalDate.now().toEpochDay()
                val state = when {
                    cycle.closedAt != null -> "已手动结束"
                    today < cycle.startDate -> "未开始"
                    today > cycle.endDate -> "已结束"
                    else -> "进行中"
                }
                SectionCard(
                    onClick = {
                        viewModel.selectCycle(cycle.id)
                        onOpenCycle(cycle.id)
                    },
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(cycle.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text("${formatDate(cycle.startDate)} 至 ${formatDate(cycle.endDate)}")
                            Text(
                                "共 ${cycle.endDate - cycle.startDate + 1} 天 · $state" +
                                    if (snapshot.settings.defaultCycleId == cycle.id) " · 首页默认" else "",
                                color = if (snapshot.settings.defaultCycleId == cycle.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    val transactionCount = snapshot.transactions.count { it.cycleId == cycle.id }
                    Text("$transactionCount 笔正式账目", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { editing = cycle }) { Text("修改") }
                        if (snapshot.settings.defaultCycleId != cycle.id) {
                            TextButton(onClick = { viewModel.setDefaultCycle(cycle.id) }) { Text("设为默认") }
                        }
                        TextButton(onClick = { deleting = cycle }) { Text("删除") }
                    }
                }
            }
        }
    }
    if (creating || editing != null) {
        CycleEditorDialog(
            initial = editing,
            snapshot = snapshot,
            onDismiss = { creating = false; editing = null },
            onSave = { draft, onSaved ->
                viewModel.saveCycle(draft) { onSaved() }
            },
        )
    }
    deleting?.let { cycle ->
        ConfirmDialog(
            title = "删除“${cycle.name}”？",
            text = "周期本身会删除，名下 ${snapshot.transactions.count { it.cycleId == cycle.id }} 笔正式账目全部保留。它们会按交易日期归属于其他周期；处在空档的账目显示为未归属。",
            confirmLabel = "保留账目并删除周期",
            destructive = true,
            onDismiss = { deleting = null },
            onConfirm = {
                viewModel.deleteCycle(cycle.id)
                deleting = null
            },
        )
    }
}
