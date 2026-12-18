package com.shizhang.ledger.data.backup

import com.shizhang.ledger.domain.model.IncomeKind
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyBackupCodecTest {
    private val snapshotDay = day("2026-01-05")
    private val valid = """
        {
          "periods": [
            {
              "start": "2026-01-01",
              "end": "2026-01-02",
              "records": [
                {"date":"2026-01-01","item":"午饭","amount":12.34},
                {"date":"2026-01-02","item":"一月工资","amount":1000.5,"type":"income"}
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

    @Test
    fun parsesOldShapeWithExactYuanToCentsConversion() {
        val document = LegacyBackupCodec.parse(valid, snapshotDay)
        assertEquals(2, document.periods.size)
        assertEquals(3, document.recordCount)
        assertEquals(2, document.expenseCount)
        assertEquals(1, document.incomeCount)
        assertEquals(listOf(1_234L, 100_050L), document.periods.first().records.map { it.amountCents })
        assertEquals(10L, document.periods.last().records.single().amountCents)
        assertEquals(LegacyRecordKind.EXPENSE, document.periods.first().records.first().kind)
        assertEquals(LegacyRecordKind.INCOME, document.periods.first().records.last().kind)
        assertEquals(IncomeKind.SALARY, LegacyBackupImporter.classifyIncome("一月工资"))
    }

    @Test
    fun openPeriodGetsExplicitSnapshotEndAndIsMarked() {
        val period = LegacyBackupCodec.parse(valid, snapshotDay).periods.last()
        assertTrue(period.originalEndWasOpen)
        assertEquals(snapshotDay, period.endDate)
        assertEquals(1, LegacyBackupCodec.parse(valid, snapshotDay).openPeriodCount)
    }

    @Test
    fun deterministicIdsMakeTheSameFileRecognizable() {
        val first = LegacyBackupCodec.parse(valid, snapshotDay)
        val second = LegacyBackupCodec.parse(valid, snapshotDay)
        assertEquals(first.periods.map { it.cycleId }, second.periods.map { it.cycleId })
        assertEquals(
            first.periods.flatMap { period -> period.records.map { it.transactionId } },
            second.periods.flatMap { period -> period.records.map { it.transactionId } },
        )
    }

    @Test
    fun detectsLegacyButNotNewFullBackup() {
        assertTrue(LegacyBackupCodec.isLegacyRoot(valid))
        assertFalse(LegacyBackupCodec.isLegacyRoot("""{"format":"shizhang-backup","data":{}}"""))
        assertFalse(LegacyBackupCodec.isLegacyRoot("not json"))
    }

    @Test
    fun rejectsSubCentNegativeStringAndUnknownTypes() {
        assertThrows(IllegalArgumentException::class.java) {
            LegacyBackupCodec.parse(single("1.234"), snapshotDay)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LegacyBackupCodec.parse(single("-1.00"), snapshotDay)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LegacyBackupCodec.parse(single("\"1.00\""), snapshotDay)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LegacyBackupCodec.parse(
                """{"periods":[{"start":"2026-01-01","end":"2026-01-01","records":[{"date":"2026-01-01","item":"x","amount":1,"type":"refund"}]}]}""",
                snapshotDay,
            )
        }
    }

    @Test
    fun rejectsRecordOutsideDeclaredPeriodAndOverlappingPeriods() {
        assertThrows(IllegalArgumentException::class.java) {
            LegacyBackupCodec.parse(
                """{"periods":[{"start":"2026-01-01","end":"2026-01-01","records":[{"date":"2026-01-02","item":"x","amount":1}]}]}""",
                snapshotDay,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LegacyBackupCodec.parse(
                """{"periods":[{"start":"2026-01-01","end":"2026-01-03","records":[]},{"start":"2026-01-03","end":"2026-01-05","records":[]}]}""",
                snapshotDay,
            )
        }
    }

    private fun single(amountJson: String) = """
        {"periods":[{"start":"2026-01-01","end":"2026-01-01","records":[
          {"date":"2026-01-01","item":"测试","amount":$amountJson}
        ]}]}
    """.trimIndent()

    private fun day(value: String): Long = LocalDate.parse(value).toEpochDay()

}
