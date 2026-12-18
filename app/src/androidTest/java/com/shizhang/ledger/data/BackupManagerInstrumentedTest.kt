package com.shizhang.ledger.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shizhang.ledger.data.backup.BackupManager
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.repository.RoomLedgerRepository
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.model.ParsedNotification
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import com.shizhang.ledger.domain.model.RecognitionState
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.domain.repository.TransactionDraft
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupManagerInstrumentedTest {
    private lateinit var context: Context
    private lateinit var database: LedgerDatabase
    private lateinit var repository: RoomLedgerRepository
    private lateinit var backups: BackupManager
    private val now = 1_800_000_000_000L
    private val date = LocalDate.parse("2026-04-10").toEpochDay()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomLedgerRepository(database)
        repository.ensureDefaults(now)
        backups = BackupManager(context, database)
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, BackupManager.SAFETY_BACKUP_NAME).delete()
    }

    @Test
    fun exportAndRestore_roundTripAllBusinessCollectionsAndKeepSafetyCopy(): Unit = runBlocking {
        repository.saveCycle(CycleDraft(name = "原始周期", startDate = date, endDate = date + 2), now)
        val transactionId = repository.saveTransaction(
            TransactionDraft(
                amountCents = 1_234,
                transactionType = TransactionType.EXPENSE,
                categoryId = "default-expense-0",
                accountId = RoomLedgerRepository.DEFAULT_CASH,
                merchant = "备份测试商户",
                note = "完整恢复",
                occurredAt = LocalDate.ofEpochDay(date).atTime(9, 30)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                timeZoneId = ZoneId.systemDefault().id,
            ),
            null,
            now,
        )
        repository.capture(
            ParsedNotification(
                channel = PendingChannel.WECHAT,
                packageName = "com.tencent.mm",
                notificationKey = "backup-key",
                postedAt = LocalDate.ofEpochDay(date).atTime(10, 0)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                amount = 500,
                merchant = "待确认商户",
                transactionType = ParsedTransactionType.EXPENSE,
                transactionNumber = "backup-order-9",
                recognitionState = RecognitionState.PARSED,
            ),
            now,
        )
        val text = backups.createBackupText(now)
        val parsed = backups.parseAndValidate(text)
        assertEquals(1, parsed.data.cycles.size)
        assertEquals(1, parsed.data.transactions.size)
        assertEquals(1, parsed.data.pending.size)
        assertEquals(transactionId, parsed.data.transactions.single().id)
        assertTrue(parsed.data.categories.isNotEmpty())
        assertTrue(parsed.data.claims.isNotEmpty())

        // Add data that must be replaced, then restore the earlier complete snapshot.
        repository.saveCycle(CycleDraft(name = "恢复时应被替换", startDate = date + 4, endDate = date + 5), now + 1)
        val file = File(context.cacheDir, "roundtrip-backup.json").apply { writeText(text) }
        val summary = backups.restore(Uri.fromFile(file), now + 2)
        assertEquals(1, summary.cycles)
        assertEquals(1, summary.transactions)
        assertEquals(listOf("原始周期"), database.ledgerDao().getCycles().map { it.name })
        assertEquals(transactionId, database.ledgerDao().getTransactions().single().id)
        assertEquals(1, database.ledgerDao().getPending().size)
        assertEquals(now + 2, database.ledgerDao().getSettings()?.lastRestoreAt)
        assertTrue(File(context.filesDir, BackupManager.SAFETY_BACKUP_NAME).isFile)
        assertTrue(repository.integrityProblems().isEmpty())
        val rollback = backups.restoreSafetyCopy(now + 3)
        assertEquals(2, rollback.cycles)
        assertTrue(database.ledgerDao().getCycles().any { it.name == "恢复时应被替换" })
        file.delete()
        Unit
    }

    @Test
    fun corruptedChecksumIsRejectedBeforeDatabaseChanges(): Unit = runBlocking {
        repository.saveCycle(CycleDraft(name = "原有数据", startDate = date, endDate = date + 1), now)
        val text = backups.createBackupText(now)
        val corrupted = text.replace("\"appVersion\": \"1.0.0\"", "\"appVersion\": \"tampered\"")
        val file = File(context.cacheDir, "corrupt-backup.json").apply { writeText(corrupted) }
        // appVersion is outside the data checksum, so corrupt business data for this check.
        val badBusinessData = text.replace("\"name\": \"原有数据\"", "\"name\": \"篡改周期\"")
            .replace("\"exportedAt\": $now", "\"exportedAt\": ${now + 1}")
        val trulyCorrupt = File(context.cacheDir, "bad-business-backup.json").apply { writeText(badBusinessData) }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { backups.restore(Uri.fromFile(trulyCorrupt), now + 5) }
        }
        assertEquals(listOf("原有数据"), database.ledgerDao().getCycles().map { it.name })
        file.delete()
        trulyCorrupt.delete()
        Unit
    }
}
