package com.shizhang.ledger.presentation.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shizhang.ledger.BuildConfig
import com.shizhang.ledger.data.backup.BackupManager
import com.shizhang.ledger.data.backup.LegacyImportPreview
import com.shizhang.ledger.data.local.AccountEntity
import com.shizhang.ledger.data.local.CategoryEntity
import com.shizhang.ledger.data.local.MerchantRuleEntity
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.RuleChannel
import com.shizhang.ledger.domain.model.ThemeMode
import com.shizhang.ledger.presentation.LedgerSnapshot
import com.shizhang.ledger.presentation.LedgerViewModel
import com.shizhang.ledger.presentation.ui.AccountEditorDialog
import com.shizhang.ledger.presentation.ui.CategoryEditorDialog
import com.shizhang.ledger.presentation.ui.ConfirmDialog
import com.shizhang.ledger.presentation.ui.DropdownField
import com.shizhang.ledger.presentation.ui.RuleEditorDialog
import com.shizhang.ledger.presentation.ui.SectionCard
import com.shizhang.ledger.presentation.ui.label
import com.shizhang.ledger.presentation.ui.formatDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private data class DeleteTarget(val kind: String, val id: String, val name: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(snapshot: LedgerSnapshot, viewModel: LedgerViewModel) {
    val context = LocalContext.current
    var accountCreating by remember { mutableStateOf(false) }
    var accountEditing by remember { mutableStateOf<AccountEntity?>(null) }
    var categoryCreating by remember { mutableStateOf(false) }
    var categoryEditing by remember { mutableStateOf<CategoryEntity?>(null) }
    var ruleCreating by remember { mutableStateOf(false) }
    var ruleEditing by remember { mutableStateOf<MerchantRuleEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<DeleteTarget?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoringSafety by remember { mutableStateOf(false) }
    var pendingLegacyUri by remember { mutableStateOf<Uri?>(null) }
    var legacyPreview by remember { mutableStateOf<LegacyImportPreview?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }
    val legacyImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.previewLegacyBackup(uri) { preview ->
                pendingLegacyUri = uri
                legacyPreview = preview
            }
        }
    }
    val fileName = "拾账备份_${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))}.json"

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("设置与数据", fontWeight = FontWeight.SemiBold) })
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SectionCard(title = "外观") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = snapshot.settings.themeMode == mode,
                                onClick = { viewModel.updateSettings({ it.copy(themeMode = mode) }) },
                                label = {
                                    Text(
                                        when (mode) {
                                            ThemeMode.SYSTEM -> "跟随系统"
                                            ThemeMode.LIGHT -> "浅色"
                                            ThemeMode.DARK -> "深色"
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item {
                SectionCard(title = "首页默认周期") {
                    DropdownField(
                        "打开首页时默认展示",
                        snapshot.settings.defaultCycleId.orEmpty(),
                        listOf("") + snapshot.cycles.map { it.id },
                        { id -> snapshot.cycles.firstOrNull { it.id == id }?.name ?: "不指定" },
                        { id -> viewModel.setDefaultCycle(id.takeIf { it.isNotBlank() }) },
                        enabled = snapshot.cycles.isNotEmpty(),
                    )
                    Text("在首页临时切换查看周期不会覆盖这里；只有明确点“设为首页默认”或在此选择才会改变。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SectionCard(title = "资金账户") {
                    snapshot.accounts.forEach { account ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(account.name + if (account.isArchived) "（已归档）" else "", fontWeight = FontWeight.Medium)
                                Text(account.type.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { accountEditing = account }) { Text("编辑") }
                            TextButton(onClick = { deleteTarget = DeleteTarget("account", account.id, account.name) }) { Text("删除") }
                        }
                    }
                    OutlinedButton(onClick = { accountCreating = true }) { Text("新增账户") }
                    Text("已被历史账目使用的账户只能归档，不能删除；通知捕获使用微信/支付宝默认账户。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SectionCard(title = "收入与支出类别") {
                    snapshot.categories.forEach { category ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(category.name + if (category.isArchived) "（已归档）" else "", fontWeight = FontWeight.Medium)
                                Text(category.kind.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { categoryEditing = category }) { Text("编辑") }
                            TextButton(onClick = { deleteTarget = DeleteTarget("category", category.id, category.name) }) { Text("删除") }
                        }
                    }
                    OutlinedButton(onClick = { categoryCreating = true }) { Text("新增类别") }
                }
            }
            item {
                SectionCard(title = "商户分类规则") {
                    if (snapshot.rules.isEmpty()) {
                        Text("还没有规则。规则根据商户名称包含关系推荐类别和账户，但不会自动入账。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    snapshot.rules.forEach { rule ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(rule.name + if (rule.enabled) "" else "（停用）", fontWeight = FontWeight.Medium)
                                Text("${rule.channel.label} · 商户包含“${rule.merchantPattern}” · 优先级 ${rule.priority}", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { ruleEditing = rule }) { Text("编辑") }
                            TextButton(onClick = { deleteTarget = DeleteTarget("rule", rule.id, rule.name) }) { Text("删除") }
                        }
                    }
                    OutlinedButton(onClick = { ruleCreating = true }) { Text("新增规则") }
                }
            }
            item {
                SectionCard(title = "完整 JSON 备份与恢复") {
                    Text("备份包含周期、正式账目、待确认记录、分类、账户、商户规则、去重声明、识别提示和全部设置。文件写入你通过系统文件选择器指定的位置。")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { exportLauncher.launch(fileName) }) { Text("导出完整备份") }
                        OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("从备份恢复") }
                    }
                    OutlinedButton(
                        onClick = {
                            legacyImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        },
                    ) { Text("导入旧版网页备份（保留当前账本）") }
                    snapshot.settings.lastBackupAt?.let {
                        Text("上次导出：${com.shizhang.ledger.presentation.ui.formatDateTime(it)}", style = MaterialTheme.typography.bodySmall)
                    }
                    snapshot.settings.lastRestoreAt?.let {
                        Text("上次恢复：${com.shizhang.ledger.presentation.ui.formatDateTime(it)}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (java.io.File(context.filesDir, BackupManager.SAFETY_BACKUP_NAME).isFile) {
                        OutlinedButton(onClick = { restoringSafety = true }) { Text("恢复上次整库替换前的自动副本") }
                    }
                    Text(
                        "恢复会先校验格式版本、内容校验码、金额、枚举、引用关系、周期重叠和账目归属。全部通过后才在单个事务中整库替换；开始前自动保存当前数据的恢复前副本。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "旧版网页备份包含 periods、records，金额以元保存。它不能作为新版完整备份整库替换；请使用上方“导入旧版网页备份”。旧版记录会保留项目名并换算成精确分值，未设结束日期的最后一段周期会补到备份中的最后记录日。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                SectionCard(title = "本地数据与隐私") {
                    Text("数据默认保存在此设备的应用数据库中。没有账号、联网或云同步；应用清单不申请 INTERNET 权限，也不上传支付通知。")
                    Text("JSON 备份未加密，请只保存到你信任的位置。应用不会把备份自动发送给任何服务。", color = MaterialTheme.colorScheme.secondary)
                    OutlinedButton(onClick = { viewModel.checkIntegrity() }) { Text("立即检查数据一致性") }
                    Text("拾账 ${BuildConfig.VERSION_NAME} · 数据库版本 3 · 目标 Android 16（API 36）", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (accountCreating || accountEditing != null) {
        AccountEditorDialog(
            initial = accountEditing,
            nextSortOrder = (snapshot.accounts.maxOfOrNull { it.sortOrder } ?: -1) + 1,
            onDismiss = { accountCreating = false; accountEditing = null },
            onSave = viewModel::saveAccount,
        )
    }
    if (categoryCreating || categoryEditing != null) {
        CategoryEditorDialog(
            initial = categoryEditing,
            nextSortOrder = (snapshot.categories.maxOfOrNull { it.sortOrder } ?: -1) + 1,
            onDismiss = { categoryCreating = false; categoryEditing = null },
            onSave = viewModel::saveCategory,
        )
    }
    if (ruleCreating || ruleEditing != null) {
        RuleEditorDialog(
            initial = ruleEditing,
            snapshot = snapshot,
            onDismiss = { ruleCreating = false; ruleEditing = null },
            onSave = viewModel::saveRule,
        )
    }
    deleteTarget?.let { target ->
        val used = when (target.kind) {
            "account" -> snapshot.transactions.any { it.accountId == target.id || it.targetAccountId == target.id }
            "category" -> snapshot.transactions.any { it.categoryId == target.id }
            else -> false
        }
        ConfirmDialog(
            title = when (target.kind) {
                "rule" -> "删除规则“${target.name}”？"
                else -> "删除“${target.name}”？"
            },
            text = if (used) "它已被历史账目使用，因此不会真正删除，而是归档保留；历史统计不受影响。" else "未发现历史引用，将永久删除。",
            confirmLabel = if (used) "归档并保留历史" else "确认删除",
            destructive = true,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                when (target.kind) {
                    "account" -> viewModel.deleteAccount(target.id)
                    "category" -> viewModel.deleteCategory(target.id)
                    "rule" -> viewModel.deleteRule(target.id)
                }
                deleteTarget = null
            },
        )
    }
    pendingRestoreUri?.let { uri ->
        ConfirmDialog(
            title = "用这份备份替换当前数据？",
            text = "当前本机数据库中的全部内容都会被替换。应用会先校验整个备份，校验失败不会改动任何数据；校验通过后先保存当前数据的恢复前副本，再原子替换。此操作不会合并两边的账目。",
            confirmLabel = "校验并整库恢复",
            destructive = true,
            onDismiss = { pendingRestoreUri = null },
            onConfirm = {
                val selected = uri
                pendingRestoreUri = null
                viewModel.restoreBackup(selected)
            },
        )
    }
    if (restoringSafety) {
        ConfirmDialog(
            title = "恢复自动安全副本？",
            text = "将用最近一次整库恢复之前自动保存的数据替换当前数据库。此副本保存在应用私有目录，仍会先校验再恢复。",
            confirmLabel = "校验并恢复安全副本",
            destructive = true,
            onDismiss = { restoringSafety = false },
            onConfirm = {
                restoringSafety = false
                viewModel.restoreSafetyCopy()
            },
        )
    }
    pendingLegacyUri?.let { uri ->
        legacyPreview?.let { preview ->
            val details = buildString {
                append("文件包含 ${preview.periodCount} 个周期、${preview.recordCount} 笔记录（支出 ${preview.expenseCount} 笔，收入 ${preview.incomeCount} 笔）。\n\n")
                preview.periods.forEach { period ->
                    append("${period.name}：${formatDate(period.startDate)} 至 ${formatDate(period.endDate)}，${period.recordCount} 笔")
                    if (period.originalEndWasOpen) append("（旧版未设结束日，导入时补全）")
                    append("\n")
                }
                if (preview.openPeriodCount > 0) {
                    append("\n未结束周期仅为满足新版显式起止日期规则而补全结束日；导入后可以修改名称和日期。\n")
                }
                if (preview.alreadyImportedPeriodCount > 0) {
                    append("\n已有 ${preview.alreadyImportedPeriodCount} 个周期来自这份旧备份，将跳过，避免重复入账。\n")
                }
                if (preview.conflicts.isNotEmpty()) {
                    append("\n无法追加的原因：\n")
                    preview.conflicts.forEach { append("• $it\n") }
                    append("\n为保护现有数据，本次不会导入。请先调整或删除冲突的现有周期，再重新选择文件。")
                } else {
                    append("\n将新增 ${preview.newPeriodCount} 个周期。现有账户和账目不会被删除，重复导入同一文件也不会重复记账。")
                }
            }
            val actionable = preview.canMerge && preview.newPeriodCount > 0
            ConfirmDialog(
                title = when {
                    preview.conflicts.isNotEmpty() -> "发现周期日期冲突"
                    preview.newPeriodCount == 0 -> "这份旧版备份已经导入"
                    else -> "追加导入旧版备份？"
                },
                text = details,
                confirmLabel = if (actionable) "追加导入" else "知道了",
                destructive = false,
                onDismiss = {
                    pendingLegacyUri = null
                    legacyPreview = null
                },
                onConfirm = {
                    if (actionable) {
                        viewModel.importLegacyBackup(uri) {
                            pendingLegacyUri = null
                            legacyPreview = null
                        }
                    } else {
                        pendingLegacyUri = null
                        legacyPreview = null
                    }
                },
            )
        }
    }
}
