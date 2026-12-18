package com.shizhang.ledger.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.migration.Migration

/**
 * Every future schema version adds an explicit, tested Migration here.
 * The database is deliberately never opened with fallbackToDestructiveMigration().
 */
object LedgerMigrations {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL(
                "ALTER TABLE pending_captures ADD COLUMN recommendedTransactionType TEXT DEFAULT NULL",
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE cycles ADD COLUMN closedAt INTEGER DEFAULT NULL")
            database.execSQL("ALTER TABLE cycles ADD COLUMN nextCycleId TEXT DEFAULT NULL")
            database.execSQL("ALTER TABLE cycles ADD COLUMN carryoverTransactionId TEXT DEFAULT NULL")
            database.execSQL("ALTER TABLE cycles ADD COLUMN previousCycleId TEXT DEFAULT NULL")
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(database: SupportSQLiteDatabase) {
            val now = System.currentTimeMillis()
            ensureCategoryPresets(database, now)
            reclassifyImportedTransactions(database, now)
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

    private fun ensureCategoryPresets(database: SupportSQLiteDatabase, now: Long) {
        for (preset in LedgerCategoryPresets.all) {
            database.execSQL(
                """
                INSERT OR IGNORE INTO categories
                    (id, name, kind, colorArgb, sortOrder, isArchived, createdAt, updatedAt)
                VALUES (?, ?, ?, ?, ?, 0, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    preset.id,
                    preset.name,
                    preset.kind.name,
                    preset.colorArgb,
                    preset.sortOrder,
                    now,
                    now,
                ),
            )
            database.execSQL(
                """
                UPDATE categories
                SET name = ?, kind = ?, colorArgb = ?, sortOrder = ?, isArchived = 0, updatedAt = ?
                WHERE id = ?
                """.trimIndent(),
                arrayOf<Any?>(
                    preset.name,
                    preset.kind.name,
                    preset.colorArgb,
                    preset.sortOrder,
                    now,
                    preset.id,
                ),
            )
        }
    }

    private fun reclassifyImportedTransactions(database: SupportSQLiteDatabase, now: Long) {
        val updates = mutableListOf<Pair<String, String>>()
        database.query(
            """
            SELECT id, transactionType, incomeKind, merchant
            FROM ledger_transactions
            WHERE id LIKE 'legacy-tx-%' AND source = 'MANUAL'
            """.trimIndent(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val type = cursor.getString(1)
                val incomeKind = if (cursor.isNull(2)) null else cursor.getString(2)
                val merchant = cursor.getString(3)
                val categoryId = when (type) {
                    "INCOME" -> if (incomeKind == "SALARY") {
                        LedgerCategoryPresets.SALARY
                    } else {
                        LedgerCategoryPresets.OTHER_INCOME
                    }
                    "EXPENSE", "REFUND" -> LedgerCategoryPresets.forExpense(merchant).id
                    else -> null
                }
                if (categoryId != null) updates += id to categoryId
            }
        }
        for ((id, categoryId) in updates) {
            database.execSQL(
                "UPDATE ledger_transactions SET categoryId = ?, updatedAt = ? WHERE id = ?",
                arrayOf<Any?>(categoryId, now, id),
            )
        }
    }
}
