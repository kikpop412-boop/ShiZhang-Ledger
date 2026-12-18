package com.shizhang.ledger.data.local

import com.shizhang.ledger.domain.model.CategoryKind

data class CategoryPreset(
    val id: String,
    val name: String,
    val kind: CategoryKind,
    val colorArgb: Long,
    val sortOrder: Int,
)

/**
 * The built-in taxonomy is tailored to the imported legacy ledger, while still
 * providing practical fallbacks for new manual entries and payment notifications.
 */
object LedgerCategoryPresets {
    const val FOOD = "default-expense-0"
    const val TRANSPORT = "default-expense-1"
    const val DAILY_SHOPPING = "default-expense-2"
    const val HOUSING = "default-expense-3"
    const val COMMUNICATION = "default-expense-4"
    const val MEDICAL = "default-expense-5"
    const val EDUCATION = "default-expense-6"
    const val OTHER_EXPENSE = "default-expense-7"
    const val ENTERTAINMENT = "default-expense-8"
    const val CLOTHING_BEAUTY = "default-expense-9"
    const val GARDENING = "default-expense-10"
    const val COMMUNITY_GIFTS = "default-expense-11"
    const val POSTAL = "default-expense-12"
    const val FINANCIAL_ADJUSTMENTS = "default-expense-13"
    const val TRANSFER_SAVINGS = "default-expense-14"

    const val SALARY = "default-income-0"
    const val OTHER_INCOME = "default-income-1"

    val all: List<CategoryPreset> = listOf(
        CategoryPreset(FOOD, "餐饮", CategoryKind.EXPENSE, 0xFFE76F51, 0),
        CategoryPreset(TRANSPORT, "交通", CategoryKind.EXPENSE, 0xFFE9A23B, 1),
        CategoryPreset(DAILY_SHOPPING, "日用购物", CategoryKind.EXPENSE, 0xFF4E8FD8, 2),
        CategoryPreset(HOUSING, "居住", CategoryKind.EXPENSE, 0xFF6A7FDB, 3),
        CategoryPreset(COMMUNICATION, "通讯", CategoryKind.EXPENSE, 0xFF8A6FDF, 4),
        CategoryPreset(MEDICAL, "医疗", CategoryKind.EXPENSE, 0xFFD65C8A, 5),
        CategoryPreset(EDUCATION, "教育", CategoryKind.EXPENSE, 0xFF3FA58C, 6),
        CategoryPreset(OTHER_EXPENSE, "其他", CategoryKind.EXPENSE, 0xFF7A8793, 7),
        CategoryPreset(ENTERTAINMENT, "休闲娱乐", CategoryKind.EXPENSE, 0xFFF05D8A, 8),
        CategoryPreset(CLOTHING_BEAUTY, "服饰美容", CategoryKind.EXPENSE, 0xFFC77DFF, 9),
        CategoryPreset(GARDENING, "花卉园艺", CategoryKind.EXPENSE, 0xFF4CAF50, 10),
        CategoryPreset(COMMUNITY_GIFTS, "人情公益", CategoryKind.EXPENSE, 0xFFF4A261, 11),
        CategoryPreset(POSTAL, "邮寄", CategoryKind.EXPENSE, 0xFF2A9D8F, 12),
        CategoryPreset(TRANSFER_SAVINGS, "转账储蓄", CategoryKind.EXPENSE, 0xFF9C6B4F, 13),
        CategoryPreset(FINANCIAL_ADJUSTMENTS, "账目调整", CategoryKind.EXPENSE, 0xFF8D6E63, 14),
        CategoryPreset(SALARY, "工资", CategoryKind.INCOME, 0xFF2A9D5B, 0),
        CategoryPreset(OTHER_INCOME, "其他收入", CategoryKind.INCOME, 0xFF4E8FD8, 1),
    )

    private val byId = all.associateBy { it.id }

    fun byId(id: String): CategoryPreset? = byId[id]

    fun entities(now: Long): List<CategoryEntity> = all.map { preset ->
        CategoryEntity(
            id = preset.id,
            name = preset.name,
            kind = preset.kind,
            colorArgb = preset.colorArgb,
            sortOrder = preset.sortOrder,
            createdAt = now,
            updatedAt = now,
        )
    }

    fun forIncome(): CategoryPreset = byId(SALARY)!!

    fun forOtherIncome(): CategoryPreset = byId(OTHER_INCOME)!!

    fun forExpense(item: String): CategoryPreset {
        val normalized = normalize(item)
        exactExpenseCategories[normalized]?.let { id -> return byId(id)!! }
        return when {
            transferKeywords.any(normalized::contains) -> byId(TRANSFER_SAVINGS)!!
            financialKeywords.any(normalized::contains) -> byId(FINANCIAL_ADJUSTMENTS)!!
            postalKeywords.any(normalized::contains) -> byId(POSTAL)!!
            communityKeywords.any(normalized::contains) -> byId(COMMUNITY_GIFTS)!!
            isGardening(normalized) -> byId(GARDENING)!!
            isEntertainment(item, normalized) -> byId(ENTERTAINMENT)!!
            clothingKeywords.any(normalized::contains) -> byId(CLOTHING_BEAUTY)!!
            housingKeywords.any(normalized::contains) -> byId(HOUSING)!!
            transportKeywords.any(normalized::contains) -> byId(TRANSPORT)!!
            dailyKeywords.any(normalized::contains) -> byId(DAILY_SHOPPING)!!
            foodKeywords.any(normalized::contains) -> byId(FOOD)!!
            else -> byId(OTHER_EXPENSE)!!
        }
    }

    private fun normalize(value: String): String =
        value.trim().lowercase().replace(Regex("""[\s\p{Punct}，。：:；;、（）()\[\]【】]+"""), "")

    private fun isEntertainment(original: String, normalized: String): Boolean {
        if (normalized == "ai") return true
        if (Regex("""(?i)(^|[^a-z])ai([^a-z]|$)""").containsMatchIn(original.trim())) return true
        return entertainmentKeywords.any(normalized::contains)
    }

    private fun isGardening(normalized: String): Boolean =
        normalized == "花" || gardeningKeywords.any(normalized::contains)

    private val exactExpenseCategories: Map<String, String> = mapOf(
        "早饭" to FOOD,
        "午饭" to FOOD,
        "晚饭" to FOOD,
        "买菜" to FOOD,
        "饮料" to FOOD,
        "水" to FOOD,
        "零食" to FOOD,
        "火锅" to FOOD,
        "火锅食材" to FOOD,
        "水果" to FOOD,
        "烧烤" to FOOD,
        "饺子" to FOOD,
        "肉" to FOOD,
        "羊肉" to FOOD,
        "十三香" to FOOD,
        "公交车" to TRANSPORT,
        "公交" to TRANSPORT,
        "打车" to TRANSPORT,
        "网购" to DAILY_SHOPPING,
        "购物" to DAILY_SHOPPING,
        "拼多多" to DAILY_SHOPPING,
        "手机壳" to DAILY_SHOPPING,
        "手套" to DAILY_SHOPPING,
        "口罩" to DAILY_SHOPPING,
        "厨具" to DAILY_SHOPPING,
        "削皮刀" to DAILY_SHOPPING,
        "抽纸" to DAILY_SHOPPING,
        "耳塞" to DAILY_SHOPPING,
        "三件套" to DAILY_SHOPPING,
        "电费" to HOUSING,
        "水费" to HOUSING,
        "房租" to HOUSING,
        "暖气费" to HOUSING,
        "衣服" to CLOTHING_BEAUTY,
        "鞋子" to CLOTHING_BEAUTY,
        "拖鞋" to CLOTHING_BEAUTY,
        "帽子" to CLOTHING_BEAUTY,
        "理发" to CLOTHING_BEAUTY,
        "游戏" to ENTERTAINMENT,
        "ai" to ENTERTAINMENT,
        "抖音" to ENTERTAINMENT,
        "花" to GARDENING,
        "兰花" to GARDENING,
        "花盆" to GARDENING,
        "洋甘菊" to GARDENING,
        "礼物" to COMMUNITY_GIFTS,
        "党费" to COMMUNITY_GIFTS,
        "寄快递" to POSTAL,
        "攒钱" to TRANSFER_SAVINGS,
        "存款" to TRANSFER_SAVINGS,
        "还款" to TRANSFER_SAVINGS,
        "修正扣款" to FINANCIAL_ADJUSTMENTS,
        "扣款修正" to FINANCIAL_ADJUSTMENTS,
    )

    private val transferKeywords = listOf("转账", "攒钱", "存款", "还款")
    private val financialKeywords = listOf("扣款修正", "修正扣款", "手续费", "分期", "利息")
    private val postalKeywords = listOf("快递", "邮寄", "邮费", "寄件")
    private val communityKeywords = listOf("党费", "礼物", "红包", "捐赠", "公益", "请客", "人情")
    private val gardeningKeywords = listOf(
        "花盆", "园艺", "绿植", "多肉", "兰花", "洋甘菊", "香菜籽", "花土", "营养土",
        "种子", "盆栽", "鲜花", "花园",
    )
    private val entertainmentKeywords = listOf(
        "游戏", "steam", "switch", "xbox", "playstation", "抖音", "哔哩哔哩", "bilibili",
        "爱奇艺", "腾讯视频", "优酷", "音乐会员", "视频会员", "chatgpt", "openai", "claude",
        "gemini", "midjourney", "豆包", "通义千问", "文心一言", "kimi",
    )
    private val clothingKeywords = listOf(
        "衣服", "鞋", "帽", "外套", "裤", "理发", "美容", "美发", "化妆", "服饰", "衣帽",
    )
    private val housingKeywords = listOf(
        "电费", "水费", "房租", "暖气", "取暖", "物业", "燃气", "煤气", "住房", "房贷",
    )
    private val transportKeywords = listOf(
        "公交", "地铁", "打车", "滴滴", "出租", "高铁", "火车", "机票", "油费", "停车",
    )
    private val dailyKeywords = listOf(
        "网购", "购物", "淘宝", "京东", "日用", "超市", "便利店", "手机壳", "抽纸", "口罩",
        "耳塞", "厨具", "饭盒", "手套", "三件套", "削皮刀", "家居", "纸巾", "洗漱",
    )
    private val foodKeywords = listOf(
        "早饭", "午饭", "晚饭", "早餐", "午餐", "晚餐", "饭店", "餐厅", "外卖", "火锅",
        "烧烤", "买菜", "水果", "零食", "饮料", "矿泉水", "咖啡", "奶茶", "饺子", "菜市场",
        "西红柿", "小葱", "十三香", "羊肉",
    )
}
