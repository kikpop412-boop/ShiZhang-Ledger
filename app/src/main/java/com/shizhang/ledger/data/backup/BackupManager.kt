package com.shizhang.ledger.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.shizhang.ledger.BuildConfig
import com.shizhang.ledger.data.local.AccountEntity
import com.shizhang.ledger.data.local.AppSettingsEntity
import com.shizhang.ledger.data.local.CaptureClaimEntity
import com.shizhang.ledger.data.local.CaptureIssueEntity
import com.shizhang.ledger.data.local.CategoryEntity
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.data.local.MerchantRuleEntity
import com.shizhang.ledger.data.local.PendingCaptureEntity
import com.shizhang.ledger.domain.CycleRules
import com.shizhang.ledger.domain.model.CategoryKind
import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.PendingStatus
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.domain.model.TransactionSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

@Serializable
data class BackupData(
    val cycles: List<CycleEntity>,
    val accounts: List<AccountEntity>,
    val categories: List<CategoryEntity>,
    val transactions: List<LedgerTransactionEntity>,
    val pending: List<PendingCaptureEntity>,
    val claims: List<CaptureClaimEntity>,
    val issues: List<CaptureIssueEntity>,
    val rules: List<MerchantRuleEntity>,
    val settings: AppSettingsEntity,
)

@Serializable
data class BackupEnvelope(
    val format: String = FORMAT,
    val schemaVersion: Int = SCHEMA_VERSION,
    val databaseVersion: Int = LedgerDatabase.VERSION,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val exportedAt: Long,
    val checksum: String,
    val data: BackupData,
) {
    companion object {
        const val FORMAT = "shizhang-backup"
        const val SCHEMA_VERSION = 1
    }
}

data class RestoreSummary(
    val cycles: Int,
    val transactions: Int,
    val pending: Int,
    val categories: Int,
    val accounts: Int,
    val safetyBackupName: String,
)

class BackupManager(
    private val context: Context,
    private val database: LedgerDatabase,
) {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
        prettyPrint = true
    }
    private val canonicalJson = Json {
        encodeDefaults = true
        explicitNulls = true
    }

    suspend fun createBackupText(now: Long = System.currentTimeMillis()): String {
        val data = database.withTransaction {
            val settings = (database.ledgerDao().getSettings() ?: AppSettingsEntity()).copy(lastBackupAt = now)
            database.ledgerDao().upsertSettings(settings)
            BackupData(
                cycles = database.ledgerDao().getCycles(),
                accounts = database.ledgerDao().getAccounts(),
                categories = database.ledgerDao().getCategories(),
                transactions = database.ledgerDao().getTransactions(),
                pending = database.ledgerDao().getPending(),
                claims = database.ledgerDao().getClaims(),
                issues = database.ledgerDao().getIssues(),
                rules = database.ledgerDao().getRules(),
                settings = settings,
            )
        }
        validate(data)
        return json.encodeToString(
            BackupEnvelope(
                exportedAt = now,
                checksum = checksum(data),
                data = data,
            ),
        )
    }

    suspend fun export(uri: Uri, now: Long = System.currentTimeMillis()) {
        val text = createBackupText(now)
        val output = context.contentResolver.openOutputStream(uri, "wt")
            ?: error("无法打开所选备份文件")
        output.bufferedWriter(StandardCharsets.UTF_8).use { it.write(text) }
    }

    suspend fun restore(uri: Uri, now: Long = System.currentTimeMillis()): RestoreSummary {
        val raw = context.contentResolver.openInputStream(uri)
            ?: error("无法读取所选备份文件")
        val text = raw.use { readLimited(it, MAX_BACKUP_BYTES) }
        val decoded = try {
            json.decodeFromString<BackupEnvelope>(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("不是有效的拾账备份或文件已损坏：${e.message ?: "JSON 格式错误"}")
        }
        require(decoded.format == BackupEnvelope.FORMAT) { "这不是拾账备份文件" }
        require(decoded.schemaVersion == BackupEnvelope.SCHEMA_VERSION) {
            "不支持此备份格式版本（${decoded.schemaVersion}）"
        }
        require(decoded.databaseVersion <= LedgerDatabase.VERSION) {
            "备份来自更新版本的应用，请先升级应用"
        }
        require(checksumMatches(decoded)) { "备份完整性校验失败，文件可能已被修改或损坏" }
        validate(decoded.data)

        // The safety copy is written and flushed before the database transaction starts.
        val safetyName = SAFETY_BACKUP_NAME
        context.openFileOutput(safetyName, Context.MODE_PRIVATE).use { output ->
            output.write(createBackupText(now).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
        }

        val data = decoded.data
        val restoredSettings = data.settings.copy(lastRestoreAt = now)
        database.withTransaction {
            val dao = database.ledgerDao()
            dao.deleteIssues()
            dao.deleteClaims()
            dao.deletePendingAll()
            dao.deleteTransactions()
            dao.deleteRules()
            dao.deleteCycles()
            dao.deleteCategories()
            dao.deleteAccounts()
            dao.deleteSettings()

            if (data.accounts.isNotEmpty()) dao.insertAccounts(data.accounts)
            if (data.categories.isNotEmpty()) dao.insertCategories(data.categories)
            if (data.cycles.isNotEmpty()) {
                for (cycle in data.cycles) dao.insertCycle(cycle)
            }
            if (data.transactions.isNotEmpty()) dao.insertTransactions(data.transactions)
            if (data.pending.isNotEmpty()) dao.insertPendingAll(data.pending)
            if (data.claims.isNotEmpty()) dao.insertClaims(data.claims)
            if (data.issues.isNotEmpty()) dao.insertIssues(data.issues)
            if (data.rules.isNotEmpty()) dao.insertRules(data.rules)
            dao.upsertSettings(restoredSettings)
        }
        return RestoreSummary(
            cycles = data.cycles.size,
            transactions = data.transactions.size,
            pending = data.pending.size,
            categories = data.categories.size,
            accounts = data.accounts.size,
            safetyBackupName = safetyName,
        )
    }

    fun hasSafetyCopy(): Boolean = File(context.filesDir, SAFETY_BACKUP_NAME).isFile

    /**
     * Restores the automatically saved state from immediately before the most
     * recent replacement. The bytes are read before that safety file is
     * refreshed for the rollback operation itself.
     */
    suspend fun restoreSafetyCopy(now: Long = System.currentTimeMillis()): RestoreSummary =
        restore(Uri.fromFile(File(context.filesDir, SAFETY_BACKUP_NAME)), now)

    fun parseAndValidate(text: String): BackupEnvelope {
        val decoded = json.decodeFromString<BackupEnvelope>(text)
        require(decoded.format == BackupEnvelope.FORMAT) { "这不是拾账备份文件" }
        require(decoded.schemaVersion == BackupEnvelope.SCHEMA_VERSION) { "不支持的备份格式版本" }
        require(checksumMatches(decoded)) { "备份完整性校验失败" }
        validate(decoded.data)
        return decoded
    }

    private fun checksum(data: BackupData): String {
        val bytes = canonicalJson.encodeToString(data).toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun checksumMatches(envelope: BackupEnvelope): Boolean {
        if (envelope.checksum == checksum(envelope.data)) return true
        if (envelope.databaseVersion > 2) return false
        return envelope.checksum == legacyChecksum(envelope.data, envelope.databaseVersion)
    }

    /**
     * Version 3 appended lifecycle fields to cycles, and version 2 added one
     * pending field. Backups written before those versions omitted defaults,
     * so verify against the exact property set that their writer used.
     */
    private fun legacyChecksum(data: BackupData, databaseVersion: Int): String {
        val current = canonicalJson
            .parseToJsonElement(canonicalJson.encodeToString(data))
            .jsonObject
        val lifecycleFields = setOf(
            "closedAt",
            "nextCycleId",
            "carryoverTransactionId",
            "previousCycleId",
        )
        val cycles = JsonArray(
            current.getValue("cycles").jsonArray.map { element ->
                JsonObject(element.jsonObject.filterKeys { it !in lifecycleFields })
            },
        )
        val pending = JsonArray(
            current.getValue("pending").jsonArray.map { element ->
                val fields = element.jsonObject.toMutableMap()
                if (databaseVersion <= 1) fields.remove("recommendedTransactionType")
                JsonObject(fields)
            },
        )
        val legacyData = JsonObject(
            current.toMutableMap().apply {
                this["cycles"] = cycles
                this["pending"] = pending
            },
        )
        val bytes = canonicalJson.encodeToString(legacyData).toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val SAFETY_BACKUP_NAME = "pre_restore_backup.json"
        const val MAX_BACKUP_BYTES = 50 * 1024 * 1024

        fun validate(data: BackupData) {
            require(data.settings.id == 1) { "设置记录标识无效" }
            uniqueIds("周期", data.cycles.map { it.id })
            uniqueIds("账户", data.accounts.map { it.id })
            uniqueIds("类别", data.categories.map { it.id })
            uniqueIds("账目", data.transactions.map { it.id })
            uniqueIds("待确认记录", data.pending.map { it.id })
            uniqueIds("识别问题", data.issues.map { it.id })
            uniqueIds("商户规则", data.rules.map { it.id })
            require(data.claims.map { it.fingerprint }.toSet().size == data.claims.size) { "去重声明存在重复指纹" }

            data.cycles.forEach {
                require(it.name.isNotBlank() && it.name.length <= 40) { "备份中存在无效周期名称" }
                require(it.startDate <= it.endDate) { "周期“${it.name}”的起止日期无效" }
            }
            data.cycles.forEachIndexed { index, left ->
                data.cycles.drop(index + 1).forEach { right ->
                    require(left.startDate > right.endDate || right.startDate > left.endDate) {
                        "备份中的周期“${left.name}”与“${right.name}”重叠"
                    }
                }
            }
            data.accounts.forEach {
                require(it.name.isNotBlank() && it.name.length <= 30) { "备份中存在无效账户名称" }
            }
            data.categories.forEach {
                require(it.name.isNotBlank() && it.name.length <= 30) { "备份中存在无效类别名称" }
            }

            val accounts = data.accounts.map { it.id }.toSet()
            val categories = data.categories.associateBy { it.id }
            val originals = data.transactions.filter { it.transactionType == TransactionType.EXPENSE }.associateBy { it.id }
            val windows = data.cycles.map { CycleWindow(it.id, it.name, it.startDate, it.endDate) }
            val captureReferences = mutableSetOf<String>()
            data.transactions.forEach { row ->
                require(row.amountCents > 0) { "账目 ${row.id.take(8)} 的金额无效" }
                require(row.accountId in accounts) { "账目 ${row.id.take(8)} 引用了不存在的账户" }
                row.targetAccountId?.let { require(it in accounts) { "账目 ${row.id.take(8)} 引用了不存在的转入账户" } }
                require(row.timeZoneId.isNotBlank())
                val calculatedDate = try {
                    Instant.ofEpochMilli(row.occurredAt).atZone(ZoneId.of(row.timeZoneId)).toLocalDate().toEpochDay()
                } catch (_: Exception) {
                    throw IllegalArgumentException("账目 ${row.id.take(8)} 的时区或时间无效")
                }
                require(calculatedDate == row.localDate) { "账目 ${row.id.take(8)} 的日期与交易时间不一致" }
                val owner = CycleRules.ownerOf(row.localDate, windows)?.id
                require(owner == row.cycleId) { "账目 ${row.id.take(8)} 的周期归属与交易日期不一致" }
                when (row.transactionType) {
                    TransactionType.INCOME -> {
                        require(row.incomeKind != null) { "收入缺少工资或其他收入分类" }
                        require(categories[row.categoryId]?.kind == CategoryKind.INCOME) { "收入引用了错误的类别类型" }
                        require(row.targetAccountId == null && row.linkedTransactionId == null)
                    }
                    TransactionType.EXPENSE -> {
                        require(row.incomeKind == null) { "支出不能带收入子类型" }
                        require(categories[row.categoryId]?.kind == CategoryKind.EXPENSE) { "支出引用了错误的类别类型" }
                        require(row.targetAccountId == null && row.linkedTransactionId == null)
                    }
                    TransactionType.REFUND -> {
                        require(row.incomeKind == null) { "退款不能带收入子类型" }
                        require(categories[row.categoryId]?.kind == CategoryKind.EXPENSE) { "退款引用了错误的类别类型" }
                        require(row.targetAccountId == null)
                        row.linkedTransactionId?.let { require(it in originals) { "退款关联了不存在的消费" } }
                    }
                    TransactionType.TRANSFER -> {
                        require(row.incomeKind == null && row.categoryId == null && row.linkedTransactionId == null)
                        require(row.targetAccountId != null && row.targetAccountId != row.accountId) { "转账账户无效" }
                    }
                }
                row.pendingCaptureId?.let { require(captureReferences.add(it)) { "同一待确认记录链接了多笔正式账目" } }
            }
            val cyclesById = data.cycles.associateBy { it.id }
            val transactionsById = data.transactions.associateBy { it.id }
            data.cycles.forEach { cycle ->
                if (cycle.closedAt == null) {
                    require(cycle.nextCycleId == null && cycle.carryoverTransactionId == null) {
                        "未手动结束的周期“${cycle.name}”不能带接续或结转账目信息"
                    }
                } else {
                    cycle.nextCycleId?.let { nextId ->
                        val next = cyclesById[nextId]
                            ?: throw IllegalArgumentException("周期“${cycle.name}”引用了不存在的下一周期")
                        require(next.previousCycleId == cycle.id) { "周期接续关系不一致" }
                        require(next.startDate == cycle.endDate + 1L) { "下一周期必须从上一周期结束日的次日开始" }
                    }
                    cycle.carryoverTransactionId?.let { transactionId ->
                        val carry = transactionsById[transactionId]
                            ?: throw IllegalArgumentException("周期“${cycle.name}”引用的结转账目不存在")
                        require(cycle.nextCycleId != null && carry.cycleId == cycle.nextCycleId) {
                            "结转账目必须位于紧接着的下一周期"
                        }
                        require(carry.source == TransactionSource.CARRYOVER) { "结转来源标记不正确" }
                    }
                }
                cycle.previousCycleId?.let { previousId ->
                    val previous = cyclesById[previousId]
                        ?: throw IllegalArgumentException("周期“${cycle.name}”引用了不存在的前一周期")
                    require(previous.nextCycleId == cycle.id) { "周期前序关系不一致" }
                }
            }

            data.pending.forEach { row ->
                require(row.amountCents == null || row.amountCents > 0) { "待确认记录金额无效" }
                require(row.merchant.length <= 120 && row.packageName.isNotBlank())
                val calculatedDate = Instant.ofEpochMilli(row.occurredAt)
                    .atZone(ZoneId.of(row.timeZoneId)).toLocalDate().toEpochDay()
                require(calculatedDate == row.localDate) { "待确认记录 ${row.id.take(8)} 的日期与时间不一致" }
                row.recommendedCategoryId?.let { require(it in categories) }
                row.recommendedAccountId?.let { require(it in accounts) }
                if (row.status == PendingStatus.PENDING) {
                    require(row.ledgerTransactionId == null) { "未处理记录不能关联正式账目" }
                }
            }

            val pendingById = data.pending.associateBy { it.id }
            val transactions = data.transactions.map { it.id }.toSet()
            data.claims.forEach { claim ->
                claim.pendingCaptureId?.let { require(it in pendingById) { "去重声明引用了不存在的待确认记录" } }
                claim.ledgerTransactionId?.let { require(it in transactions) { "去重声明引用了不存在的正式账目" } }
            }
            data.rules.forEach { rule ->
                require(rule.name.isNotBlank() && rule.merchantPattern.isNotBlank())
                rule.categoryId?.let { require(it in categories) }
                rule.accountId?.let { require(it in accounts) }
            }
            val cycleIds = data.cycles.map { it.id }.toSet()
            data.settings.defaultCycleId?.let { require(it in cycleIds) { "默认周期不存在" } }
            data.settings.wechatAccountId?.let { require(it in accounts) { "微信默认账户不存在" } }
            data.settings.alipayAccountId?.let { require(it in accounts) { "支付宝默认账户不存在" } }
        }

        private fun uniqueIds(label: String, ids: List<String>) {
            require(ids.all { it.isNotBlank() }) { "备份中的$label 存在空标识" }
            require(ids.toSet().size == ids.size) { "备份中的$label 标识重复" }
        }

        private fun readLimited(input: InputStream, limit: Int): String {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                require(total <= limit) { "备份文件超过 50 MB 安全上限" }
                output.write(buffer, 0, read)
            }
            return output.toString(StandardCharsets.UTF_8.name())
        }
    }
}
