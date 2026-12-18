package com.shizhang.ledger.data.local

import com.shizhang.ledger.domain.model.CategoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerCategoryPresetsTest {
    @Test
    fun builtInCategoriesHaveStableUniqueIdsAndConsistentKinds() {
        assertEquals(LedgerCategoryPresets.all.size, LedgerCategoryPresets.all.map { it.id }.toSet().size)
        assertEquals(LedgerCategoryPresets.all.size, LedgerCategoryPresets.all.map { it.name }.toSet().size)
        assertEquals(CategoryKind.INCOME, LedgerCategoryPresets.forIncome().kind)
        assertEquals(CategoryKind.INCOME, LedgerCategoryPresets.forOtherIncome().kind)
        assertTrue(LedgerCategoryPresets.all.all { it.id.isNotBlank() && it.name.isNotBlank() })
    }

    @Test
    fun legacyItemNamesMapToSpecificCategories() {
        assertEquals(LedgerCategoryPresets.FOOD, LedgerCategoryPresets.forExpense("早饭").id)
        assertEquals(LedgerCategoryPresets.TRANSPORT, LedgerCategoryPresets.forExpense("公交车").id)
        assertEquals(LedgerCategoryPresets.DAILY_SHOPPING, LedgerCategoryPresets.forExpense("饭盒*3").id)
        assertEquals(LedgerCategoryPresets.HOUSING, LedgerCategoryPresets.forExpense("房租差额").id)
        assertEquals(LedgerCategoryPresets.CLOTHING_BEAUTY, LedgerCategoryPresets.forExpense("外套").id)
        assertEquals(LedgerCategoryPresets.GARDENING, LedgerCategoryPresets.forExpense("香菜籽").id)
        assertEquals(LedgerCategoryPresets.COMMUNITY_GIFTS, LedgerCategoryPresets.forExpense("党费").id)
        assertEquals(LedgerCategoryPresets.POSTAL, LedgerCategoryPresets.forExpense("寄快递").id)
        assertEquals(LedgerCategoryPresets.TRANSFER_SAVINGS, LedgerCategoryPresets.forExpense("转账给家人").id)
        assertEquals(LedgerCategoryPresets.FINANCIAL_ADJUSTMENTS, LedgerCategoryPresets.forExpense("扣款修正").id)
    }

    @Test
    fun gamesAndAiUseEntertainmentWithoutMatchingUnrelatedAscii() {
        assertEquals(LedgerCategoryPresets.ENTERTAINMENT, LedgerCategoryPresets.forExpense("游戏").id)
        assertEquals(LedgerCategoryPresets.ENTERTAINMENT, LedgerCategoryPresets.forExpense("AI").id)
        assertEquals(LedgerCategoryPresets.ENTERTAINMENT, LedgerCategoryPresets.forExpense("AI 会员").id)
        assertEquals(LedgerCategoryPresets.ENTERTAINMENT, LedgerCategoryPresets.forExpense("ChatGPT Plus").id)
        assertEquals(LedgerCategoryPresets.OTHER_EXPENSE, LedgerCategoryPresets.forExpense("mail").id)
    }

    @Test
    fun specificUtilityKeywordsWinOverBroadEverydayKeywords() {
        assertEquals(LedgerCategoryPresets.FOOD, LedgerCategoryPresets.forExpense("水").id)
        assertEquals(LedgerCategoryPresets.HOUSING, LedgerCategoryPresets.forExpense("水费").id)
        assertEquals(LedgerCategoryPresets.OTHER_EXPENSE, LedgerCategoryPresets.forExpense("未知项目").id)
    }
}
