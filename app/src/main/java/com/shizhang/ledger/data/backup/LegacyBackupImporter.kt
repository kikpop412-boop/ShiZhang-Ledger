package com.shizhang.ledger.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.shizhang.ledger.data.local.AccountEntity
import com.shizhang.ledger.data.local.CategoryEntity
import com.shizhang.ledger.data.local.CategoryPreset
import com.shizhang.ledger.data.local.CycleEntity
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.local.LedgerCategoryPresets
import com.shizhang.ledger.data.local.LedgerTransactionEntity
import com.shizhang.ledger.domain.CycleRules
import com.shizhang.ledger.domain.model.AccountType
import com.shizhang.ledger.domain.model.CycleWindow
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.TransactionSource
import com.shizhang.ledger.domain.model.TransactionType
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class LegacyRecordKind { EXPENSE, INCOME }

data class LegacyRecord(
    val sourceIndex: Int,
    val epochDay: Long,
    val item: String,
    val amountCents: Long,
    val kind: LegacyRecordKind,
    val transactionId: String,
)

data class LegacyPeriod(
    val sourceIndex: Int,
    val startDate: Long,
    val endDate: Long,
    val originalEndWasOpen: Boolean,
    val records: List<LegacyRecord>,
    val cycleId: String,
    val name: String,
)

data class LegacyDocument(val periods: List<LegacyPeriod>) {
    val recordCount: Int get() = periods.sumOf { it.records.size }
    val expenseCount: Int get() = periods.sumOf { period -> period.records.count { it.kind == LegacyRecordKind.EXPENSE } }
    val incomeCount: Int get() = recordCount - expenseCount
    val openPeriodCount: Int get() = periods.count { it.originalEndWasOpen }
    val earliestDate: Long? get() = periods.minOfOrNull { it.startDate }
    val latestDate: Long? get() = periods.maxOfOrNull { period ->
        maxOf(period.endDate, period.records.maxOfOrNull { it.epochDay } ?: Long.MIN_VALUE)
    }
}

data class LegacyPeriodPreview(
    val name: String,
    val startDate: Long,
    val endDate: Long,
    val recordCount: Int,
    val originalEndWasOpen: Boolean,
)

data class LegacyImportPreview(
    val periodCount: Int,
    val recordCount: Int,
    val expenseCount: Int,
    val incomeCount: Int,
    val openPeriodCount: Int,
    val earliestDate: Long?,
    val latestDate: Long?,
    val periods: List<LegacyPeriodPreview>,
    val alreadyImportedPeriodCount: Int,
    val newPeriodCount: Int,
    val conflicts: List<String>,
) {
    val canMerge: Boolean get() = conflicts.isEmpty()
}

data class LegacyImportResult(
    val addedCycles: Int,
    val addedTransactions: Int,
    val skippedExistingCycles: Int,
    val skippedExistingRecords: Int,
)

data class ParsedLegacyBackup(
    val document: LegacyDocument,
    val snapshotEpochDay: Long,
)

/**
 * Parses only the old browser prototype's { periods: [...] } format.
 * It is intentionally separate from the versioned full-backup codec.
 */
object LegacyBackupCodec {
    private val json = Json
    private val isoDate = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private const val MAX_PERIODS = 10_000
    private const val MAX_RECORDS = 500_000

    fun isLegacyRoot(text: String): Boolean {
        return try {
            val root = json.parseToJsonElement(text) as? JsonObject ?: return false
            "periods" in root && "format" !in root
        } catch (_: Exception) {
            false
        }
    }

    fun parse(text: String, snapshotEpochDay: Long): LegacyDocument {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException("旧版备份不是有效 JSON：${e.message ?: "格式错误"}")
        } ?: throw IllegalArgumentException("旧版备份顶层必须是对象")
        val periodsElement = root["periods"] as? JsonArray
            ?: throw IllegalArgumentException("旧版备份缺少 periods 数组")
        require(periodsElement.size <= MAX_PERIODS) { "旧版备份周期数量异常，超过安全上限" }
        var totalRecords = 0
        val periods = periodsElement.mapIndexed { index, element ->
            val label = "第 ${index + 1} 段周期"
            val period = element as? JsonObject ?: throw IllegalArgumentException("$label 不是对象")
            val startText = period.string("start", "$label 缺少开始日期")
            val start = parseDate(startText, "$label 的开始日期无效")
            val endElement = period["end"]
            val open = endElement == null || endElement is JsonNull
            val originalEndText = if (open) "OPEN" else {
                val raw = endElement as? JsonPrimitive
                    ?: throw IllegalArgumentException("$label 的结束日期类型无效")
                require(!raw.isString || raw.content.isNotEmpty())
                raw.content
            }
            val originalEnd = if (open) {
                null
            } else {
                parseDate(originalEndText, "$label 的结束日期无效")
            }
            val closedEndValid = originalEnd == null || start <= originalEnd
            require(closedEndValid) { "$label 的结束日期早于开始日期" }
            val recordsElement = period["records"] as? JsonArray
                ?: throw IllegalArgumentException("$label 缺少 records 数组")
            val cycleId = legacyId("cycle", index.toString(), startText, originalEndText)
            val rawRecords = recordsElement.mapIndexed { recordIndex, recordElement ->
                totalRecords++
                require(totalRecords <= MAX_RECORDS) { "旧版备份记录数量异常，超过安全上限" }
                parseRecord(
                    element = recordElement,
                    periodIndex = index,
                    recordIndex = recordIndex,
                    cycleId = cycleId,
                    label = "$label 的第 ${recordIndex + 1} 笔记录",
                )
            }
            val effectiveEnd = originalEnd ?: maxOf(
                start,
                snapshotEpochDay,
                rawRecords.maxOfOrNull { it.epochDay } ?: start,
            )
            rawRecords.firstOrNull { it.epochDay !in start..effectiveEnd }?.let {
                throw IllegalArgumentException("$label 中有记录日期不在该周期范围内，无法可靠归属")
            }
            val baseName = "旧版周期 ${index + 1}"
            LegacyPeriod(
                sourceIndex = index,
                startDate = start,
                endDate = effectiveEnd,
                originalEndWasOpen = open,
                records = rawRecords,
                cycleId = cycleId,
                name = if (open) "$baseName（原未设结束日）" else baseName,
            )
        }
        periods.sortedBy { it.startDate }.forEachIndexed { sortedIndex, left ->
            periods.sortedBy { it.startDate }.drop(sortedIndex + 1).forEach { right ->
                require(left.endDate < right.startDate) {
                    "旧版备份的“${left.name}”与“${right.name}”补全日期后重叠，无法按新规则导入"
                }
            }
        }
        return LegacyDocument(periods)
    }

    private fun parseRecord(
        element: kotlinx.serialization.json.JsonElement,
        periodIndex: Int,
        recordIndex: Int,
        cycleId: String,
        label: String,
    ): LegacyRecord {
        val record = element as? JsonObject ?: throw IllegalArgumentException("$label 不是对象")
        val dateText = record.string("date", "$label 缺少日期")
        val epochDay = parseDate(dateText, "$label 的日期无效")
        val item = record.string("item", "$label 缺少项目名称").trim()
        require(item.isNotEmpty()) { "$label 的项目名称为空" }
        val amountElement = record["amount"] as? JsonPrimitive
            ?: throw IllegalArgumentException("$label 缺少有效金额")
        require(!amountElement.isString) {
            "$label 的金额必须是 JSON 数字"
        }
        val rawAmount = amountElement.content
        val cents = try {
            val yuan = rawAmount.toBigDecimal()
            val scaled = yuan.movePointRight(2)
            require(scaled.stripTrailingZeros().scale() <= 0) { "$label 的金额超过两位小数" }
            scaled.setScale(0, RoundingMode.UNNECESSARY).longValueExact()
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException(e.message ?: "$label 的金额无效")
        } catch (_: ArithmeticException) {
            throw IllegalArgumentException("$label 的金额超出范围或超过两位小数")
        }
        require(cents > 0) { "$label 的金额必须大于 0" }
        val typeElement = record["type"]
        val kind = when {
            typeElement == null || typeElement is JsonNull -> LegacyRecordKind.EXPENSE
            typeElement is JsonPrimitive && typeElement.isString -> when (typeElement.content) {
                "income" -> LegacyRecordKind.INCOME
                "expense" -> LegacyRecordKind.EXPENSE
                else -> throw IllegalArgumentException("$label 的类型无法识别")
            }
            else -> throw IllegalArgumentException("$label 的类型无效")
        }
        val transactionId = legacyId(
            "tx",
            cycleId,
            recordIndex.toString(),
            epochDay.toString(),
            cents.toString(),
            kind.name,
            item,
        )
        return LegacyRecord(
            sourceIndex = recordIndex,
            epochDay = epochDay,
            item = item,
            amountCents = cents,
            kind = kind,
            transactionId = transactionId,
        )
    }

    private fun JsonObject.string(key: String, message: String): String {
        val value = this[key] as? JsonPrimitive
            ?: throw IllegalArgumentException(message)
        require(value.isString && value.content.isNotBlank()) { message }
        return value.content
    }

    private fun parseDate(value: String, message: String): Long {
        require(isoDate.matches(value)) { message }
        return try {
            LocalDate.parse(value).toEpochDay()
        } catch (_: DateTimeParseException) {
            throw IllegalArgumentException(message)
        }
    }

    private fun legacyId(vararg parts: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("legacy-v1|" + parts.joinToString("|")).toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return when (parts.first()) {
            "cycle" -> "legacy-cycle-${digest.take(24)}"
            else -> "legacy-tx-${digest.take(32)}"
        }
    }
}

class LegacyBackupImporter(
    private val context: Context,
    private val database: LedgerDatabase,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val zoneId: () -> String = { ZoneId.systemDefault().id },
) {
    suspend fun looksLikeLegacy(uri: Uri): Boolean {
        val text = readText(uri, BackupManager.MAX_BACKUP_BYTES)
        return LegacyBackupCodec.isLegacyRoot(text)
    }

    suspend fun preview(uri: Uri): LegacyImportPreview {
        val parsed = readDocument(uri)
        val existing = database.ledgerDao().getCycles()
        return buildPreview(parsed.document, existing)
    }

    suspend fun import(uri: Uri, now: Long = clockMillis()): LegacyImportResult {
        val parsed = readDocument(uri)
        val zone = ZoneId.of(zoneId())
        val dao = database.ledgerDao()
        return database.withTransaction {
            val existingCycles = dao.getCycles()
            val preview = buildPreview(parsed.document, existingCycles)
            require(preview.canMerge) {
                "无法追加旧版备份：${preview.conflicts.joinToString("；")}。为保护现有账目，本次没有写入任何数据。"
            }
            val existingCycleIds = existingCycles.map { it.id }.toSet()
            val newPeriods = parsed.document.periods.filter { it.cycleId !in existingCycleIds }
            val skippedPeriods = parsed.document.periods.filter { it.cycleId in existingCycleIds }

            val existingAccounts = dao.getAccounts()
            val cashAccount = existingAccounts.firstOrNull { !it.isArchived && it.name == "现金" }
                ?: existingAccounts.firstOrNull { !it.isArchived }
                ?: AccountEntity(
                    id = "legacy-fallback-cash",
                    name = "现金",
                    type = AccountType.CASH,
                    colorArgb = 0xFF52796F,
                    sortOrder = (existingAccounts.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    createdAt = now,
                    updatedAt = now,
                ).also { dao.upsertAccount(it) }

            val existingCategories = dao.getCategories().toMutableList()
            suspend fun presetCategory(preset: CategoryPreset): CategoryEntity {
                existingCategories.firstOrNull { it.id == preset.id && it.kind == preset.kind }
                    ?.let { return it }
                existingCategories.firstOrNull {
                    !it.isArchived && it.kind == preset.kind && it.name == preset.name
                }?.let { return it }
                val created = CategoryEntity(
                    id = preset.id,
                    name = preset.name,
                    kind = preset.kind,
                    colorArgb = preset.colorArgb,
                    sortOrder = (existingCategories.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    createdAt = now,
                    updatedAt = now,
                )
                dao.upsertCategory(created)
                existingCategories += created
                return created
            }

            val newCycles = newPeriods.map { period ->
                CycleEntity(
                    id = period.cycleId,
                    name = period.name,
                    startDate = period.startDate,
                    endDate = period.endDate,
                    createdAt = now,
                    updatedAt = now,
                )
            }
            for (cycle in newCycles) dao.insertCycle(cycle)

            val transactions = newPeriods.flatMap { period ->
                period.records.map { record ->
                    val incomeKind = if (record.kind == LegacyRecordKind.INCOME) {
                        classifyIncome(record.item)
                    } else {
                        null
                    }
                    val rawMerchant = record.item
                    val localDateTime = LocalDate.ofEpochDay(record.epochDay).atTime(12, 0)
                    val occurredAt = localDateTime.atZone(zone).toInstant().toEpochMilli()
                    val preset = when (incomeKind) {
                        IncomeKind.SALARY -> LedgerCategoryPresets.forIncome()
                        IncomeKind.OTHER_INCOME -> LedgerCategoryPresets.forOtherIncome()
                        null -> LedgerCategoryPresets.forExpense(rawMerchant)
                    }
                    val category = presetCategory(preset)
                    LedgerTransactionEntity(
                        id = record.transactionId,
                        amountCents = record.amountCents,
                        transactionType = if (incomeKind == null) TransactionType.EXPENSE else TransactionType.INCOME,
                        incomeKind = incomeKind,
                        categoryId = category.id,
                        accountId = cashAccount.id,
                        merchant = rawMerchant.take(120),
                        note = if (rawMerchant.length > 120) "旧版完整项目：$rawMerchant" else "",
                        occurredAt = occurredAt,
                        timeZoneId = zone.id,
                        localDate = record.epochDay,
                        createdAt = now,
                        updatedAt = now,
                        cycleId = period.cycleId,
                        source = TransactionSource.MANUAL,
                    )
                }
            }
            if (transactions.isNotEmpty()) dao.insertTransactions(transactions)
            // Run the same invariant checker before committing; any failure rolls the import back.
            val allCyclesAfter = dao.getCycles().map { CycleWindow(it.id, it.name, it.startDate, it.endDate) }
            transactions.forEach { row ->
                require(CycleRules.ownerOf(row.localDate, allCyclesAfter)?.id == row.cycleId) {
                    "旧版记录日期无法唯一归属，导入已回滚"
                }
            }
            LegacyImportResult(
                addedCycles = newCycles.size,
                addedTransactions = transactions.size,
                skippedExistingCycles = skippedPeriods.size,
                skippedExistingRecords = skippedPeriods.sumOf { it.records.size },
            )
        }
    }

    private fun buildPreview(document: LegacyDocument, existing: List<CycleEntity>): LegacyImportPreview {
        val existingIds = existing.map { it.id }.toSet()
        val already = document.periods.count { it.cycleId in existingIds }
        val incoming = document.periods.filter { it.cycleId !in existingIds }
        val conflicts = incoming.mapNotNull { period ->
            val overlapping = existing.firstOrNull {
                it.startDate <= period.endDate && it.endDate >= period.startDate
            } ?: return@mapNotNull null
            "旧版周期 ${period.sourceIndex + 1}（${period.startDate}..${period.endDate}）与现有周期“${overlapping.name}”重叠"
        }
        return LegacyImportPreview(
            periodCount = document.periods.size,
            recordCount = document.recordCount,
            expenseCount = document.expenseCount,
            incomeCount = document.incomeCount,
            openPeriodCount = document.openPeriodCount,
            earliestDate = document.earliestDate,
            latestDate = document.latestDate,
            periods = document.periods.map {
                LegacyPeriodPreview(
                    name = it.name,
                    startDate = it.startDate,
                    endDate = it.endDate,
                    recordCount = it.records.size,
                    originalEndWasOpen = it.originalEndWasOpen,
                )
            },
            alreadyImportedPeriodCount = already,
            newPeriodCount = incoming.size,
            conflicts = conflicts,
        )
    }

    private suspend fun readDocument(uri: Uri): ParsedLegacyBackup {
        val text = readText(uri)
        val zone = ZoneId.of(zoneId())
        val modified = queryLastModified(uri)
        val snapshotDay = if (modified != null) {
            Instant.ofEpochMilli(modified).atZone(zone).toLocalDate().toEpochDay()
        } else {
            Instant.ofEpochMilli(clockMillis()).atZone(zone).toLocalDate().toEpochDay()
        }
        return ParsedLegacyBackup(LegacyBackupCodec.parse(text, snapshotDay), snapshotDay)
    }

    private fun queryLastModified(uri: Uri): Long? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readText(uri: Uri, limit: Int = MAX_LEGACY_BYTES): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("无法打开所选旧版备份文件")
        return input.use { readLimited(it, limit) }
    }

    companion object {
        const val MAX_LEGACY_BYTES = 20 * 1024 * 1024
        private val incomeKeywords = Regex("""工资|薪资|薪酬|代发|salary""", RegexOption.IGNORE_CASE)

        fun classifyIncome(item: String): IncomeKind =
            if (incomeKeywords.containsMatchIn(item)) IncomeKind.SALARY else IncomeKind.OTHER_INCOME

        private fun readLimited(input: InputStream, limit: Int): String {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                require(total <= limit) { "备份文件超过 ${limit / (1024 * 1024)} MB 安全上限" }
                output.write(buffer, 0, read)
            }
            return output.toString(StandardCharsets.UTF_8.name()).removePrefix("\uFEFF")
        }
    }
}
