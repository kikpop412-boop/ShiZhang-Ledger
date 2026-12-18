package com.shizhang.ledger.domain

import com.shizhang.ledger.domain.model.CycleWindow
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneyAndCycleTest {
    @Test
    fun money_parsesYuanToExactCents() {
        assertEquals(123_456L, Money.parseToCents("1,234.56元"))
        assertEquals(1L, Money.parseToCents("¥0.01"))
        assertEquals(10L, Money.parseToCents(".1"))
        assertEquals("1234.56", Money.plain(123_456))
    }

    @Test
    fun money_rejectsInvalidOrNonPositiveInput() {
        assertThrows(IllegalArgumentException::class.java) { Money.parseToCents("") }
        assertThrows(IllegalArgumentException::class.java) { Money.parseToCents("0") }
        assertThrows(IllegalArgumentException::class.java) { Money.parseToCents("-1") }
        assertThrows(IllegalArgumentException::class.java) { Money.parseToCents("1.234") }
        assertThrows(IllegalArgumentException::class.java) { Money.parseToCents("abc") }
    }

    @Test
    fun cycle_boundariesAreInclusiveAndAdjacentPeriodsDoNotOverlap() {
        val aStart = day("2026-11-18")
        val aEnd = day("2026-12-19")
        val a = CycleWindow("a", "A", aStart, aEnd)
        val existing = listOf(a)
        assertEquals("a", CycleRules.ownerOf(aStart, existing)?.id)
        assertEquals("a", CycleRules.ownerOf(aEnd, existing)?.id)
        assertNull(CycleRules.ownerOf(aEnd + 1, existing))

        val b = CycleDraft(name = "B", startDate = aEnd + 1, endDate = day("2027-01-16"))
        val after = CycleRules.validate(b, existing)
        assertEquals(2, after.size)
        assertEquals(32, a.days)
    }

    @Test
    fun cycle_overlapIsRejectedButGapIsAllowed() {
        val a = CycleWindow("a", "A", day("2026-11-18"), day("2026-12-19"))
        assertThrows(IllegalArgumentException::class.java) {
            CycleRules.validate(
                CycleDraft("b", "B", day("2026-12-19"), day("2027-01-16")),
                listOf(a),
            )
        }
        val withGap = CycleRules.validate(
            CycleDraft("b", "B", day("2026-12-21"), day("2027-01-16")),
            listOf(a),
        )
        assertNull(CycleRules.ownerOf(day("2026-12-20"), withGap))
    }

    @Test
    fun editingCycle_excludesItselfFromOverlapCheck() {
        val a = CycleWindow("a", "A", day("2026-11-18"), day("2026-12-19"))
        val edited = CycleRules.validate(
            CycleDraft("a", "改名后的 A", day("2026-11-01"), day("2026-12-31")),
            listOf(a),
        )
        assertEquals(61, edited.single().days)
        assertEquals("改名后的 A", edited.single().name)
    }

    @Test
    fun reversedOrBlankCycleIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CycleRules.validate(CycleDraft(name = " ", startDate = 10, endDate = 11), emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CycleRules.validate(CycleDraft(name = "反序", startDate = 12, endDate = 11), emptyList())
        }
    }

    private fun day(value: String): Long = LocalDate.parse(value).toEpochDay()
}
