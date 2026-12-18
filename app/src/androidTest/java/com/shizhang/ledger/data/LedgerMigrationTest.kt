package com.shizhang.ledger.data

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.local.LedgerCategoryPresets
import com.shizhang.ledger.data.local.LedgerMigrations
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LedgerMigrationTest {
    private val databaseName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LedgerDatabase::class.java,
    )

    @Test
    fun migration1To4_preservesRowsAndAddsRuleSuggestionAndClosureFields() {
        helper.createDatabase(databaseName, 1).use { database ->
            insertLegacyPending(database)
            database.execSQL(
                "INSERT INTO cycles (id, name, startDate, endDate, createdAt, updatedAt) " +
                    "VALUES ('legacy-cycle', '旧周期', 20000, 20010, 1800000000000, 1800000000000)",
            )
        }

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            4,
            true,
            LedgerMigrations.MIGRATION_1_2,
            LedgerMigrations.MIGRATION_2_3,
            LedgerMigrations.MIGRATION_3_4,
        )
        migrated.use { database ->
            database.query(
                "SELECT id, merchant, recommendedTransactionType FROM pending_captures",
            ).use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("legacy-pending", cursor.getString(0))
                assertEquals("旧记录", cursor.getString(1))
                assertEquals(null, cursor.getString(2))
            }
            database.execSQL(
                "UPDATE pending_captures SET recommendedTransactionType = 'EXPENSE' WHERE id = 'legacy-pending'",
            )
            database.query(
                "SELECT recommendedTransactionType FROM pending_captures WHERE id = 'legacy-pending'",
            ).use { cursor ->
                cursor.moveToFirst()
                assertEquals("EXPENSE", cursor.getString(0))
            }
            database.query(
                "SELECT name, closedAt, nextCycleId, carryoverTransactionId, previousCycleId " +
                    "FROM cycles WHERE id = 'legacy-cycle'",
            ).use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("旧周期", cursor.getString(0))
                assertEquals(true, cursor.isNull(1))
                assertEquals(true, cursor.isNull(2))
                assertEquals(true, cursor.isNull(3))
                assertEquals(true, cursor.isNull(4))
            }
            database.query(
                "SELECT name FROM categories WHERE id = '${LedgerCategoryPresets.ENTERTAINMENT}'",
            ).use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("休闲娱乐", cursor.getString(0))
            }
        }
        ApplicationProvider.getApplicationContext<Context>()
            .deleteDatabase(databaseName)
    }

    @Test
    fun migration3To4_addsCuratedCategoriesAndReclassifiesOnlyImportedRows() {
        val migrationDatabase = "migration-test-v3.db"
        helper.createDatabase(migrationDatabase, 3).use { database ->
            database.execSQL(
                """
                INSERT INTO categories (id, name, kind, colorArgb, sortOrder, isArchived, createdAt, updatedAt)
                VALUES ('default-expense-2', '购物', 'EXPENSE', 1, 2, 0, 1, 1)
                """.trimIndent(),
            )
            database.execSQL(
                """
                INSERT INTO categories (id, name, kind, colorArgb, sortOrder, isArchived, createdAt, updatedAt)
                VALUES ('default-expense-7', '其他', 'EXPENSE', 1, 7, 0, 1, 1)
                """.trimIndent(),
            )
            database.execSQL(
                """
                INSERT INTO accounts (id, name, type, colorArgb, sortOrder, isArchived, createdAt, updatedAt)
                VALUES ('legacy-account', '现金', 'CASH', 1, 0, 0, 1, 1)
                """.trimIndent(),
            )
            database.execSQL(
                """
                INSERT INTO cycles
                    (id, name, startDate, endDate, createdAt, updatedAt, closedAt, nextCycleId,
                     carryoverTransactionId, previousCycleId)
                VALUES ('legacy-cycle', '旧周期', 20000, 20010, 1, 1, NULL, NULL, NULL, NULL)
                """.trimIndent(),
            )
            insertImportedTransaction(database, "legacy-tx-lunch", "EXPENSE", null, "午饭")
            insertImportedTransaction(database, "legacy-tx-game", "EXPENSE", null, "游戏")
            insertImportedTransaction(database, "legacy-tx-ai", "EXPENSE", null, "AI 会员")
            insertImportedTransaction(database, "legacy-tx-salary", "INCOME", "SALARY", "工资")
            insertImportedTransaction(database, "legacy-tx-other", "INCOME", "OTHER_INCOME", "报销")
            insertImportedTransaction(database, "manual-row", "EXPENSE", null, "游戏")
        }

        helper.runMigrationsAndValidate(
            migrationDatabase,
            4,
            true,
            LedgerMigrations.MIGRATION_3_4,
        ).use { database ->
            database.query(
                "SELECT id, categoryId FROM ledger_transactions ORDER BY id",
            ).use { cursor ->
                val categories = buildMap {
                    while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
                }
                assertEquals(LedgerCategoryPresets.FOOD, categories["legacy-tx-lunch"])
                assertEquals(LedgerCategoryPresets.ENTERTAINMENT, categories["legacy-tx-game"])
                assertEquals(LedgerCategoryPresets.ENTERTAINMENT, categories["legacy-tx-ai"])
                assertEquals(LedgerCategoryPresets.SALARY, categories["legacy-tx-salary"])
                assertEquals(LedgerCategoryPresets.OTHER_INCOME, categories["legacy-tx-other"])
                assertEquals(LedgerCategoryPresets.OTHER_EXPENSE, categories["manual-row"])
            }
            database.query(
                "SELECT name FROM categories WHERE id = '${LedgerCategoryPresets.DAILY_SHOPPING}'",
            ).use { cursor ->
                cursor.moveToFirst()
                assertEquals("日用购物", cursor.getString(0))
            }
            database.query(
                "SELECT name FROM categories WHERE id = '${LedgerCategoryPresets.GARDENING}'",
            ).use { cursor ->
                cursor.moveToFirst()
                assertEquals("花卉园艺", cursor.getString(0))
            }
        }
        ApplicationProvider.getApplicationContext<Context>()
            .deleteDatabase(migrationDatabase)
    }

    private fun insertImportedTransaction(
        database: SupportSQLiteDatabase,
        id: String,
        type: String,
        incomeKind: String?,
        merchant: String,
    ) {
        database.execSQL(
            """
            INSERT INTO ledger_transactions (
                id, amountCents, transactionType, incomeKind, categoryId, accountId,
                targetAccountId, merchant, note, occurredAt, timeZoneId, localDate,
                createdAt, updatedAt, cycleId, source, linkedTransactionId, pendingCaptureId
            ) VALUES (?, 100, ?, ?, 'default-expense-7', 'legacy-account',
                      NULL, ?, '', 1800000000000, 'Asia/Shanghai', 20001,
                      1, 1, 'legacy-cycle', 'MANUAL', NULL, NULL)
            """.trimIndent(),
            arrayOf<Any?>(id, type, incomeKind, merchant),
        )
    }

    private fun insertLegacyPending(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            INSERT INTO pending_captures (
                id, channel, packageName, notificationKey, fingerprint, amountCents,
                merchant, occurredAt, timeZoneId, localDate, parsedType, transactionNumber,
                recognitionState, issue, recommendedCategoryId, recommendedAccountId,
                status, ledgerTransactionId, userModified, capturedAt, lastSeenAt, resolvedAt
            ) VALUES (
                'legacy-pending', 'WECHAT', 'com.tencent.mm', 'legacy-key', 'legacy-fingerprint', 1200,
                '旧记录', 1800000000000, 'Asia/Shanghai', 20615, 'EXPENSE', NULL,
                'PARSED', NULL, NULL, NULL,
                'PENDING', NULL, 0, 1800000000000, 1800000000000, NULL
            )
            """.trimIndent(),
        )
    }
}
