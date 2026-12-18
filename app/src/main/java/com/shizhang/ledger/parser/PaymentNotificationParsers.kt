package com.shizhang.ledger.parser

import com.shizhang.ledger.domain.model.CaptureIssueType
import com.shizhang.ledger.domain.model.ParseOutcome
import com.shizhang.ledger.domain.model.ParsedNotification
import com.shizhang.ledger.domain.model.ParsedTransactionType
import com.shizhang.ledger.domain.model.PendingChannel
import com.shizhang.ledger.domain.model.RecognitionState
import java.math.BigDecimal
import java.math.RoundingMode

data class NotificationSnapshot(
    val packageName: String,
    val notificationKey: String,
    val title: String,
    val text: String,
    val bigText: String,
    val subText: String,
    val textLines: List<String>,
    val postedAt: Long,
)

interface PaymentNotificationParser {
    val channel: PendingChannel
    val supportedPackage: String
    fun parse(snapshot: NotificationSnapshot): ParseOutcome
}

abstract class TextPaymentParser : PaymentNotificationParser {
    protected abstract val trustedTitles: Set<String>
    protected abstract val paymentSignals: List<String>
    protected abstract val channelName: String

    override fun parse(snapshot: NotificationSnapshot): ParseOutcome {
        val parts = listOf(
            snapshot.title,
            snapshot.text,
            snapshot.bigText,
            snapshot.subText,
        ) + snapshot.textLines
        val content = parts
            .map { it.replace('\u00A0', ' ').trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (content.isBlank()) {
            return ParseOutcome.Failed(
                channel,
                snapshot.packageName,
                CaptureIssueType.HIDDEN_CONTENT,
                "通知内容被隐藏，系统没有提供可解析的文字",
            )
        }
        val titleTrusted = trustedTitles.any { snapshot.title.contains(it, ignoreCase = true) }
        val hasSignal = paymentSignals.any { content.contains(it, ignoreCase = true) }
        if (!titleTrusted && !hasSignal) {
            return ParseOutcome.Failed(
                channel,
                snapshot.packageName,
                CaptureIssueType.UNSUPPORTED_NOTIFICATION,
                "$channelName 通知中没有可确认的支付描述",
            )
        }
        val amounts = extractAmounts(content)
        if (amounts.isEmpty()) {
            return ParseOutcome.Failed(
                channel,
                snapshot.packageName,
                CaptureIssueType.PARSE_FAILED,
                "检测到可能的$channelName 支付通知，但未找到唯一、可靠的人民币金额",
            )
        }
        if (amounts.distinct().size > 1) {
            return ParseOutcome.Failed(
                channel,
                snapshot.packageName,
                CaptureIssueType.PARSE_FAILED,
                "$channelName 通知包含多个不同金额，无法判断对应哪一笔交易",
            )
        }
        val amount = amounts.first()
        val type = classify(content)
        val merchant = extractMerchant(content)
        val number = Regex(
            """(?:交易单号|交易号|订单号|商户单号|流水号|凭证号)\s*[：:]?\s*([A-Za-z0-9_-]{6,64})""",
            RegexOption.IGNORE_CASE,
        ).find(content)?.groupValues?.getOrNull(1)
        return ParseOutcome.Transaction(
            ParsedNotification(
                channel = channel,
                packageName = snapshot.packageName,
                notificationKey = snapshot.notificationKey,
                postedAt = snapshot.postedAt,
                amount = amount,
                merchant = merchant,
                transactionType = type,
                transactionNumber = number,
                recognitionState = if (type == ParsedTransactionType.UNKNOWN) {
                    RecognitionState.NEEDS_REVIEW
                } else {
                    RecognitionState.PARSED
                },
                issue = if (type == ParsedTransactionType.UNKNOWN) "已捕获金额，但无法确定是消费、收入、退款还是转账，请手动选择" else null,
            ),
        )
    }

    private fun extractAmounts(content: String): List<Long> {
        val patterns = listOf(
            Regex("""[¥￥]\s*([0-9]{1,12}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"""),
            Regex("""(?<![\d.,])([0-9]{1,12}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*元"""),
        )
        val found = patterns.flatMap { pattern ->
            pattern.findAll(content).mapNotNull { match ->
                val normalized = match.groupValues[1].replace(",", "")
                try {
                    BigDecimal(normalized).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact()
                } catch (_: Exception) {
                    null
                }?.takeIf { it > 0 }
            }.toList()
        }.distinct()
        return found
    }

    private fun classify(content: String): ParsedTransactionType = when {
        listOf("退款", "退回", "退回款项").any { content.contains(it) } -> ParsedTransactionType.REFUND
        listOf("工资", "薪资", "代发工资", "薪酬").any { content.contains(it, ignoreCase = true) } ->
            ParsedTransactionType.SALARY
        listOf("转账", "转出", "转入").any { content.contains(it) } -> ParsedTransactionType.TRANSFER
        listOf("充值成功", "充值到账", "账户充值", "零钱充值", "余额充值").any { content.contains(it) } ->
            ParsedTransactionType.RECHARGE
        listOf("收款到账", "已收款", "收款成功", "收入到账", "到账了").any { content.contains(it) } ->
            ParsedTransactionType.OTHER_INCOME
        listOf("支付成功", "付款成功", "已支付", "支出", "消费", "扣款", "付款金额").any { content.contains(it) } ->
            ParsedTransactionType.EXPENSE
        else -> ParsedTransactionType.UNKNOWN
    }

    private fun extractMerchant(content: String): String {
        val patterns = listOf(
            Regex("""(?:商户|商家|收款方)\s*[：:]\s*([^，,。；;\s]{1,30})"""),
            Regex("""(?:在)\s*([^，,。；;]{1,30}?)\s*(?:消费|付款|支付)"""),
            Regex("""(?:向|付款给|转账给)\s*([^，,。；;]{1,30}?)\s*(?:付款|支付|转账|，|,|。|$)"""),
        )
        return patterns.firstNotNullOfOrNull { pattern ->
            pattern.find(content)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        } ?: "未识别商户"
    }
}

class WeChatPaymentParser : TextPaymentParser() {
    override val channel = PendingChannel.WECHAT
    override val supportedPackage = "com.tencent.mm"
    override val channelName = "微信"
    override val trustedTitles = setOf("微信支付", "微信收款助手", "微信转账")
    override val paymentSignals = listOf(
        "微信支付",
        "支付成功",
        "付款成功",
        "已支付",
        "收款到账",
        "退款到账",
        "退款成功",
    )
}

class AlipayPaymentParser : TextPaymentParser() {
    override val channel = PendingChannel.ALIPAY
    override val supportedPackage = "com.eg.android.AlipayGphone"
    override val channelName = "支付宝"
    override val trustedTitles = setOf("支付宝", "支付宝通知", "交易提醒", "服务提醒")
    override val paymentSignals = listOf(
        "支付宝",
        "支付成功",
        "付款成功",
        "已支付",
        "收款到账",
        "退款到账",
        "退款成功",
        "扣款成功",
    )
}

class PaymentParserRegistry(
    private val parsers: List<PaymentNotificationParser> = listOf(
        WeChatPaymentParser(),
        AlipayPaymentParser(),
    ),
) {
    fun channelForPackage(packageName: String): PendingChannel? =
        parsers.firstOrNull { it.supportedPackage == packageName }?.channel

    fun parse(snapshot: NotificationSnapshot): ParseOutcome? =
        parsers.firstOrNull { it.supportedPackage == snapshot.packageName }?.parse(snapshot)
}
