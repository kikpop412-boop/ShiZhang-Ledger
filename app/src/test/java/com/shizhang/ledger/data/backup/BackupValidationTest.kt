package com.shizhang.ledger.data.backup

import com.shizhang.ledger.data.local.AppSettingsEntity
import com.shizhang.ledger.data.local.CycleEntity
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupValidationTest {
    private fun data(cycles: List<CycleEntity>) = BackupData(
        cycles = cycles,
        accounts = emptyList(),
        categories = emptyList(),
        transactions = emptyList(),
        pending = emptyList(),
        claims = emptyList(),
        issues = emptyList(),
        rules = emptyList(),
        settings = AppSettingsEntity(),
    )

    @Test
    fun emptyButStructurallyCompleteBackupIsValid() {
        BackupManager.validate(data(emptyList()))
    }

    @Test
    fun overlappingCyclesInvalidateWholeBackup() {
        val cycles = listOf(
            CycleEntity("a", "A", 10, 20, 1, 1),
            CycleEntity("b", "B", 20, 30, 1, 1),
        )
        assertThrows(IllegalArgumentException::class.java) {
            BackupManager.validate(data(cycles))
        }
    }

    @Test
    fun duplicateIdentifiersInvalidateWholeBackup() {
        val cycles = listOf(
            CycleEntity("same", "A", 10, 20, 1, 1),
            CycleEntity("same", "B", 30, 40, 1, 1),
        )
        assertThrows(IllegalArgumentException::class.java) {
            BackupManager.validate(data(cycles))
        }
    }
}
