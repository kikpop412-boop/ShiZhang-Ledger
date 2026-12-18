package com.shizhang.ledger.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shizhang.ledger.data.local.LedgerDatabase
import com.shizhang.ledger.data.local.MerchantRuleEntity
import com.shizhang.ledger.data.repository.RoomLedgerRepository
import com.shizhang.ledger.domain.CycleDraft
import com.shizhang.ledger.domain.model.IncomeKind
import com.shizhang.ledger.domain.model.ParsedNotification
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import com.shizhang.ledger.domain.model.PendingStatus
import com.shizhang.ledger.domain.model.RecognitionState
import com.shizhang.ledger.domain.model.RuleChannel
import com.shizhang.ledger.domain.model.TransactionSource
import com.shizhang.ledger.domain.model.TransactionType
import com.shizhang.ledger.domain.repository.CaptureWriteResult
import com.shizhang.ledger.domain.repository.TransactionDraft
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomLedgerRepositoryTest {
    private lateinit var database: LedgerDatabase
    private lateinit var repository: RoomLedgerRepository
    private val now = 1_800_000_000_000L
    private val day0 = LocalDate.parse("2026-03-01").toEpochDay()

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomLedgerRepository(database)
        repository.ensureDefaults(now)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun cycleCreateEditDelete_reassignsWithoutDeletingLedgerRows() = runBlocking {
        val cycleId = repository.saveCycle(CycleDraft(name = "自定周期", startDate = day0, endDate = day0 + 4), now)
        val transactionId = repository.saveTransaction(expense(day0 + 2), null, now)
        assertEquals(cycleId, database.ledgerDao().getTransaction(transactionId)?.cycleId)

        val gapId = repository.saveTransaction(expense(day0 + 7), null, now)
        assertNull(database.ledgerDao().getTransaction(gapId)?.cycleId)

        repository.saveCycle(CycleDraft(cycleId, "缩短后的周期", day0, day0 + 1), now + 1)
        assertNull(database.ledgerDao().getTransaction(transactionId)?.cycleId)
        assertNotNull(database.ledgerDao().getTransaction(transactionId))

        repository.saveCycle(CycleDraft(cycleId, "重新延长", day0, day0 + 3), now + 2)
        assertEquals(cycleId, database.ledgerDao().getTransaction(transactionId)?.cycleId)
        assertNull(database.ledgerDao().getTransaction(gapId)?.cycleId)

        repository.deleteCycle(cycleId, now + 3)
        assertTrue(database.ledgerDao().getCycles().isEmpty())
        assertEquals(2, database.ledgerDao().getTransactions().size)
        assertTrue(database.ledgerDao().getTransactions().all { it.cycleId == null })
    }

    @Test
    fun overlappingCycleSave_rollsBackAndKeepsExistingCycle() = runBlocking {
        repository.saveCycle(CycleDraft(name = "A", startDate = day0, endDate = day0 + 4), now)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.saveCycle(CycleDraft(name = "B", startDate = day0 + 4, endDate = day0 + 8), now)
            }
        }
        assertEquals(listOf("A"), database.ledgerDao().getCycles().map { it.name })
        assertTrue(repository.integrityProblems().isEmpty())
    }

    @Test
    fun changingTransactionTime_recomputesOwnershipIntoGapAndOtherCycle() = runBlocking {
        val a = repository.saveCycle(CycleDraft(name = "A", startDate = day0, endDate = day0 + 2), now)
        val b = repository.saveCycle(CycleDraft(name = "B", startDate = day0 + 4, endDate = day0 + 6), now)
        val id = repository.saveTransaction(expense(day0 + 1), null, now)
        assertEquals(a, database.ledgerDao().getTransaction(id)?.cycleId)

        repository.saveTransaction(expense(day0 + 5), id, now + 1)
        assertEquals(b, database.ledgerDao().getTransaction(id)?.cycleId)
        repository.saveTransaction(expense(day0 + 3), id, now + 2)
        assertNull(database.ledgerDao().getTransaction(id)?.cycleId)
        assertEquals(1, database.ledgerDao().getTransactions().size)
    }

    @Test
    fun confirmingSameCaptureTwice_createsExactlyOneFormalTransaction() = runBlocking {
        repository.saveCycle(CycleDraft(name = "确认测试", startDate = day0, endDate = day0 + 5), now)
        val parsed = notification("order-salary-1", ParsedTransactionType.SALARY, 880_000)
        assertEquals(CaptureWriteResult.INSERTED, repository.capture(parsed, now))
        val pending = database.ledgerDao().getPending().single()
        val draft = draftForPending(pending.id, pending.occurredAt, TransactionType.INCOME)

        val formalId = repository.confirmPending(pending.id, draft, now + 1)
        assertNotNull(database.ledgerDao().getTransaction(formalId))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.confirmPending(pending.id, draft, now + 2) }
        }
        assertEquals(1, database.ledgerDao().getTransactions().size)
        assertEquals(PendingStatus.CONFIRMED, database.ledgerDao().getPendingCapture(pending.id)?.status)
        assertEquals(CaptureWriteResult.SUPPRESSED, repository.capture(parsed, now + 3))
        assertEquals(1, database.ledgerDao().getTransactions().size)
        assertEquals(1, database.ledgerDao().getPending().size)
    }

    @Test
    fun failedBatchConfirmation_rollsBackEveryRowIncludingEarlierValidItems() = runBlocking {
        repository.saveCycle(CycleDraft(name = "批量", startDate = day0, endDate = day0 + 5), now)
        repository.capture(notification("order-1", ParsedTransactionType.EXPENSE, 1_000), now)
        repository.capture(notification("order-2", ParsedTransactionType.EXPENSE, 2_000), now + 1)
        val pending = database.ledgerDao().getPending().sortedBy { it.transactionNumber }
        val entries = linkedMapOf(
            pending[0].id to draftForPending(pending[0].id, pending[0].occurredAt, TransactionType.EXPENSE),
            pending[1].id to draftForPending(pending[1].id, pending[1].occurredAt, TransactionType.EXPENSE),
            "missing-id" to draftForPending(pending[1].id, pending[1].occurredAt, TransactionType.EXPENSE),
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.confirmPendingBatch(entries, now + 5) }
        }
        assertTrue(database.ledgerDao().getTransactions().isEmpty())
        assertTrue(database.ledgerDao().getPending().all { it.status == PendingStatus.PENDING && it.ledgerTransactionId == null })
    }

    @Test
    fun sameNotificationUpdate_coalescesAndUserEditedPendingIsNotOverwritten() = runBlocking {
        val parsed = notification("same-notification", ParsedTransactionType.EXPENSE, 2_500)
        repository.capture(parsed, now)
        val first = database.ledgerDao().getPending().single()
        val edit = com.shizhang.ledger.domain.repository.PendingDraft(
            amountCents = 2_600,
            merchant = "用户改过的商户",
            occurredAt = first.occurredAt,
            timeZoneId = first.timeZoneId,
            parsedType = first.parsedType,
            recommendedCategoryId = first.recommendedCategoryId,
            recommendedAccountId = first.recommendedAccountId,
        )
        repository.editPending(first.id, edit)
        assertEquals(CaptureWriteResult.SUPPRESSED, repository.capture(parsed, now + 10))
        val after = database.ledgerDao().getPendingCapture(first.id)
        assertEquals(2_600L, after?.amountCents)
        assertEquals("用户改过的商户", after?.merchant)
        assertEquals(1, database.ledgerDao().getPending().size)
    }

    @Test
    fun enabledMerchantRule_suggestsFormalTypeCategoryAndAccountWithoutPosting() = runBlocking {
        repository.saveRule(
            MerchantRuleEntity(
                id = "rule-coffee",
                name = "咖啡店分类",
                channel = RuleChannel.WECHAT,
                merchantPattern = "星巴克",
                targetType = TransactionType.EXPENSE,
                categoryId = "default-expense-0",
                accountId = RoomLedgerRepository.DEFAULT_WECHAT,
                priority = 10,
                enabled = true,
                createdAt = now,
                updatedAt = now,
            ),
        )
        repository.capture(
            notification("unknown-merchant-order", ParsedTransactionType.UNKNOWN, 3_600)
                .copy(merchant = "星巴克咖啡"),
            now,
        )
        val pending = database.ledgerDao().getPending().single()
        assertEquals(TransactionType.EXPENSE, pending.recommendedTransactionType)
        assertEquals("default-expense-0", pending.recommendedCategoryId)
        assertEquals(RoomLedgerRepository.DEFAULT_WECHAT, pending.recommendedAccountId)
        assertTrue(database.ledgerDao().getTransactions().isEmpty())
    }

    @Test
    fun closingActiveCycle_createsNextAndCarriesPositiveBalanceAsOtherIncome() = runBlocking {
        val today = day0 + 3
        val oldId = repository.saveCycle(
            CycleDraft(name = "当前周期 A", startDate = day0, endDate = day0 + 9),
            now,
        )
        val salaryId = repository.saveTransaction(
            draft(1_000_000, TransactionType.INCOME, IncomeKind.SALARY, "default-income-0", day0 + 1),
            null,
            now,
        )
        repository.saveTransaction(
            draft(400_000, TransactionType.EXPENSE, null, "default-expense-0", day0 + 2),
            null,
            now,
        )
        repository.saveTransaction(
            draft(50_000, TransactionType.REFUND, null, "default-expense-0", day0 + 3, linkedId = salaryId)
                .copy(linkedTransactionId = null),
            null,
            now,
        )
        val futureId = repository.saveTransaction(
            draft(120_000, TransactionType.EXPENSE, null, "default-expense-0", day0 + 6, merchant = "未来支出"),
            null,
            now,
        )
        val result = repository.closeCycleAndStartNext(
            cycleId = oldId,
            nextName = "下一周期",
            nextEndDate = day0 + 13,
            todayEpochDay = today,
            now = now + 10,
        )
        assertEquals(650_000, result.carriedBalanceCents)
        val old = database.ledgerDao().getCycle(oldId)!!
        val next = database.ledgerDao().getCycle(result.nextCycleId)!!
        assertEquals(today, old.endDate)
        assertEquals(now + 10, old.closedAt)
        assertEquals(next.id, old.nextCycleId)
        assertEquals(result.carryoverTransactionId, old.carryoverTransactionId)
        assertEquals(today + 1, next.startDate)
        assertEquals(oldId, next.previousCycleId)
        val carry = database.ledgerDao().getTransaction(result.carryoverTransactionId!!)!!
        assertEquals(650_000, carry.amountCents)
        assertEquals(TransactionType.INCOME, carry.transactionType)
        assertEquals(IncomeKind.OTHER_INCOME, carry.incomeKind)
        assertEquals(TransactionSource.CARRYOVER, carry.source)
        assertEquals(next.id, carry.cycleId)
        assertEquals(today + 1, carry.localDate)
        assertEquals(RoomLedgerRepository.CARRYOVER_INCOME_CATEGORY, carry.categoryId)
        assertEquals(RoomLedgerRepository.CARRYOVER_ACCOUNT_ID, carry.accountId)
        assertEquals(next.id, database.ledgerDao().getTransaction(futureId)?.cycleId)
        assertEquals(2, database.ledgerDao().getTransactions().count { it.cycleId == next.id })
        assertEquals(next.id, database.ledgerDao().getSettings()?.defaultCycleId)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.closeCycleAndStartNext(oldId, "重复", day0 + 13, today, now + 11)
            }
        }
        assertEquals(1, database.ledgerDao().getTransactions().count { it.source == TransactionSource.CARRYOVER })
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                repository.saveCycle(
                    CycleDraft(oldId, old.name, day0, day0 + 2),
                    now + 12,
                )
            }
        }
        Unit
    }

    @Test
    fun closingDeficitCycle_carriesAsExpenseAndConflictRollsBackWholeClosure() = runBlocking {
        val today = day0 + 2
        val oldId = repository.saveCycle(
            CycleDraft(name = "赤字周期", startDate = day0, endDate = day0 + 5),
            now,
        )
        repository.saveTransaction(
            draft(200_000, TransactionType.INCOME, IncomeKind.OTHER_INCOME, "default-income-1", day0),
            null,
            now,
        )
        repository.saveTransaction(
            draft(700_000, TransactionType.EXPENSE, null, "default-expense-0", day0 + 1),
            null,
            now,
        )
        val otherId = repository.saveCycle(
            CycleDraft(name = "已安排的后续周期", startDate = day0 + 10, endDate = day0 + 12),
            now,
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.closeCycleAndStartNext(oldId, "冲突周期", day0 + 11, today, now + 1)
            }
        }
        assertEquals(day0 + 5, database.ledgerDao().getCycle(oldId)?.endDate)
        assertEquals(null, database.ledgerDao().getCycle(oldId)?.closedAt)
        assertEquals(2, database.ledgerDao().getCycles().size)
        assertTrue(database.ledgerDao().getTransactions().none { it.source == TransactionSource.CARRYOVER })
        assertEquals(otherId, database.ledgerDao().getCycle(otherId)?.id)

        val result = repository.closeCycleAndStartNext(oldId, "接续周期", day0 + 9, today, now + 2)
        assertEquals(-500_000, result.carriedBalanceCents)
        val carry = database.ledgerDao().getTransaction(result.carryoverTransactionId!!)!!
        assertEquals(500_000, carry.amountCents)
        assertEquals(TransactionType.EXPENSE, carry.transactionType)
        assertEquals(null, carry.incomeKind)
        assertEquals(RoomLedgerRepository.CARRYOVER_DEFICIT_CATEGORY, carry.categoryId)
        assertEquals(TransactionSource.CARRYOVER, carry.source)
        Unit
    }

    private fun expense(epochDay: Long) = TransactionDraft(
        amountCents = 3_200,
        transactionType = TransactionType.EXPENSE,
        categoryId = "default-expense-0",
        accountId = RoomLedgerRepository.DEFAULT_CASH,
        merchant = "测试商户",
        note = "",
        occurredAt = LocalDate.ofEpochDay(epochDay).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        timeZoneId = ZoneId.systemDefault().id,
    )

    private fun draft(
        amount: Long,
        type: TransactionType,
        incomeKind: IncomeKind?,
        categoryId: String?,
        epochDay: Long,
        merchant: String = "测试交易",
        linkedId: String? = null,
    ) = TransactionDraft(
        amountCents = amount,
        transactionType = type,
        incomeKind = incomeKind,
        categoryId = categoryId,
        accountId = RoomLedgerRepository.DEFAULT_CASH,
        merchant = merchant,
        note = "",
        occurredAt = LocalDate.ofEpochDay(epochDay).atTime(12, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        timeZoneId = ZoneId.systemDefault().id,
        linkedTransactionId = linkedId,
    )

    private fun notification(
        number: String,
        type: ParsedTransactionType,
        amount: Long,
    ) = ParsedNotification(
        channel = PendingChannel.WECHAT,
        packageName = "com.tencent.mm",
        notificationKey = "key-$number",
        postedAt = LocalDate.ofEpochDay(day0).atTime(10, 0)
            .plusMinutes((number.hashCode() and 15).toLong())
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        amount = amount,
        merchant = "测试商户",
        transactionType = type,
        transactionNumber = number,
        recognitionState = RecognitionState.PARSED,
    )

    private suspend fun draftForPending(id: String, occurredAt: Long, type: TransactionType) = TransactionDraft(
        amountCents = database.ledgerDao().getPendingCapture(id)!!.amountCents!!,
        transactionType = type,
        incomeKind = if (type == TransactionType.INCOME) IncomeKind.SALARY else null,
        categoryId = if (type == TransactionType.INCOME) "default-income-0" else "default-expense-0",
        accountId = RoomLedgerRepository.DEFAULT_WECHAT,
        merchant = "测试商户",
        note = "",
        occurredAt = occurredAt,
        timeZoneId = ZoneId.systemDefault().id,
    )
}
