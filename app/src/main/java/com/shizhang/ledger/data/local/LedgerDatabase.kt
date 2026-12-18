package com.shizhang.ledger.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        CycleEntity::class,
        AccountEntity::class,
        CategoryEntity::class,
        LedgerTransactionEntity::class,
        PendingCaptureEntity::class,
        CaptureClaimEntity::class,
        CaptureIssueEntity::class,
        MerchantRuleEntity::class,
        AppSettingsEntity::class,
    ],
    version = LedgerDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(RoomConverters::class)
abstract class LedgerDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao

    companion object {
        const val VERSION = 4
        const val DATABASE_NAME = "shizhang.db"

        fun open(context: Context): LedgerDatabase =
            Room.databaseBuilder(context.applicationContext, LedgerDatabase::class.java, DATABASE_NAME)
                .addMigrations(*LedgerMigrations.ALL)
                .build()
    }
}
