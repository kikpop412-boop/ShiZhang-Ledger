package com.shizhang.ledger.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shizhang.ledger.data.backup.LegacyBackupImporter
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.local.LedgerCategoryPresets
import com.shizhang.ledger.data.repository.RoomLedgerRepository
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.TransactionType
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
class LegacyBackupImporterTest {
    private lateinit var context: Context
    private lateinit var database: LedgerDatabase
    private lateinit var repository: RoomLedgerRepository
    private lateinit var importer: LegacyBackupImporter
    private lateinit var file: File
    private val now = 1_800_000_000_000L
    private val snapshotDay = LocalDate.parse("2026-01-05").toEpochDay()
    private val json = """
        {
          "periods": [
            {
              "start": "2026-01-01",
              "end": "2026-01-02",
              "records": [
                {"date":"2026-01-01","item":"午饭","amount":12.34},
                {"date":"2026-01-02","item":"工资到账","amount":1000.5,"type":"income"}
              ]
            },
            {
              "start": "2026-01-03",
              "end": null,
              "records": [
                {"date":"2026-01-03","item":"咖啡","amount":0.1,"type":"expense"}
              ]
            }
          ]
        }
    """.trimIndent()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomLedgerRepository(database)
        repository.ensureDefaults(now)
        importer = LegacyBackupImporter(
            context = context,
            database = database,
            clockMillis = { now },
            zoneId = { "Asia/Shanghai" },
        )
        file = File(context.cacheDir, "legacy-test-${System.nanoTime()}.json").apply {
            writeText(json)
            setLastModified(
                LocalDate.ofEpochDay(snapshotDay).atTime(12, 0)
                    .atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(),
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
        file.delete()
    }

    @Test
    fun previewAndImport_mapYuanToCentsKeepItemsAndAreIdempotent() = runBlocking {
        val uri = Uri.fromFile(file)
        val preview = importer.preview(uri)
        assertEquals(2, preview.periodCount)
        assertEquals(3, preview.recordCount)
        assertEquals(2, preview.expenseCount)
        assertEquals(1, preview.incomeCount)
        assertEquals(1, preview.openPeriodCount)
        assertTrue(preview.canMerge)

        val result = importer.import(uri, now + 1)
        assertEquals(2, result.addedCycles)
        assertEquals(3, result.addedTransactions)
        val cycles = database.ledgerDao().getCycles().sortedBy { it.startDate }
        assertEquals(2, cycles.size)
        assertEquals(preview.periods.last().endDate, cycles.last().endDate)
        assertTrue(cycles.last().endDate >= LocalDate.parse("2026-01-03").toEpochDay())
        assertTrue(cycles.last().name.contains("原未设结束日"))
        val rows = database.ledgerDao().getTransactions().associateBy { it.merchant }
        assertEquals(1_234L, rows["午饭"]?.amountCents)
        assertEquals(TransactionType.EXPENSE, rows["午饭"]?.transactionType)
        assertEquals(LedgerCategoryPresets.FOOD, rows["午饭"]?.categoryId)
        assertEquals(100_050L, rows["工资到账"]?.amountCents)
        assertEquals(IncomeKind.SALARY, rows["工资到账"]?.incomeKind)
        assertEquals(LedgerCategoryPresets.SALARY, rows["工资到账"]?.categoryId)
        assertEquals(10L, rows["咖啡"]?.amountCents)
        assertEquals(LedgerCategoryPresets.FOOD, rows["咖啡"]?.categoryId)
        assertEquals(cycles.first().id, rows["午饭"]?.cycleId)
        assertEquals(cycles.last().id, rows["咖啡"]?.cycleId)
        assertTrue(repository.integrityProblems().isEmpty())

        val repeatedPreview = importer.preview(uri)
        assertEquals(2, repeatedPreview.alreadyImportedPeriodCount)
        assertEquals(0, repeatedPreview.newPeriodCount)
        val repeated = importer.import(uri, now + 2)
        assertEquals(0, repeated.addedCycles)
        assertEquals(0, repeated.addedTransactions)
        assertEquals(2, repeated.skippedExistingCycles)
        assertEquals(3, repeated.skippedExistingRecords)
        assertEquals(2, database.ledgerDao().getCycles().size)
        assertEquals(3, database.ledgerDao().getTransactions().size)
        Unit
    }

    @Test
    fun overlappingCurrentCycleBlocksAllWritesAndReportsConflict() = runBlocking {
        repository.saveCycle(
            CycleDraft(name = "当前测试周期", startDate = snapshotDay - 4, endDate = snapshotDay - 4),
            now,
        )
        val uri = Uri.fromFile(file)
        val preview = importer.preview(uri)
        assertTrue(preview.conflicts.isNotEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { importer.import(uri, now + 1) }
        }
        assertEquals(listOf("当前测试周期"), database.ledgerDao().getCycles().map { it.name })
        assertTrue(database.ledgerDao().getTransactions().isEmpty())
        Unit
    }
}
